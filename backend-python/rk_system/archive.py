# -*- coding: utf-8 -*-
"""压缩包/多格式输入解析：zip/rar（内含 xlsx/xls/pdf/docx/txt/md/图片）→ 资产行。

  - zip：zipfile 安全解压（防目录穿越、限制文件数与总大小），GBK 文件名自动纠正
  - rar：调用 Windows 自带 tar.exe（libarchive 支持 rar 读取）
  - xlsx/xls：parse_input（旧版 xls 复用 convert.ensure_xlsx）
  - pdf：pypdf 取文字层 / 页面图片，统一交当前配置的视觉模型（DeepSeek）识别
  - docx：读取 Word 正文与表格（含合并单元格），交当前配置的模型识别清单
  - txt/md：自动识别 UTF-8 / UTF-16 / GB18030 等编码，交当前配置的模型识别清单
  - 图片：直接交当前配置的视觉模型识别；不再调用本地 OCR
解析结果按源文件缓存，Web 的“解析预览”和“生成”不会重复调用模型。
"""
import collections
import hashlib
import os
import pickle
import re
import shutil
import subprocess
import tempfile
import threading
import time

from . import config
from .parse_input import parse_input
from .table_parse import pdf_text_fragments

EXCEL_EXT = (".xlsx", ".xlsm", ".xls")
IMAGE_EXT = (".png", ".jpg", ".jpeg", ".bmp", ".webp", ".tif", ".tiff")
TEXT_DOC_EXT = (".docx", ".txt", ".md", ".markdown")
ARCHIVE_EXT = (".zip", ".rar", ".7z")
MAX_FILES = 300
MAX_TOTAL_BYTES = 500 * 1024 * 1024
NESTED_ARCHIVE_MESSAGE = (
    "您好，已收到您发送的压缩包。里面还包含其他压缩包，"
    "麻烦您先解压，再重新打包成一个压缩包后发送，谢谢。"
)
MAX_PDF_PAGES = 15
MAX_PDF_IMAGES = 30
MAX_TEXT_CHARS = 60000
MAX_TEXT_BYTES = 2 * 1024 * 1024
MAX_DOCX_XML_BYTES = 30 * 1024 * 1024
_W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

_CACHE = {}
_CACHE_LOCK = threading.Lock()
_PARSE_CACHE_VERSION = 5
_DISK_CACHE_DIR = os.path.join(config.OUT_DIR, "parse_cache")


def _disk_cache_path(key):
    ap = os.path.abspath(key[0])
    root = os.path.abspath(config.OUT_DIR) + os.sep
    if not ap.startswith(root):
        return None
    sig = f"{_PARSE_CACHE_VERSION}|{key[0]}|{key[1]}|{key[2]}|{key[3]}"
    return os.path.join(_DISK_CACHE_DIR, hashlib.sha1(sig.encode("utf-8")).hexdigest() + ".pkl")


def _load_disk_cache(p):
    if not p or not os.path.exists(p):
        return None
    try:
        with open(p, "rb") as f:
            obj = pickle.load(f)
        return obj if isinstance(obj, dict) and isinstance(obj.get("rows"), list) else None
    except Exception:
        return None


def _save_disk_cache(p, parsed):
    if not p:
        return
    try:
        os.makedirs(_DISK_CACHE_DIR, exist_ok=True)
        tmp = p + ".tmp"
        with open(tmp, "wb") as f:
            pickle.dump(parsed, f)
        os.replace(tmp, p)
        # 简单限制缓存数量，防止长期运行堆积
        files = [x for x in os.listdir(_DISK_CACHE_DIR) if x.endswith(".pkl")]
        if len(files) > 300:
            files.sort(key=lambda x: os.path.getmtime(os.path.join(_DISK_CACHE_DIR, x)))
            for old in files[:len(files) - 300]:
                try:
                    os.remove(os.path.join(_DISK_CACHE_DIR, old))
                except OSError:
                    pass
    except Exception:
        pass


def _ext(path):
    return os.path.splitext(str(path))[1].lower()


def _is_archive(path):
    return _ext(path) in ARCHIVE_EXT


# ---------------------------------------------------------------- 解压
def _decode_zip_name(info):
    if info.flag_bits & 0x800:
        return info.filename
    try:
        return info.filename.encode("cp437").decode("gbk")
    except Exception:
        return info.filename


def _safe_rel(name):
    name = name.replace("\\", "/")
    parts = [p for p in name.split("/") if p not in ("", ".", "..")]
    return os.path.join(*parts) if parts else ""


def _extract_zip(path, dest):
    import zipfile
    entries = []
    with zipfile.ZipFile(path) as z:
        infos = [i for i in z.infolist()
                 if not i.is_dir() and not i.filename.startswith("__MACOSX/")
                 and os.path.basename(i.filename) not in (".DS_Store", "Thumbs.db")]
        if len(infos) > MAX_FILES:
            raise ArchiveLimitError(f"压缩包展开后文件过多（{len(infos)} 个，上限 {MAX_FILES}），请拆分后重试")
        total = sum(i.file_size for i in infos)
        if total > MAX_TOTAL_BYTES:
            raise ArchiveLimitError(
                f"压缩包展开后过大（{total / 1048576:.0f} MB，上限 {MAX_TOTAL_BYTES // 1048576} MB），请拆分后重试")
        for info in infos:
            rel = _safe_rel(_decode_zip_name(info))
            if not rel:
                continue
            target = os.path.abspath(os.path.join(dest, rel))
            if not target.startswith(os.path.abspath(dest) + os.sep):
                continue
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with z.open(info) as src, open(target, "wb") as dst:
                shutil.copyfileobj(src, dst)
            entries.append({"path": target, "rel": rel, "name": os.path.basename(rel), "ext": _ext(rel)})
    return entries


def _extract_rar(path, dest):
    tar = os.path.join(os.environ.get("SystemRoot", ""), "System32", "tar.exe")
    exe = tar if os.path.exists(tar) else shutil.which("tar")
    if not exe:
        raise RuntimeError("当前系统缺少 tar.exe，无法解压 .rar；请改用 .zip 或解压后上传")
    flags = 0x08000000 if os.name == "nt" else 0
    listing = subprocess.run([exe, "-tf", path], capture_output=True, timeout=120, creationflags=flags)
    if listing.returncode != 0:
        raise RuntimeError(".rar 读取失败：" + listing.stderr.decode("utf-8", "replace")[:200])
    names = [n for n in listing.stdout.decode("utf-8", "replace").splitlines() if n.strip()]
    if len(names) > MAX_FILES:
        raise ArchiveLimitError(f"压缩包展开后文件过多（{len(names)} 个，上限 {MAX_FILES}），请拆分后重试")
    proc = subprocess.run([exe, "-xf", path, "-C", dest], capture_output=True, timeout=300, creationflags=flags)
    if proc.returncode != 0:
        raise RuntimeError(".rar 解压失败（可能加密或格式过新）：" + proc.stderr.decode("utf-8", "replace")[:200])
    entries = []
    for dirpath, dirnames, filenames in os.walk(dest):
        for f in filenames:
            p = os.path.join(dirpath, f)
            rel = os.path.relpath(p, dest)
            entries.append({"path": p, "rel": rel, "name": f, "ext": _ext(f)})
    return entries


class ArchiveLimitError(RuntimeError):
    """压缩包展开后的文件数量或体积超过上限。"""


class NestedArchiveError(RuntimeError):
    """压缩包内还有其他压缩包，需要客户重新打包后再发送。"""


def extract_files(path):
    """返回 (文件列表, 需要清理的临时目录或 None)；不是压缩包时返回 [该文件本身]。

    只展开一层。如果里面还有 zip/rar/7z，停止解析并提示重新打包。
    """
    if not _is_archive(path):
        return ([{"path": path, "rel": os.path.basename(path), "name": os.path.basename(path),
                  "ext": _ext(path)}], None)
    if _ext(path) == ".7z":
        raise RuntimeError("暂不支持 .7z，请改打包为 .zip 或解压后上传")
    dest = tempfile.mkdtemp(prefix="rk_extract_", dir=config.OUT_DIR)
    try:
        entries = _extract_zip(path, dest) if _ext(path) == ".zip" else _extract_rar(path, dest)
        for entry in entries:
            entry["rel"] = str(entry.get("rel") or "").replace("\\", "/")
        if any(entry.get("ext") in ARCHIVE_EXT for entry in entries):
            raise NestedArchiveError(NESTED_ARCHIVE_MESSAGE)
    except Exception:
        shutil.rmtree(dest, ignore_errors=True)
        raise
    return entries, dest


# ---------------------------------------------------------------- 结构化成败与文件名
_LOW_PRIORITY_RE = re.compile(r"(合同|发票|报账|验收单|验收报告|决算|年报|预算|指标|说明|报告|申请|审批|报价单?合同)")
_HIGH_PRIORITY_RE = re.compile(r"(清单|采购|送货|入固|分类|明细|采购单|送货单|入库单|资产清单|购书|购置)")
_COMPLETED_NAME_RE = re.compile(r"(资产信息卡|信息卡)")
_UNSUPPORTED_EXT = (".doc", ".pdf.txt")


def _priority(ext, name):
    if ext in EXCEL_EXT:
        base = 0
    elif ext == ".pdf":
        base = 1
    elif ext == ".docx":
        base = 1.5
    elif ext in IMAGE_EXT:
        base = 2
    elif ext in (".txt", ".md", ".markdown"):
        base = 2.5
    else:
        base = 9
    if _HIGH_PRIORITY_RE.search(name):
        base -= 0.5
    if _LOW_PRIORITY_RE.search(name):
        base += 2
    return base


def _looks_like_completed_card(path, name):
    if _COMPLETED_NAME_RE.search(name):
        return True
    try:
        from openpyxl import load_workbook
        wb = load_workbook(path, read_only=True)
        sheets = wb.sheetnames
        wb.close()
        return any("信息卡" in s for s in sheets)
    except Exception:
        return False


def _parse_excel(path, rel, name):
    if _looks_like_completed_card(path, name):
        return {"name": rel, "kind": "excel", "status": "skipped", "reason": "疑似已完成的资产信息卡，跳过",
                "rows": [], "warnings": [], "mapping": {}, "header_row": None}
    from openpyxl import load_workbook
    try:
        wb = load_workbook(path, read_only=True)
        sheets = [s for s in wb.sheetnames if "枚举" not in s]
        wb.close()
    except Exception:
        sheets = [None]
    best = None
    for sheet in (sheets or [None]):
        try:
            parsed = parse_input(path, sheet=sheet)
        except Exception as e:
            continue
        n = len(parsed["rows"])
        if n and (best is None or n > len(best["rows"])):
            best = parsed
            best["sheet"] = sheet
    if best is None:
        return {"name": rel, "kind": "excel", "status": "no_items", "reason": "未识别到物品明细",
                "rows": [], "warnings": ["表格未能识别出物品行（可能不是清单或列名不规范）"],
                "mapping": {}, "header_row": None}
    return {"name": rel, "kind": "excel", "status": "ok", "rows": best["rows"],
            "warnings": best["warnings"], "mapping": best["mapping"],
            "header_row": best["header_row"], "sections": best["sections"],
            "project": best["project"], "sheet": best.get("sheet"),
            "header_text": None}


def _split_lines_from_frags(frags):
    """把 PDF 页面文字片段整理成几行文字，用于缺表头时给用户看预览。"""
    lines = collections.defaultdict(list)
    for f in frags:
        key = round(f["y"] / 6)
        lines[key].append((f["x"], f["t"]))
    return [" ".join(t for _, t in sorted(v)) for _, v in sorted(lines.items())][:30]


def _parse_pdf(path, rel, name):
    """PDF：有文字层的页把文字交给模型；扫描页把页面图片交给视觉模型；不再使用本地 OCR。"""
    from pypdf import PdfReader
    warnings, parts, raw_parts = [], [], []
    has_rotated = False
    tmp = tempfile.mkdtemp(prefix="rk_pdfimg_", dir=config.OUT_DIR)
    try:
        try:
            reader = PdfReader(path)
        except Exception as e:
            shutil.rmtree(tmp, ignore_errors=True)
            return {"name": rel, "kind": "pdf", "status": "error", "reason": f"PDF 打不开：{type(e).__name__}",
                    "rows": [], "warnings": [str(e)[:200]], "mapping": {}, "header_row": None}
        pages = list(reader.pages)[:MAX_PDF_PAGES]
        if len(reader.pages) > MAX_PDF_PAGES:
            warnings.append(f"PDF 共 {len(reader.pages)} 页，只解析了前 {MAX_PDF_PAGES} 页")
        img_count = 0
        for pi, page in enumerate(pages):
            frags = pdf_text_fragments(page)
            chars = sum(len(f["t"]) for f in frags)
            if chars > 0:
                text_part = {"kind": "text", "label": f"第{pi+1}页文字",
                             "text": "\n".join(_split_lines_from_frags(frags))}
                parts.append(text_part)
                raw_parts.append(text_part)
            if chars >= 120:
                continue
            try:
                images = list(page.images)
            except Exception as e:
                warnings.append(f"第{pi + 1}页提取图片失败：{type(e).__name__}")
                continue
            rot = int(getattr(page, "rotation", 0) or 0) % 360
            for ii, im in enumerate(images[:MAX_PDF_IMAGES - img_count]):
                try:
                    img = im.image
                    if img is None:
                        continue
                    if img.mode not in ("RGB", "L"):
                        img = img.convert("RGB")
                    if rot:
                        # 先按图片原始方向识别。有些扫描件页面标了旋转角，图片本身已经是正向的。
                        raw_ip = os.path.join(tmp, f"p{pi}_{ii}_raw.jpg")
                        img.save(raw_ip, "JPEG", quality=85)
                        raw_part = {"kind": "image", "label": f"第{pi + 1}页图片", "path": raw_ip}
                        parts.append(raw_part)
                        rotated = img.rotate(-rot, expand=True)
                        ip = os.path.join(tmp, f"p{pi}_{ii}.jpg")
                        rotated.save(ip, "JPEG", quality=85)
                        raw_parts.append({"kind": "image", "label": f"第{pi + 1}页图片", "path": ip})
                        has_rotated = True
                    else:
                        ip = os.path.join(tmp, f"p{pi}_{ii}.jpg")
                        img.save(ip, "JPEG", quality=85)
                        image_part = {"kind": "image", "label": f"第{pi + 1}页图片", "path": ip}
                        parts.append(image_part)
                        raw_parts.append(image_part)
                    img_count += 1
                except Exception as e:
                    warnings.append(f"第{pi + 1}页图片处理失败：{type(e).__name__}")
            if img_count >= MAX_PDF_IMAGES:
                warnings.append(f"PDF 页面图片数达到上限 {MAX_PDF_IMAGES}，后续页面未交给模型")
                break
    finally:
        pass
    if not parts:
        shutil.rmtree(tmp, ignore_errors=True)
        return {"name": rel, "kind": "pdf", "status": "no_items",
                "reason": "PDF 没有可用文字或页面图片", "rows": [], "warnings": warnings[:10],
                "mapping": {}, "header_row": None, "preview": [], "project_date": None}
    try:
        from . import llm
        first_error = None
        try:
            rows = llm.extract_items_multimodal(parts, hint=name)
        except Exception as e:
            first_error = e
            rows = []
        # 原始方向没有识别出物品时，再按 PDF 页面旋转角重试一次。
        if not rows and has_rotated:
            try:
                rows = llm.extract_items_multimodal(raw_parts, hint=name)
                if rows:
                    warnings.append("按图片原始方向识别失败，已按 PDF 页面旋转角度重试成功")
            except Exception as e:
                if first_error is not None:
                    raise RuntimeError(f"{first_error}；旋转方向重试失败：{e}") from e
                raise
        if not rows and first_error is not None:
            raise first_error
    except Exception as e:
        shutil.rmtree(tmp, ignore_errors=True)
        return {"name": rel, "kind": "pdf", "status": "error",
                "reason": f"模型识别失败：{e}", "rows": [], "warnings": (warnings + [str(e)[:300]])[:10],
                "mapping": {}, "header_row": None, "preview": [], "project_date": None}
    if not rows:
        shutil.rmtree(tmp, ignore_errors=True)
        return {"name": rel, "kind": "pdf", "status": "no_items",
                "reason": "模型未识别到物品清单（可能不是合同货物清单，或模型未返回物品）",
                "rows": [], "warnings": warnings[:10], "mapping": {}, "header_row": None,
                "preview": [], "project_date": None}
    warnings.append("物品由当前配置的视觉模型识别，请逐项人工核对后再交付")
    shutil.rmtree(tmp, ignore_errors=True)
    return {"name": rel, "kind": "pdf", "status": "ok", "rows": rows, "warnings": warnings[:10],
            "mapping": {}, "header_row": None, "header_text": "模型识别",
            "project": {"date": None}, "preview": [], "engine": "model"}


def _parse_image(path, rel, name):
    """图片统一交给当前配置的视觉模型（DeepSeek-V4.1-Flash 等），不再使用本地 OCR。"""
    try:
        from . import llm
        rows = llm.extract_items_multimodal(
            [{"kind": "image", "label": name, "path": path}], hint=name)
    except Exception as e:
        return {"name": rel, "kind": "image", "status": "error",
                "reason": f"模型识别失败：{e}", "rows": [], "warnings": [str(e)[:300]],
                "mapping": {}, "header_row": None}
    if not rows:
        return {"name": rel, "kind": "image", "status": "no_items",
                "reason": "模型未识别到物品清单（可能不是清单/表格，或模型未返回物品）",
                "rows": [], "warnings": [], "mapping": {}, "header_row": None}
    return {"name": rel, "kind": "image", "status": "ok", "rows": rows,
            "warnings": ["物品由当前配置的视觉模型识别，请逐项人工核对后再交付"][:10],
            "mapping": {}, "header_row": None, "header_text": "模型识别",
            "project": {"date": None}, "preview": [], "engine": "model"}


def _decode_text_bytes(data):
    """尽量按常见中文编码读取纯文本（UTF-8 / UTF-16 / GB18030 / Big5）。"""
    if data.startswith(b"\xef\xbb\xbf"):
        return data.decode("utf-8-sig", "replace")
    if data.startswith((b"\xff\xfe", b"\xfe\xff")):
        return data.decode("utf-16", "replace")
    for encoding in ("utf-8", "gb18030", "big5"):
        try:
            return data.decode(encoding)
        except UnicodeDecodeError:
            continue
    return data.decode("utf-8", "replace")


def _candidate_project_params(text):
    """从合同/正文文字里提取项目参数候选值（仅建议，不自动覆盖客户填写）。"""
    text = str(text or "")
    out = {}
    m = re.search(r"(?:项目代码|项目编码|项目编号)\s*[：:]?\s*([0-9A-Za-z]{4,21})", text)
    if m:
        out["project_code"] = m.group(1)
    m = re.search(
        r"(?:取得日期|验收日期|取得/验收日期|合同日期|签订日期)\s*[：:]?\s*"
        r"(\d{4}\s*[-/.年]\s*\d{1,2}\s*[-/.月]\s*\d{1,2}\s*日?)", text)
    if m:
        try:
            from .parse_input import _to_date
            date_value = _to_date(m.group(1))
            if date_value:
                out["date"] = date_value.isoformat()
        except Exception:
            pass
    for key, labels in (("dept", ("管理部门", "使用部门")),
                        ("manager", ("管理人", "管理责任人")),
                        ("location", ("存放地点", "使用地点"))):
        m = re.search(r"(?:" + "|".join(labels) + r")\s*[：:]?\s*([^\s，,；;。\n]{2,30})", text)
        if m:
            out[key] = m.group(1).strip()
    return out


def _docx_paragraph_text(paragraph):
    """读取一个 DOCX 段落里的文字，同时保留制表符和换行。"""
    W = "{" + _W_NS + "}"
    parts = []
    for node in paragraph.iter():
        if node.tag == W + "t":
            parts.append(node.text or "")
        elif node.tag == W + "tab":
            parts.append(" ")
        elif node.tag in (W + "br", W + "cr"):
            parts.append("\n")
    text = "".join(parts).replace("\u00a0", " ").replace("\u3000", " ")
    return re.sub(r"[ \t]+", " ", text).strip()


def _docx_table_rows(table):
    """把 DOCX 表格转成二维文本数组；支持横向合并（gridSpan）和纵向合并（vMerge）。"""
    W = "{" + _W_NS + "}"
    rows, previous = [], []
    for tr in table.findall(W + "tr"):
        cells, col = [], 0
        for tc in tr.findall(W + "tc"):
            span, vmerge = 1, None
            tc_pr = tc.find(W + "tcPr")
            if tc_pr is not None:
                grid_span = tc_pr.find(W + "gridSpan")
                if grid_span is not None:
                    try:
                        span = max(1, int(grid_span.get(W + "val") or "1"))
                    except (TypeError, ValueError):
                        span = 1
                vmerge_node = tc_pr.find(W + "vMerge")
                if vmerge_node is not None:
                    vmerge = vmerge_node.get(W + "val") or "continue"
            pieces = []
            for paragraph in tc.findall(W + "p"):
                text = _docx_paragraph_text(paragraph).replace("\n", " ")
                if text:
                    pieces.append(text)
            text = " ".join(pieces).strip()
            if vmerge == "continue" and col < len(previous):
                text = previous[col]
            cells.append(text)
            if span > 1:
                cells.extend([""] * (span - 1))
            col += span
        rows.append(cells)
        previous = cells
    width = max((len(row) for row in rows), default=0)
    if width <= 0:
        return []
    return [[(cell or "").strip() for cell in row] + [""] * (width - len(row)) for row in rows]


def _docx_table_text(rows, index):
    if not rows:
        return ""
    lines = [f"[表格 {index}，{len(rows)} 行 × {len(rows[0])} 列]"]
    for row in rows:
        if not any(cell.strip() for cell in row):
            continue
        lines.append(" | ".join(cell.replace("|", "｜").replace("\n", " ").strip() for cell in row))
    return "\n".join(lines) if len(lines) > 1 else ""


def _extract_docx_parts(path):
    """从 DOCX 中提取正文和表格。表格放在前面，避免长合同正文挤占模型的文本预算。"""
    import zipfile
    import xml.etree.ElementTree as ET

    W = "{" + _W_NS + "}"
    try:
        with zipfile.ZipFile(path) as archive:
            try:
                info = archive.getinfo("word/document.xml")
            except KeyError:
                raise RuntimeError("不是有效的 DOCX 文件（缺少 word/document.xml）")
            if info.file_size > MAX_DOCX_XML_BYTES:
                raise RuntimeError("DOCX 内容过大，无法解析")
            xml_bytes = archive.read(info)
    except zipfile.BadZipFile:
        raise RuntimeError("DOCX 文件损坏或不是有效的 Word 文档")

    try:
        root = ET.fromstring(xml_bytes)
    except ET.ParseError as e:
        raise RuntimeError(f"DOCX 文档结构无法读取：{e}")
    body = root.find(W + "body")
    if body is None:
        return []

    tables, paragraphs = [], []

    def walk(container):
        for child in list(container):
            if child.tag == W + "p":
                text = _docx_paragraph_text(child)
                if text:
                    paragraphs.append(text)
            elif child.tag == W + "tbl":
                tables.append(child)
            elif child.tag in (W + "sdt", W + "sdtContent", W + "customXml"):
                walk(child)

    walk(body)
    parts = []
    for index, table in enumerate(tables, 1):
        text = _docx_table_text(_docx_table_rows(table), index)
        if text:
            parts.append({"kind": "text", "label": f"表格 {index}", "text": text})
    if paragraphs:
        body_text = "\n".join(paragraphs).strip()
        if body_text:
            parts.append({"kind": "text", "label": "正文", "text": body_text[:MAX_TEXT_CHARS]})
    return parts


def _parse_docx(path, rel, name):
    """DOCX：先提取 Word 表格和正文，再交当前配置的模型抽取物品清单。"""
    try:
        parts = _extract_docx_parts(path)
    except Exception as e:
        return {"name": rel, "kind": "docx", "status": "error",
                "reason": f"DOCX 打不开：{e}", "rows": [], "warnings": [str(e)[:300]],
                "mapping": {}, "header_row": None}
    if not parts:
        return {"name": rel, "kind": "docx", "status": "no_items",
                "reason": "DOCX 中没有可读取的正文或表格", "rows": [], "warnings": [],
                "mapping": {}, "header_row": None}
    try:
        from . import llm
        rows = llm.extract_items_multimodal(parts, hint=name)
    except Exception as e:
        return {"name": rel, "kind": "docx", "status": "error",
                "reason": f"模型识别失败：{e}", "rows": [], "warnings": [str(e)[:300]],
                "mapping": {}, "header_row": None}
    if not rows:
        return {"name": rel, "kind": "docx", "status": "no_items",
                "reason": "模型未识别到物品清单（DOCX 中没有可识别的物品表格或文字）",
                "rows": [], "warnings": [], "mapping": {}, "header_row": None,
                "preview": [], "project_date": None}
    candidates = _candidate_project_params(
        "\n".join(p.get("text") or "" for p in parts if p.get("kind") == "text"))
    return {"name": rel, "kind": "docx", "status": "ok", "rows": rows,
            "warnings": ["物品由当前配置的模型从 DOCX 识别，请逐项人工核对后再交付"][:10],
            "mapping": {}, "header_row": None, "header_text": "模型识别",
            "project": {"date": None}, "preview": [], "engine": "model",
            "param_candidates": candidates}


def _parse_txt(path, rel, name, kind="txt"):
    """TXT / Markdown：识别中英文常见编码后，交当前配置的模型抽取物品清单。"""
    display = "Markdown" if kind == "md" else "TXT"
    label = "Markdown 内容" if kind == "md" else "文本内容"
    try:
        with open(path, "rb") as f:
            data = f.read(MAX_TEXT_BYTES + 1)
    except OSError as e:
        return {"name": rel, "kind": kind, "status": "error",
                "reason": f"{display} 打不开：{e}", "rows": [], "warnings": [str(e)[:300]],
                "mapping": {}, "header_row": None}
    warnings = []
    if len(data) > MAX_TEXT_BYTES:
        data = data[:MAX_TEXT_BYTES]
        warnings.append(f"{display} 文件较大，只读取了前 2 MB")
    text = _decode_text_bytes(data).replace("\x00", "").replace("\r\n", "\n").replace("\r", "\n").strip()
    if not text:
        return {"name": rel, "kind": kind, "status": "no_items",
                "reason": f"{display} 文件是空的", "rows": [], "warnings": warnings,
                "mapping": {}, "header_row": None}
    if len(text) > MAX_TEXT_CHARS:
        text = text[:MAX_TEXT_CHARS]
        warnings.append(f"{display} 内容较长，只读取了前 {MAX_TEXT_CHARS} 个字符")
    try:
        from . import llm
        rows = llm.extract_items_multimodal([{"kind": "text", "label": label, "text": text}], hint=name)
    except Exception as e:
        return {"name": rel, "kind": kind, "status": "error",
                "reason": f"模型识别失败：{e}", "rows": [], "warnings": (warnings + [str(e)[:300]])[:10],
                "mapping": {}, "header_row": None}
    if not rows:
        return {"name": rel, "kind": kind, "status": "no_items",
                "reason": f"模型未从 {display} 中识别到物品清单",
                "rows": [], "warnings": warnings[:10], "mapping": {}, "header_row": None,
                "preview": [], "project_date": None}
    warnings.append(f"物品由当前配置的模型从 {display} 识别，请逐项人工核对后再交付")
    return {"name": rel, "kind": kind, "status": "ok", "rows": rows,
            "warnings": warnings[:10], "mapping": {}, "header_row": None,
            "header_text": "模型识别", "project": {"date": None},
            "preview": [], "engine": "model",
            "param_candidates": _candidate_project_params(text)}


def _parse_file(entry):
    ext, rel, name = entry["ext"], entry["rel"], entry["name"]
    if ext in EXCEL_EXT:
        return _parse_excel(entry["path"], rel, name)
    if ext == ".pdf":
        return _parse_pdf(entry["path"], rel, name)
    if ext in IMAGE_EXT:
        return _parse_image(entry["path"], rel, name)
    if ext == ".docx":
        return _parse_docx(entry["path"], rel, name)
    if ext in (".txt", ".md", ".markdown"):
        return _parse_txt(entry["path"], rel, name, kind="md" if ext in (".md", ".markdown") else "txt")
    return {"name": rel, "kind": ext.lstrip(".") or "other", "status": "ignored",
            "reason": "不支持的文件格式，已跳过", "rows": [], "warnings": [], "mapping": {},
            "header_row": None}


# ---------------------------------------------------------------- 合并
def _rows_signature(rows):
    c = collections.Counter()
    for r in rows:
        n = re.sub(r"\s+", "", str(r.get("name") or ""))
        if not n:
            continue
        try:
            q = float(r.get("qty") or 0)
        except (TypeError, ValueError):
            q = 0
        c[n] += max(1, int(round(q))) if q else 1
    return c


def _overlap_ratio(a, b):
    if not a or not b:
        return 0.0
    common = sum((a & b).values())
    return common / max(1, min(sum(a.values()), sum(b.values())))


def _parse_archive_raw(path, sheet=None):
    entries, tmpdir = extract_files(path)
    results = []
    try:
        entries = sorted(entries, key=lambda e: _priority(e["ext"], e["name"]))
        for entry in entries:
            if entry["ext"] in ARCHIVE_EXT:
                results.append({"name": entry["rel"], "kind": "archive", "status": "ignored",
                                "reason": NESTED_ARCHIVE_MESSAGE, "rows": [],
                                "warnings": [], "mapping": {}, "header_row": None})
                continue
            # 压缩包内所有支持格式都参与解析，不再按文件名跳过合同/发票/报告等文件。
            # 是否重复交给后面的内容重合度去重判断，避免把独立资产清单漏掉。
            try:
                info = _parse_file(entry)
            except Exception as e:
                info = {"name": entry["rel"], "kind": entry["ext"].lstrip("."), "status": "error",
                        "reason": f"解析失败：{type(e).__name__}: {e}", "rows": [], "warnings": [],
                        "mapping": {}, "header_row": None}
            info["_priority"] = _priority(entry["ext"], entry["name"])
            results.append(info)
    finally:
        if tmpdir:
            shutil.rmtree(tmpdir, ignore_errors=True)

    # 结构化文件优先；同名/同内容的高优先级结果先收，后面高度重复的跳过
    results.sort(key=lambda f: (0 if f["status"] == "ok" else 1, f.get("_priority", 9)))
    accepted, all_rows = [], []
    signatures = []
    for info in results:
        rows = info.get("rows") or []
        if info["status"] == "ok" and rows:
            sig = _rows_signature(rows)
            dup = None
            for acc, asig in signatures:
                if _overlap_ratio(sig, asig) >= 0.75:
                    dup = acc
                    break
            if dup:
                info["rows_count"] = len(rows)
                info["status"] = "skipped"
                info["reason"] = f"与「{dup}」物品内容重复（重合≥75%），已跳过"
                info["rows"] = []
                continue
            signatures.append((info["name"], sig))
            info["rows_count"] = len(rows)
            accepted.append(info)
            for r in rows:
                rr = dict(r)
                rr["_source"] = info["name"]
                all_rows.append(rr)
        elif info["status"] == "ok":
            info["status"] = "no_items"
    rows_out = all_rows
    warnings, project, sections, mapping, header_row = [], {}, [], {}, None
    for info in accepted:
        for w in info.get("warnings") or []:
            warnings.append(f"[{info['name']}] {w}")
        pj = info.get("project") or {}
        for k, v in pj.items():
            if v not in (None, "") and project.get(k) in (None, ""):
                project[k] = v
        if info.get("sections"):
            for s in info["sections"]:
                sections.append({"title": s["title"], "file": info["name"]})
        if not mapping and info.get("mapping"):
            mapping = info["mapping"]
        if header_row is None and info.get("header_row"):
            header_row = info["header_row"]
    project = {**{"user": None, "dept": None, "manager": None, "mgmt_dept": None,
                  "location": None, "date": None}, **project}
    files = []
    for info in results:
        entry = {k: v for k, v in info.items() if k not in ("rows", "_priority")}
        entry.setdefault("rows_count", len(info.get("rows") or []))
        files.append(entry)
    for info in results:
        info.pop("_priority", None)
    if not rows_out:
        warnings.append("压缩包内未识别到可入库的物品明细，请检查文件是否为清单，或查看各文件识别预览")
    return {"rows": rows_out, "project": project, "sections": sections, "mapping": mapping,
            "header_row": header_row, "warnings": warnings, "files": files}


def parse_any(path, sheet=None):
    """任意支持格式（xlsx/xls/pdf/docx/txt/md/图片/zip/rar）→ 统一的 parsed 结构。"""
    key = (os.path.abspath(path), os.stat(path).st_mtime_ns, os.stat(path).st_size, sheet)
    with _CACHE_LOCK:
        if key in _CACHE:
            return _CACHE[key]
    disk_path = _disk_cache_path(key)
    cached = _load_disk_cache(disk_path)
    if cached is not None:
        with _CACHE_LOCK:
            _CACHE[key] = cached
        return cached
    ext = _ext(path)
    if _is_archive(path):
        parsed = _parse_archive_raw(path, sheet=sheet)
        parsed["sheets"] = []
    elif ext in EXCEL_EXT:
        parsed = parse_input(path, sheet=sheet)
        base_name = os.path.basename(path)
        for r in parsed["rows"]:
            r["_source"] = base_name
        parsed["files"] = [{
            "name": base_name, "kind": "excel", "status": "ok",
            "rows_count": len(parsed["rows"]), "warnings": parsed.get("warnings", []),
            "mapping": parsed.get("mapping", {}), "header_row": parsed.get("header_row"),
        }]
        try:
            from openpyxl import load_workbook
            wb = load_workbook(path, read_only=True)
            parsed["sheets"] = wb.sheetnames
            wb.close()
        except Exception:
            parsed["sheets"] = []
    elif ext == ".pdf" or ext in IMAGE_EXT or ext in TEXT_DOC_EXT:
        info = _parse_file({"path": path, "rel": os.path.basename(path),
                            "name": os.path.basename(path), "ext": ext})
        pj = info.get("project") or {}
        parsed = {"rows": info.get("rows") or [], "project": {
            "user": None, "dept": None, "manager": None, "mgmt_dept": None,
            "location": None, "date": pj.get("date")}, "sections": [], "mapping": {},
            "header_row": None, "warnings": info.get("warnings") or [], "files": [{
                k: v for k, v in info.items() if k != "rows"}],
            "sheets": [], "preview": info.get("preview")}
        for r in parsed["rows"]:
            r["_source"] = os.path.basename(path)
    else:
        raise RuntimeError(f"不支持的文件格式：{ext or '未知'}（支持 xlsx/xls/pdf/docx/txt/md/图片/zip/rar）")
    with _CACHE_LOCK:
        _CACHE[key] = parsed
    if disk_path:
        _save_disk_cache(disk_path, parsed)
    return parsed
