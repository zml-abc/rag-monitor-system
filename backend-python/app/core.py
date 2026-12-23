# -*- coding: utf-8 -*-
"""跨路由共享的运行状态与业务适配函数（由原 web.py 抽取）。"""
import datetime
import json
import os
import re
import threading

from rk_system import config, llm, workbench
from rk_system.archive import parse_any
from rk_system.pipeline import prepare_groups
from rk_system.templates import gb_codes

PARAM_KEYS = ("unit_kw", "project_code", "date", "dept", "use_dept", "manager", "user", "location",
              "book_name")

# 进程内索引：job_id -> {out_path, name}；上传路径 -> 元信息
JOBS: dict[str, dict] = {}
UPLOAD_NAMES: dict[str, str] = {}
UPLOAD_FILES: dict[str, dict] = {}
_UPLOAD_LOCK = threading.Lock()


def save_upload(data: bytes, filename: str | None) -> str:
    """把上传内容写入 RK_OUT_DIR，返回可再次引用的绝对路径。"""
    import uuid

    base = os.path.basename(filename or "输入") or "输入"
    ext = os.path.splitext(base)[1] or ".xlsx"
    path = os.path.join(config.OUT_DIR, f"upload_{uuid.uuid4().hex[:8]}{ext}")
    with open(path, "wb") as f:
        f.write(data)
    stem = os.path.splitext(base)[0]
    with _UPLOAD_LOCK:
        UPLOAD_NAMES[path] = stem
        UPLOAD_FILES[path] = {"name": base, "stem": stem, "size": len(data)}
    return path


def upload_meta(path: str) -> dict:
    return UPLOAD_FILES.get(path) or {}


def discard_upload_if_unused(path: str | None) -> None:
    """工具处理成功后清理临时上传文件；仍被任何任务引用的文件不删。"""
    if not path or not os.path.basename(path).startswith("upload_"):
        return
    absolute = os.path.abspath(path)
    try:
        for task in workbench._load().get("tasks", []):
            if os.path.abspath(task.get("upload_path") or "") == absolute:
                return
            for item in task.get("generated_files") or []:
                if os.path.abspath(item.get("path") or "") == absolute:
                    return
    except Exception:
        return
    try:
        if os.path.isfile(path):
            os.remove(path)
    except OSError:
        return
    with _UPLOAD_LOCK:
        UPLOAD_FILES.pop(path, None)
        UPLOAD_NAMES.pop(path, None)


def normalize_cls_override(value) -> str | None:
    """校验人工修正的资产分类：必须是国标末级 `编码-名称`。空值返回 ""，非法返回 None。"""
    text = str(value or "").strip()
    if not text:
        return ""
    matched = re.match(r"^([A-Za-z0-9]+)\s*-\s*(.+?)$", text)
    if not matched:
        return None
    code, name = matched.group(1), matched.group(2).strip()
    row = gb_codes().get(code)
    if not row or row[0] != name or row[1] != "√":
        return None
    return f"{code}-{row[0]}"


APP_SETTINGS_FILE = os.path.join(config.OUT_DIR, "app_settings.json")
DEFAULT_APP_SETTINGS = {"theme": "light", "density": "comfortable",
                        "confirmDelete": True, "previewRows": 200}


def sanitize_app_settings(raw) -> dict:
    raw = raw if isinstance(raw, dict) else {}
    try:
        rows = int(raw.get("previewRows", DEFAULT_APP_SETTINGS["previewRows"]))
    except (TypeError, ValueError):
        rows = 200
    return {
        "theme": "dark" if raw.get("theme") == "dark" else "light",
        "density": "compact" if raw.get("density") == "compact" else "comfortable",
        "confirmDelete": bool(raw.get("confirmDelete", True)),
        "previewRows": max(50, min(2000, rows)),
    }


def load_app_settings() -> dict | None:
    if not os.path.exists(APP_SETTINGS_FILE):
        return None
    try:
        with open(APP_SETTINGS_FILE, encoding="utf-8") as f:
            return sanitize_app_settings(json.load(f))
    except Exception:
        return None


def save_app_settings(settings) -> dict:
    clean = sanitize_app_settings(settings)
    tmp = APP_SETTINGS_FILE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(clean, f, ensure_ascii=False, indent=1)
    os.replace(tmp, APP_SETTINGS_FILE)
    return clean


def cleanup_task_files(task: dict | None) -> None:
    if not task:
        return
    out_root = os.path.abspath(config.OUT_DIR) + os.sep
    paths = [task.get("upload_path")]
    paths += [item.get("path") for item in (task.get("generated_files") or [])]
    if task.get("generated_path"):
        paths.append(task.get("generated_path"))
    for path in paths:
        if not path:
            continue
        absolute = os.path.abspath(path)
        if absolute.startswith(out_root) and os.path.isfile(absolute):
            try:
                os.remove(absolute)
            except OSError:
                pass
    targets = {os.path.abspath(x) for x in paths if x}
    for key, value in list(JOBS.items()):
        if os.path.abspath(value.get("out_path") or "") in targets:
            JOBS.pop(key, None)


def serialize_parsed(parsed, prep, path, params, task=None, display_name=None) -> dict:
    """统一的解析结果 JSON（/api/parse 与 /api/tasks/{id} 共用）。"""
    if display_name:
        base = os.path.basename(path)
        for group in prep.get("groups", []):
            for item in group.get("preview", []):
                if item.get("source") == base:
                    item["source"] = display_name
        files = parsed.get("files") or []
        if len(files) == 1 and files[0].get("name") == base:
            files[0]["name"] = display_name
    rows = [{**row, "date": row["date"].isoformat() if row.get("date") else None}
            for row in parsed["rows"]]
    project = {k: (v.isoformat() if hasattr(v, "isoformat") else v)
               for k, v in (parsed.get("project") or {}).items()}
    files_out = []
    prep_file_list = [f for f in (prep.get("files") or []) if f.get("name")]
    prep_files = {f.get("name"): f for f in prep_file_list}
    parsed_file_list = parsed.get("files") or []
    matched_prep = set()
    for index, file in enumerate(parsed_file_list):
        item = dict(file)
        meta = prep_files.get(file.get("name"))
        if meta is None and len(prep_file_list) == len(parsed_file_list):
            meta = prep_file_list[index]
        if meta:
            matched_prep.add(meta.get("name"))
            for key in ("index", "label", "display_name", "missing", "effective_params"):
                if key in meta:
                    item[key] = meta[key]
        files_out.append(item)
    for meta in prep_file_list:
        if meta.get("name") not in matched_prep:
            files_out.append(dict(meta))
    groups = []
    for group in prep.get("groups", []):
        groups.append({k: v for k, v in group.items()
                       if k not in ("rows", "columns", "required", "template_path",
                                    "template_sheet", "missing_full", "missing_entries",
                                    "write_rows")})
    out = {
        "path": path, "sheets": parsed.get("sheets", []), "rows": rows,
        "raw_count": len(parsed["rows"]), "items": prep.get("items", []),
        "groups": groups, "total_items": prep.get("total_items", len(prep.get("items", []))),
        "mapping": parsed.get("mapping", {}), "header_row": parsed.get("header_row"),
        "sections": parsed.get("sections", []), "project": project,
        "warnings": (parsed.get("warnings") or []) + (prep.get("warnings") or []),
        "excluded": prep.get("excluded", []), "files": files_out,
        "file_params": prep.get("file_params") or {},
        "file_values": prep.get("file_values") or {},
        "file_missing": prep.get("file_missing") or [],
        "param_issues": prep.get("param_issues") or [],
        "param_candidates": prep.get("param_candidates") or {},
        "missing": prep.get("missing", []), "missing_full": prep.get("missing_full", []),
        "missing_text": prep.get("missing_text", ""),
        "fee_rows": prep.get("fee_rows", []),
        "bundles": prep.get("bundles", []),
        "params": {k: v for k, v in (params or {}).items() if v not in (None, "")},
    }
    if task:
        out["task_id"] = task.get("id")
        out["task_name"] = task.get("name")
        out["task_sheet"] = task.get("sheet")
        out["params"] = task.get("params") or out["params"]
        out["file_params"] = task.get("file_params") or out["file_params"]
        out["generated_params"] = task.get("generated_params") or {}
        out["chat"] = task.get("chat") or []
        jobs = []
        for generated in task.get("generated_files") or []:
            if os.path.exists(generated.get("path") or ""):
                jobs.append({k: generated.get(k) for k in (
                    "id", "name", "template_id", "template_name", "rows", "missing",
                    "missing_text", "validation", "ai_fields", "source", "file_label")})
        if not jobs and task.get("generated_id") and os.path.exists(task.get("generated_path") or ""):
            jobs.append({"id": task["generated_id"], "name": task.get("generated_name"),
                         "rows": task.get("generated_rows"), "missing": task.get("missing") or [],
                         "template_id": "device", "template_name": "设备及家具资产信息卡"})
        out["last_jobs"] = jobs
        if jobs:
            out["last_job"] = jobs[0]
    return out


def blank_task_payload(task: dict) -> dict:
    """空白对话（还没有上传文件）的加载结果。"""
    return {"task_id": task.get("id"), "task_sheet": None, "path": None, "sheets": [],
            "task_name": task.get("name"),
            "rows": [], "raw_count": 0, "items": [], "groups": [], "total_items": 0,
            "mapping": {}, "header_row": None,
            "sections": [], "project": {}, "warnings": [], "files": [], "missing": [],
            "missing_text": "", "params": task.get("params") or {},
            "file_params": task.get("file_params") or {}, "file_values": {},
            "file_missing": [], "param_issues": [], "param_candidates": {},
            "chat": task.get("chat") or [], "fee_rows": [], "bundles": [],
            "last_job": None, "last_jobs": [], "generated_params": {}}


AI_SYSTEM = (
    "你是“入库信息卡自动回填系统”的工作台助手，服务对象是学校资产入库经办人。"
    "请完成两件事：1) 根据用户当前消息和任务上下文回答；2) 如果用户在“当前这条用户消息”里明确给出了本任务的项目参数"
    "（项目代码、日期、管理部门、使用部门、管理人、使用人、存放地点、单位），把这些值提取到 params；"
    "不要从上下文/历史消息推测或编造学校未提供的信息。"
    "只输出一个 JSON 对象，不要代码块、不要多余解释，格式："
    '{"reply":"给用户的简洁中文回答","params":{"project_code":null,"date":null,"dept":null,"use_dept":null,"manager":null,'
    '"user":null,"location":null,"unit_kw":null}}。'
    "reply 控制在 400 字以内、必要时用短列表，涉及国标分类/金额/日期等要提醒人工复核；"
    "params 没有提到的字段填 null；date 用 YYYY-MM-DD；项目代码用字符串（21 位或 4403）。"
)

AI_PARAM_KEYMAP = {
    "project_code": "project_code", "项目代码": "project_code",
    "date": "date", "日期": "date", "取得日期": "date", "验收日期": "date",
    "到货日期": "date", "取得/验收日期": "date",
    "dept": "dept", "管理部门": "dept", "部门": "dept",
    "use_dept": "use_dept", "使用部门": "use_dept",
    "manager": "manager", "管理人": "manager", "管理责任人": "manager",
    "user": "user", "使用人": "user",
    "location": "location", "存放地点": "location", "地点": "location",
    "unit_kw": "unit_kw", "单位": "unit_kw", "单位关键字": "unit_kw",
}


def parse_ai_reply(reply: str) -> tuple[str, dict]:
    """模型回复解析：期望 {"reply":..., "params":{...}}；不是 JSON 时原样作为回复。"""
    raw = (reply or "").strip().replace("```json", "").replace("```JSON", "").replace("```", "").strip()
    start = next((i for i, ch in enumerate(raw) if ch == "{"), None)
    if start is not None:
        try:
            obj, _ = json.JSONDecoder().raw_decode(raw[start:])
            if isinstance(obj, dict) and any(k in obj for k in ("reply", "answer", "params")):
                text = obj.get("reply")
                if text is None:
                    text = obj.get("answer")
                if text is None:
                    text = raw
                params_obj = obj.get("params")
                if not isinstance(params_obj, dict) and any(k in obj for k in AI_PARAM_KEYMAP.values()):
                    params_obj = obj
                params = {}
                if isinstance(params_obj, dict):
                    from rk_system.parse_input import _to_date
                    for key, value in params_obj.items():
                        field = AI_PARAM_KEYMAP.get(str(key).strip(), str(key).strip())
                        if field not in PARAM_KEYS or value in (None, "", "null", "None"):
                            continue
                        text_value = str(value).strip()
                        if field == "date":
                            parsed_date = _to_date(text_value)
                            if not parsed_date:
                                continue
                            text_value = parsed_date.isoformat()
                        elif field == "project_code":
                            text_value = text_value.replace(" ", "")
                            if text_value.endswith(".0"):
                                text_value = text_value[:-2]
                        if text_value:
                            params[field] = text_value
                return str(text).strip(), params
        except Exception:
            pass
    return raw, {}


def task_context(task: dict) -> str:
    """把当前任务压缩成给模型看的上下文（按名称汇总，避免提交几千行）。"""
    from collections import Counter

    parsed = parse_any(task["upload_path"], sheet=task.get("sheet"))
    params = task.get("params") or {}
    prep = prepare_groups(parsed, project_code=params.get("project_code") or None,
                          date=params.get("date") or None, dept=params.get("dept") or None,
                          use_dept=params.get("use_dept") or None,
                          manager=params.get("manager") or None, user=params.get("user") or None,
                          location=params.get("location") or None, unit_name=params.get("unit_kw") or None,
                          item_overrides=task.get("item_overrides") or {},
                          field_overrides=task.get("field_overrides") or {},
                          book_name=params.get("book_name") or None,
                          file_params=task.get("file_params") or {})
    lines = [f"当前任务文件：{task.get('name')}",
             f"解析源表行数：{len(parsed.get('rows', []))}；合并后物品数：{prep.get('total_items', 0)}"]
    values = {"project_code": params.get("project_code"), "date": params.get("date"),
              "dept": params.get("dept"), "use_dept": params.get("use_dept"),
              "manager": params.get("manager"), "location": params.get("location")}
    lines.append("单位关键字：" + (params.get("unit_kw") or "（未填）"))
    for key, label in (("project_code", "项目代码"), ("date", "日期"), ("dept", "管理部门"),
                       ("use_dept", "使用部门"), ("manager", "管理人"), ("location", "存放地点")):
        value = values.get(key)
        lines.append(f"{label}：{value if value not in (None, '') else '（未填）'}")
    groups = prep.get("groups") or []
    if groups:
        lines.append("按模板分组：")
        for group in groups:
            lines.append(f"- {group.get('template_name') or '模板未判定'}：{group.get('item_count', 0)} 项，"
                         f"{group.get('row_count', 0)} 行" +
                         (f"，待补全 {len(group.get('missing') or [])} 项" if group.get("missing") else ""))
            if group.get("ai_fields"):
                lines.append("  AI提取字段（需人工复核）：" + "、".join(group["ai_fields"].keys()))
    if prep.get("fee_rows"):
        lines.append("非资产费用行（已平摊到资产原值）：" + "、".join(
            f"{item.get('name', '')} {item.get('amount') if item.get('amount') is not None else '金额缺失'} 元"
            for item in prep["fee_rows"]))
    if prep.get("missing_full"):
        lines.append("待补全：\n" + "\n".join(prep["missing_full"]))
    else:
        lines.append("待补全：无")
    counts = Counter(str(row.get("name") or "").strip() for row in parsed.get("rows", []))
    names = [(name, count) for name, count in counts.most_common() if name]
    if names:
        lines.append("物品（按名称汇总源表数量，前 60 个）：")
        for name, count in names[:60]:
            lines.append(f"- {name} ×{count}")
        if len(names) > 60:
            lines.append(f"……另有 {len(names) - 60} 个名称未列出")
    files = parsed.get("files") or []
    if files:
        lines.append("文件解析情况：")
        for item in files[:15]:
            lines.append(f"- {item.get('name')}：{item.get('status')}" +
                         (f"（{item.get('reason')}）" if item.get("reason") else ""))
    return "\n".join(lines)[:7000]


def task_parsed_prep(task: dict):
    """重新解析任务的上传文件并生成分组（任务加载与聊天共用）。"""
    parsed = parse_any(task["upload_path"], sheet=task.get("sheet"))
    params = task.get("params") or {}
    prep = prepare_groups(
        parsed, project_code=params.get("project_code") or None,
        date=params.get("date") or None, dept=params.get("dept") or None,
        use_dept=params.get("use_dept") or None, manager=params.get("manager") or None,
        user=params.get("user") or None, location=params.get("location") or None,
        unit_name=params.get("unit_kw") or None,
        item_overrides=task.get("item_overrides") or {},
        field_overrides=task.get("field_overrides") or {},
        book_name=params.get("book_name") or None,
        file_params=task.get("file_params") or {})
    return parsed, prep


def llm_status() -> dict:
    """给前端的轻量模型状态（不暴露 Key）。"""
    config_data = llm.public_config()
    active = config_data.get("active_profile") or {}
    return {"active": config_data.get("active"), "profile": active.get("name"),
            "model": active.get("model"), "has_key": bool(active.get("has_key")),
            "ready": llm.model_ready()}


def now_iso() -> str:
    return datetime.datetime.now().isoformat(timespec="seconds")
