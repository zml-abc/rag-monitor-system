# -*- coding: utf-8 -*-
"""端到端：输入（xlsx/zip/pdf/图片）→ 单件资产行 → 信息卡 + 校验报告 + 待补全清单。"""
import copy
import datetime
import hashlib
import json
import os
import re

from . import config, llm, template_registry
from .archive import parse_any
from .config import DEVICE_DEFAULTS
from .fill import fill_card
from .templates import gb_codes
from .validate import validate_card


PARAM_KEYS = ("unit_kw", "project_code", "date", "dept", "use_dept", "manager", "user",
              "location", "book_name")
PROJECT_FIELD_LABELS = (("date", "取得/验收日期"), ("dept", "管理部门"),
                        ("manager", "管理人"), ("project_code", "项目代码"),
                        ("location", "存放地点"))


def _coerce_param_date(value):
    """把日期参数转成 date；空值返回 None，非法字符串也返回 None（由前置校验提示）。"""
    if value in (None, ""):
        return None
    if isinstance(value, datetime.datetime):
        return value.date()
    if isinstance(value, datetime.date):
        return value
    text = str(value).strip()
    if not text:
        return None
    try:
        return datetime.date.fromisoformat(text[:10])
    except ValueError:
        return None


def _serialize_param_values(values):
    out = {}
    for key in PARAM_KEYS:
        value = (values or {}).get(key)
        if value in (None, ""):
            continue
        out[key] = value.isoformat() if hasattr(value, "isoformat") else str(value)
    return out


def _base_param_values(parsed, *, project_code=None, date=None, dept=None, use_dept=None,
                       manager=None, user=None, location=None, unit_name=None, book_name=None):
    pj = parsed.get("project") or {}
    base = {
        "project_code": project_code or pj.get("project_code") or "",
        "date": date or pj.get("date") or "",
        "dept": dept or pj.get("mgmt_dept") or "",
        "use_dept": use_dept or pj.get("dept") or "",
        "manager": manager or pj.get("manager") or "",
        "user": user or pj.get("user") or "",
        "location": location or pj.get("location") or "",
        "unit_kw": unit_name or "",
        "book_name": book_name or "",
    }
    if not base["use_dept"]:
        base["use_dept"] = base["dept"]
    return base


def _effective_param_values(base, overrides=None):
    """任务默认参数 + 单个文件覆盖参数，返回原始值（日期暂不转对象）。"""
    out = dict(base or {})
    for key, value in (overrides or {}).items():
        if key not in PARAM_KEYS or value in (None, ""):
            continue
        out[key] = str(value).strip() if not isinstance(value, (datetime.date, datetime.datetime)) else value
    if not out.get("use_dept"):
        out["use_dept"] = out.get("dept") or ""
    return out


def _row_param_values(raw):
    out = dict(raw or {})
    out["date"] = _coerce_param_date(out.get("date"))
    return out


def _display_source_name(name):
    text = str(name or "").replace("\\", "/")
    if "/" in text:
        return " / ".join(part for part in text.split("/") if part)
    return os.path.basename(text)


def _file_entries(parsed):
    """返回有物品行的来源文件，并给客户可引用的稳定编号：文件1、文件2…"""
    rows = parsed.get("rows") or []
    counts = {}
    for row in rows:
        source = row.get("_source")
        if source:
            counts[source] = counts.get(source, 0) + 1
    out, seen = [], set()
    for file in parsed.get("files") or []:
        name = file.get("name") or ""
        if not name or name in seen:
            continue
        count = counts.get(name, 0)
        if count <= 0 and not file.get("rows_count"):
            continue
        seen.add(name)
        out.append({
            "index": len(out) + 1,
            "label": f"文件{len(out) + 1}",
            "name": name,
            "display_name": _display_source_name(name),
            "kind": file.get("kind") or os.path.splitext(name)[1].lstrip("."),
            "status": file.get("status"),
            "rows_count": count or file.get("rows_count") or 0,
        })
    # 没有 files 元数据的测试/旧解析结果，按行来源补齐。
    for source, count in counts.items():
        if source in seen:
            continue
        seen.add(source)
        out.append({
            "index": len(out) + 1, "label": f"文件{len(out) + 1}", "name": source,
            "display_name": _display_source_name(source),
            "kind": os.path.splitext(str(source))[1].lstrip("."), "status": "ok",
            "rows_count": count,
        })
    return out


def normalize_file_params(parsed, raw):
    """把前端/群回复里的文件级参数统一成 {来源文件名: {参数: 值}}。

    兼容 key 为来源文件名、文件名、序号、文件1、file1、file_1 等写法；空值表示继承任务默认。
    """
    if isinstance(raw, str):
        try:
            raw = json.loads(raw)
        except Exception:
            raw = {}
    if not isinstance(raw, dict):
        return {}
    entries = _file_entries(parsed)
    aliases = {}
    for entry in entries:
        names = {
            entry["name"], entry["display_name"], str(entry["index"]),
            entry["label"], f"file{entry['index']}", f"file_{entry['index']}",
            f"文件 {entry['index']}", f"文件{entry['index']}",
        }
        for alias in names:
            aliases[str(alias).strip().lower()] = entry["name"]
    out = {}
    for raw_key, raw_values in raw.items():
        source = aliases.get(str(raw_key).strip().lower())
        if not source or not isinstance(raw_values, dict):
            continue
        entry = out.setdefault(source, {})
        for key, value in raw_values.items():
            if key not in PARAM_KEYS or value in (None, ""):
                continue
            text = str(value).strip()
            if text:
                entry[key] = text
        if not entry:
            out.pop(source, None)
    return out


def resolve_file_name(parsed, key):
    """把 文件1 / file1 / 1 / 来源文件名 解析成解析结果里的来源文件名。"""
    text = str(key or "").strip().lower()
    if not text:
        return None
    for entry in _file_entries(parsed):
        aliases = {
            entry["name"], entry["display_name"], str(entry["index"]),
            entry["label"], f"file{entry['index']}", f"file_{entry['index']}",
            f"文件 {entry['index']}", f"文件{entry['index']}",
        }
        if text in {str(alias).strip().lower() for alias in aliases}:
            return entry["name"]
    return None


def _missing_project_fields(values):
    out = []
    for key, label in PROJECT_FIELD_LABELS:
        if (values or {}).get(key) in (None, ""):
            out.append(label)
    return out


def validate_project_params(parsed, params=None, file_params=None):
    """生成前校验项目参数格式；按文件返回问题，不阻止生成但给出明确提示。"""
    params = params or {}
    base = _base_param_values(
        parsed, project_code=params.get("project_code") or None,
        date=params.get("date") or None, dept=params.get("dept") or None,
        use_dept=params.get("use_dept") or None, manager=params.get("manager") or None,
        user=params.get("user") or None, location=params.get("location") or None,
        unit_name=params.get("unit_kw") or None, book_name=params.get("book_name") or None,
    )
    overrides = normalize_file_params(parsed, file_params or {})
    issues = []
    for entry in _file_entries(parsed):
        values = _effective_param_values(base, overrides.get(entry["name"]))
        pc = str(values.get("project_code") or "").strip()
        if pc.endswith(".0"):
            pc = pc[:-2]
        if pc and not (pc == "4403" or re.fullmatch(r"\d{21}", pc)):
            issues.append({"file_index": entry["index"], "file_label": entry["label"],
                           "file": entry["display_name"], "field": "project_code",
                           "message": f"项目代码位数异常：{pc}"})
        raw_date = values.get("date")
        if raw_date not in (None, "") and _coerce_param_date(raw_date) is None:
            issues.append({"file_index": entry["index"], "file_label": entry["label"],
                           "file": entry["display_name"], "field": "date",
                           "message": f"取得/验收日期格式异常：{raw_date}"})
    return issues


def param_candidates(parsed, params=None, file_params=None):
    """从源表/文件识别到的项目元数据生成候选值，供客户确认后使用。"""
    params = params or {}
    base = _base_param_values(
        parsed, project_code=params.get("project_code") or None,
        date=params.get("date") or None, dept=params.get("dept") or None,
        use_dept=params.get("use_dept") or None, manager=params.get("manager") or None,
        user=params.get("user") or None, location=params.get("location") or None,
        unit_name=params.get("unit_kw") or None, book_name=params.get("book_name") or None,
    )
    overrides = normalize_file_params(parsed, file_params or {})
    pj = parsed.get("project") or {}
    file_by_name = {f.get("name"): f for f in (parsed.get("files") or [])}
    candidates = {}
    for entry in _file_entries(parsed):
        eff = _effective_param_values(base, overrides.get(entry["name"]))
        file_meta = file_by_name.get(entry["name"]) or {}
        file_project = file_meta.get("project") or {}
        source_values = {
            "date": pj.get("date") or file_project.get("date"),
            "dept": pj.get("mgmt_dept") or pj.get("dept"),
            "manager": pj.get("manager"),
            "user": pj.get("user"),
            "location": pj.get("location"),
            "project_code": pj.get("project_code"),
        }
        source_values.update(file_meta.get("param_candidates") or {})
        row_values = {"date": None, "dept": None, "manager": None, "user": None,
                      "location": None, "project_code": None}
        # 源表 project 字段优先；如果没有，再看该文件行内是否带了识别到的项目字段。
        for row in parsed.get("rows") or []:
            if row.get("_source") != entry["name"]:
                continue
            for key in row_values:
                if not row_values[key] and row.get(key) not in (None, ""):
                    row_values[key] = row.get(key)
        found = {}
        merged_candidates = {**row_values, **source_values}
        for key, value in merged_candidates.items():
            if value in (None, ""):
                continue
            text = value.isoformat() if hasattr(value, "isoformat") else str(value).strip()
            if text and str(eff.get(key) or "").strip() != text:
                found[key] = text
        if found:
            candidates[entry["name"]] = found
    return candidates


def load_json(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def _alias_hits(unit_keyword, table):
    """单位别名（如 示例→正式单位名）→ [(别名, 正式单位名)]。"""
    if not unit_keyword or not os.path.exists(config.UNIT_ALIASES):
        return []
    aliases = load_json(config.UNIT_ALIASES)
    hits = []
    for alias, target in aliases.items():
        if target not in table:
            continue
        if alias in unit_keyword or unit_keyword in alias:
            if (alias, target) not in hits:
                hits.append((alias, target))
    return hits


def unit_candidates(unit_keyword, n=5):
    """按单位名关键字查 [(单位, [(代码, 资产数)...], 资产总数)]；支持别名。"""
    table = load_json(config.UNIT_PROJECT_CODES)
    if not unit_keyword:
        return []
    results, seen = [], set()
    for u, e in table.items():
        if unit_keyword in u:
            results.append((u, e["codes"][:n], e["assets"]))
            seen.add(u)
    for alias, target in _alias_hits(unit_keyword, table):
        if target not in seen:
            e = table[target]
            results.append((f"{target}（{alias}）", e["codes"][:n], e["assets"]))
            seen.add(target)
    return results


def dept_candidates(unit_keyword):
    table = load_json(config.UNIT_DEPARTMENTS)
    for u, e in table.items():
        if unit_keyword and unit_keyword in u:
            # 历史数据存的是 [「部门 / 管理人」, 次数]，Web 端只需前 3 个组合文本
            return [item[0] if isinstance(item, (list, tuple)) else str(item)
                    for item in e["dept_mgr"][:3]]
    for alias, target in _alias_hits(unit_keyword, table):
        e = table.get(target)
        if e:
            return [item[0] if isinstance(item, (list, tuple)) else str(item)
                    for item in e.get("dept_mgr", [])[:3]]
    return []


def section_class_map():
    p = os.path.join(config.DATA_DIR, "section_class_map.json")
    return load_json(p) if os.path.exists(p) else {}


def name_class_map():
    p = os.path.join(config.DATA_DIR, "name_class_map.json")
    return load_json(p) if os.path.exists(p) else {}


def _load_ai_class_map():
    p = os.path.join(config.DATA_DIR, "ai_class_map.json")
    return load_json(p) if os.path.exists(p) else {}


def _save_ai_class_map(m):
    p = os.path.join(config.DATA_DIR, "ai_class_map.json")
    tmp = p + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(m, f, ensure_ascii=False, indent=1)
    os.replace(tmp, p)


def _gb_label(code):
    g = gb_codes().get(code)
    return f"{code}-{g[0]}" if g else code


def _round_value(x):
    if isinstance(x, float):
        r = round(x, 2)
        if abs(r - x) < 1e-9:
            return r
    return x


_COOKING_ELECTRIC_CLASS = "A02061899"


def _rule_class_code(name):
    """给常见厨房电器一个稳定分类，避免模型把电磁蒸柜/锅炉判成“炊事机械”。"""
    text = re.sub(r"\s+", "", str(name or "")).upper()
    if not text:
        return None
    if ("蒸柜" in text or "蒸饭柜" in text) and ("电磁" in text or "电" in text):
        return _COOKING_ELECTRIC_CLASS
    if ("大锅" in text or "锅炉" in text) and ("电磁" in text or "电" in text):
        return _COOKING_ELECTRIC_CLASS
    if "收集槽" in text and "雨水" in text:
        return "A01020200"
    return None


def _classify(r, overrides, scmap, ncmap, gb):
    """返回 (国标分类字符串或 None)。"""
    cls = r["cls"]
    if cls and not re.match(r"^[A-Za-z0-9]+-", cls):
        code = next((c for c, g in gb.items() if g[0] == cls and g[1] == "√"), None)
        cls = _gb_label(code) if code else ""
    if not cls or "-" not in cls:
        ov = overrides.get(r["name"]) or overrides.get(r["section"] or "")
        if ov:
            cls = _gb_label(ov) if "-" not in ov else ov
    if not cls or "-" not in cls:
        code = _rule_class_code(r.get("name"))
        if code:
            cls = _gb_label(code)
    if not cls or "-" not in cls:
        code = ncmap.get(r["name"])
        if code:
            cls = _gb_label(code)
    if not cls or "-" not in cls:
        code = scmap.get(r["section"] or "")
        if code:
            cls = _gb_label(code)
    return cls if cls and "-" in cls else None


def _unit_price_and_total(r):
    def number(value):
        return float(value) if isinstance(value, (int, float)) and not isinstance(value, bool) else None

    price, qty, total = number(r.get("price")), number(r.get("qty")), number(r.get("total"))
    if price is None and qty and total is not None:
        price = total / qty
    if total is None and price is not None and qty:
        total = price * qty
    return price, total


def _non_asset_reason(r):
    """A01 房屋和构筑物类的小额附属项，未达入固标准时不再单独生成信息卡。"""
    cls = str(r.get("_cls_resolved") or r.get("cls") or "")
    code = cls.split("-", 1)[0].strip().upper()
    if not code.startswith("A01"):
        return ""
    price, total = _unit_price_and_total(r)
    if price is None or price <= 0 or total is None:
        return ""
    if price >= 1000 or total >= 20000:
        return ""
    return f"未达到入固标准（单价 {price:g} 元，合计 {total:g} 元）"


def _join_names(names):
    uniq = []
    seen = set()
    for n in names:
        if n not in seen:
            seen.add(n)
            uniq.append(n)
    return uniq


def _is_book_class(cls):
    """资产分类是否属于“图书和档案”大类（A04）。"""
    code = str(cls or "").split("-", 1)[0].strip().upper()
    return code.startswith("A04")


def _param_sig(params):
    """分组时区分不同文件参数（日期/部门/管理人不同不应强行合并）。"""
    p = params or {}
    return tuple(str(p.get(k) or "") for k in
                 ("project_code", "date", "dept", "use_dept", "manager", "user", "location"))


def _merge_book_groups(groups, book_name=None):
    """图书汇总规则：同一模板内的所有图书合并为一行，数量、原值取全部图书合计。

    图书按批次入账，不按每个书名逐条出卡；其它物品仍沿用原来的分组规则。
    """
    book_keys = [k for k, g in groups.items() if _is_book_class(g.get("cls"))]
    if len(book_keys) < 2:
        return groups
    by_sig = {}
    for key in book_keys:
        by_sig.setdefault(_param_sig(groups[key].get("params")), []).append(key)
    summaries = {}
    for sig, keys in by_sig.items():
        if len(keys) < 2:
            continue
        books = [groups[k] for k in keys]
        qty_total = 0
        has_qty = False
        qty_missing = False
        total_sum = 0.0
        has_value = False
        value_missing = False
        units, classes = [], []
        sources = []
        extras, source_extras = {}, {}
        ai_fields = set()
        for g in books:
            q = g.get("qty")
            if isinstance(q, (int, float)) and q > 0:
                qty_total += q
                has_qty = True
            else:
                qty_missing = True
            if g.get("has_value"):
                total_sum += float(g.get("total") or 0)
                has_value = True
            if g.get("value_missing") or not g.get("has_value"):
                value_missing = True
            if g.get("unit"):
                units.append(str(g["unit"]).strip())
            if g.get("cls") and g["cls"] not in classes:
                classes.append(g["cls"])
            for s in g.get("sources") or []:
                if s not in sources:
                    sources.append(s)
            for k, v in (g.get("extras") or {}).items():
                if v not in (None, "") and k not in extras:
                    extras[k] = v
            for k, v in (g.get("source_extras") or {}).items():
                if v not in (None, "") and k not in source_extras:
                    source_extras[k] = v
            ai_fields |= set(g.get("ai_fields") or [])

        unit = max(set(units), key=units.count) if units else ""
        cls = classes[0] if classes else None
        if len(classes) > 1:
            cls = next((c for c in classes if str(c).startswith("A04010199")), cls)
        p = books[0].get("params") or {}
        name = (p.get("book_name") or book_name or "图书").strip() or "图书"
        summaries[sig] = {
            "name": name, "spec": "", "unit": unit, "price": None, "cls": cls,
            "brand": "", "qty": qty_total if has_qty else None,
            "total": total_sum, "has_value": has_value, "value_missing": value_missing,
            "qty_missing": qty_missing or not has_qty, "notes": [], "sources": sources,
            "extras": extras, "source_extras": source_extras, "ai_fields": ai_fields,
            "_book_summary": True, "params": p,
        }
    if not summaries:
        return groups
    out = {}
    inserted = set()
    for k, g in groups.items():
        if k in book_keys:
            sig = _param_sig(g.get("params"))
            if sig in summaries:
                if sig not in inserted:
                    out[("__book_summary__", sig)] = summaries[sig]
                    inserted.add(sig)
                continue
        out[k] = g
    return out


_MONEY_SPLIT_FIELDS = ("资产原值（元）", "财政拨款（元）", "账面价值（元）")


def _allocate_money(total, n):
    """把一笔金额按分尽量平均拆成 n 份，余数补到前几份，保证合计不变。"""
    if not isinstance(total, (int, float)) or isinstance(total, bool):
        return [total] * n
    from decimal import Decimal, ROUND_HALF_UP
    cents = int((Decimal(str(total)) * 100).quantize(Decimal("1"), rounding=ROUND_HALF_UP))
    base, rem = divmod(cents, n)
    return [(base + (1 if i < rem else 0)) / 100 for i in range(n)]


def _expand_rows_for_write(rows, columns):
    """非图书的计数类资产：数量 N 拆成 N 行、每行数量 1；金额按分拆开、合计不变。

    图书（A04）保留汇总行；面积类模板（数量/面积、数量/建筑面积）不拆。
    预览仍用未拆的折叠行（见 prepare_card 的 rows），只有生成写入时才展开。
    """
    cols = set(columns or [])
    if "数量" not in cols:
        return list(rows)
    out = []
    for row in rows:
        qty = row.get("数量")
        if (_is_book_class(row.get("资产分类")) or row.get("_book_summary")
                or not isinstance(qty, (int, float)) or isinstance(qty, bool)
                or qty <= 1 or abs(qty - round(qty)) > 1e-9):
            out.append(row)
            continue
        n = int(round(qty))
        shares = {}
        for field in _MONEY_SPLIT_FIELDS:
            v = row.get(field)
            if isinstance(v, (int, float)) and not isinstance(v, bool):
                shares[field] = _allocate_money(v, n)
        for i in range(n):
            r = copy.deepcopy(row)
            r["数量"] = 1
            for field, values in shares.items():
                r[field] = values[i]
            r["_split_qty"] = n
            r["_split_index"] = i + 1
            out.append(r)
    return out


def _classification_state(class_overrides=None):
    scmap, ncmap = section_class_map(), name_class_map()
    overrides = class_overrides or {}
    gb = gb_codes()
    ai_map = _load_ai_class_map()
    if ai_map:
        ncmap = dict(ncmap)
        for k, v in ai_map.items():
            if k not in ncmap:
                ncmap[k] = v
    return scmap, ncmap, overrides, gb, ai_map


def ensure_classification(parsed, class_overrides=None, auto_classify=True):
    """给所有源行计算分类，并对未命中知识库的物品调用 AI 按国标末级分类判定。"""
    scmap, ncmap, overrides, gb, ai_map = _classification_state(class_overrides)
    if auto_classify and llm.model_ready():
        unresolved = {}
        for r in parsed.get("rows", []):
            if _classify(r, overrides, scmap, ncmap, gb):
                continue
            if _possible_fee_row(r):
                continue
            name = r["name"]
            if name not in unresolved:
                unresolved[name] = {"name": name, "spec": r.get("spec") or "",
                                    "unit": r.get("unit") or "",
                                    "group": r.get("cls_group") or ""}
        if unresolved:
            groups = {it["group"] for it in unresolved.values() if it.get("group")}
            prefixes = sorted(groups) if groups and all(it.get("group") for it in unresolved.values()) else None
            try:
                classified = llm.classify_items(list(unresolved.values()), prefixes=prefixes)
            except Exception:
                classified = {}
            changed = False
            for name, code in classified.items():
                if name in unresolved and code in gb and gb[code][1] == "√":
                    ai_map[name] = code
                    ncmap[name] = code
                    changed = True
            if changed:
                _save_ai_class_map(ai_map)
    for r in parsed.get("rows", []):
        r["_cls_resolved"] = r.get("_cls_override") or _classify(r, overrides, scmap, ncmap, gb)
    return {"scmap": scmap, "ncmap": ncmap, "overrides": overrides, "gb": gb, "ai_map": ai_map}


def _generic_template_defaults(tid, cls):
    meta = template_registry.template_meta(tid)
    d = {
        "政府会计科目": meta.get("gov") or "固定资产",
        "采购组织形式": "部门集中采购",
        "取得方式": "新购",
        "配置批准单位": "本单位",
        "价值类型": "历史成本",
        "非财政拨款（元）": 0,
        "资产状态": "在用",
        "使用责任主体": "单位",
        "是否共享共用": "否",
    }
    if meta.get("depreciation"):
        d["折旧/摊销状态"] = meta["depreciation"]
    if tid == "long_invest":
        code = str(cls or "").split("-")[0]
        d["政府会计科目"] = "长期债券投资" if code == "A09000002" else "长期股权投资"
    if tid == "intangible":
        d["创作人"] = "无"
    return d


_SKIP_REQUIRED_MISSING = {
    "政府会计科目", "资产名称", "资产分类", "数量", "数量/面积", "数量/建筑面积",
    "项目代码", "数量计量单位", "资产原值（元）", "账面价值（元）", "资产状态",
    "使用责任主体", "价值类型", "折旧/摊销状态", "取得方式", "配置批准单位",
    "是否共享共用", "品牌", "规格型号", "取得日期", "投入使用日期", "管理部门",
    "管理人", "存放地点", "财政拨款（元）", "非财政拨款（元）",
}

_AI_FIELD_SKIP = _SKIP_REQUIRED_MISSING | {
    "坐落位置", "管护单位", "收储单位", "保养维护单位", "交付使用日期",
    "储备日期", "初始投资日期", "被投资单位（项目）名称", "账面价值（元）", "创作人",
}

_SERVICE_LINE_RE = re.compile(
    r"(?:安装调试|安装费|调试费|质保|保修|售后|运费|运输费|搬运费|培训费|服务费|"
    r"维护费|维修费|检测费|验收费|税费|税金|手续费|技术服务费)")


def _is_service_line(name):
    return bool(name and _SERVICE_LINE_RE.search(str(name)))


def _item_key(name, spec=None, unit=None):
    raw = f"{name or ''}\x1f{(spec or '').strip()}\x1f{(unit or '').strip()}"
    return hashlib.sha1(raw.encode("utf-8")).hexdigest()[:16]


def _row_item_key(r):
    return _item_key(r.get("name") or "", r.get("spec") or "", r.get("unit") or "")


_FEE_NOTE_RE = re.compile(r"(?:平摊|分摊|摊到)")


def _row_fee_hint(r):
    name = str(r.get("name") or "")
    note = str(r.get("note") or "")
    extras = " ".join(str(v) for v in (r.get("_extra") or {}).values())
    return name, note, extras


def _possible_fee_row(r):
    """可能是非资产费用行（名称像服务费，或备注/其他列写明平摊/分摊）。"""
    name, note, extras = _row_fee_hint(r)
    return bool(_is_service_line(name) or _FEE_NOTE_RE.search(note + " " + extras))


def _is_fee_row(r):
    """已确定为费用行：没有可用的资产分类，且名称/备注显示为费用/平摊。"""
    if r.get("_cls_resolved"):
        return False
    name, note, extras = _row_fee_hint(r)
    return bool(_is_service_line(name) or _FEE_NOTE_RE.search(note + " " + extras))


def _row_fee_amount(r):
    total = r.get("total")
    if isinstance(total, (int, float)):
        return float(total)
    price, qty = r.get("price"), r.get("qty")
    if isinstance(price, (int, float)) and isinstance(qty, (int, float)):
        return float(price) * float(qty)
    if isinstance(price, (int, float)):
        return float(price)
    return None


def _load_ai_field_cache():
    p = os.path.join(config.DATA_DIR, "ai_field_map.json")
    return load_json(p) if os.path.exists(p) else {}


def _save_ai_field_cache(cache):
    p = os.path.join(config.DATA_DIR, "ai_field_map.json")
    tmp = p + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(cache, f, ensure_ascii=False, indent=1)
    os.replace(tmp, p)


def _ai_extract_template_fields(tid, rows, parsed, params, tpl_info):
    """对非设备模板，从物品资料/源表其他列中让 AI 提取模板特有必填字段（人工复核标记）。"""
    skip = set(_AI_FIELD_SKIP)
    if tid == "device":
        skip.add("资产用途")     # 设备模板已有默认资产用途，不需要 AI 猜
    fields = [c for c in (tpl_info.get("required") or []) if c not in skip]
    if not fields or not rows or not llm.model_ready():
        return
    cache = _load_ai_field_cache()
    meta = template_registry.template_meta(tid)
    project_ctx = {
        "单位": params.get("unit_name") or params.get("unit_kw"),
        "项目代码": params.get("project_code"), "日期": params.get("date"),
        "部门": params.get("dept"), "使用部门": params.get("use_dept"),
        "管理人": params.get("manager"),
        "使用人": params.get("user"), "存放地点": params.get("location"),
    }
    project_ctx = {k: v for k, v in project_ctx.items() if v not in (None, "")}
    items_by_name = {}
    for r in rows:
        n = r.get("name") or ""
        if not n:
            continue
        it = items_by_name.setdefault(n, {
            "name": n, "spec": r.get("spec") or "", "brand": r.get("brand") or "",
            "unit": r.get("unit") or "", "qty": r.get("qty"), "note": r.get("note") or "",
            "extras": {}, "project": project_ctx,
        })
        for k, v in (r.get("_extra") or {}).items():
            if v not in (None, "") and k not in it["extras"]:
                it["extras"][k] = v
    if not items_by_name:
        return
    item_hash = {}
    uncached = []
    for n, it in items_by_name.items():
        sig = json.dumps({"tid": tid, "fields": fields, "name": n, "spec": it["spec"],
                          "brand": it["brand"], "unit": it["unit"], "qty": it["qty"],
                          "note": it["note"], "extras": it["extras"],
                          "project": project_ctx}, ensure_ascii=False, sort_keys=True)
        h = hashlib.sha1(sig.encode("utf-8")).hexdigest()
        item_hash[n] = h
        if h not in cache:
            uncached.append(it)
    if uncached:
        hint = ""
        files = parsed.get("files") or []
        if files:
            hint = str(files[0].get("name") or "")
        try:
            result = llm.extract_template_fields(uncached, meta["display"], fields, hint=hint)
        except Exception:
            result = {}
        changed = False
        for it in uncached:
            vals = result.get(it["name"]) or {}
            cleaned = {k: v for k, v in vals.items()
                       if k in fields and v not in (None, "", "null", "None")}
            cache[item_hash[it["name"]]] = cleaned
            changed = True
        if changed:
            _save_ai_field_cache(cache)
    from .parse_input import _to_date
    for r in rows:
        h = item_hash.get(r.get("name") or "")
        vals = cache.get(h) or {}
        for k, v in vals.items():
            if v in (None, ""):
                continue
            if k.endswith("日期") and not isinstance(v, (datetime.date, datetime.datetime)):
                d = _to_date(v)
                if not d:
                    continue
                v = d
            r.setdefault("_extra_fields", {})[k] = v
            if k not in r.setdefault("_ai_fields", []):
                r["_ai_fields"].append(k)


def prepare_card(parsed, *, project_code=None, date=None, dept=None, use_dept=None, manager=None,
                 user=None, location=None, price_note=True, class_overrides=None,
                 unit_name=None, template_id="device", auto_classify=True, book_name=None,
                 file_params=None):
    """把解析结果整理成信息卡行：相同物品（名称/规格/单位/单价一致）合并数量与原值，不强行拆成数量1；
    图书（A04）全部汇总为一行、数量与原值取总数量/总原值；并生成待补全清单。"""
    base_params = _base_param_values(
        parsed, project_code=project_code, date=date, dept=dept, use_dept=use_dept,
        manager=manager, user=user, location=location, unit_name=unit_name,
        book_name=book_name,
    )
    base_eff = _row_param_values(_effective_param_values(base_params))
    file_params_norm = normalize_file_params(parsed, file_params or {})
    project_missing = []

    st = ensure_classification(parsed, class_overrides, auto_classify=auto_classify)
    scmap, ncmap, overrides, gb = st["scmap"], st["ncmap"], st["overrides"], st["gb"]
    groups = {}

    # 不再强制拆成数量1：相同物品（名称/规格/单位/单价一致）合并数量与原值
    for idx, r in enumerate(parsed.get("rows", [])):
        name = r["name"]
        cls = r["_cls_resolved"] if "_cls_resolved" in r else _classify(r, overrides, scmap, ncmap, gb)
        spec = r.get("spec") or ""
        unit = r.get("unit") or ""
        brand = r.get("brand") or ""
        qty = r.get("qty")
        price = r.get("price")
        total = r.get("total")
        if total is None and isinstance(qty, (int, float)) and price is not None:
            total = price * qty
        valid_qty = isinstance(qty, (int, float)) and qty > 0
        eff = _row_param_values(_effective_param_values(
            base_params, file_params_norm.get(r.get("_source"))))
        key = (name, spec.strip(), unit.strip(),
               _round_value(price) if price is not None else None,
               None if valid_qty else ("__nomerge", idx),
               _param_sig(eff))
        g = groups.get(key)
        if g is None:
            g = {"name": name, "spec": spec, "unit": unit, "price": price,
                 "cls": cls, "brand": brand, "qty": qty if valid_qty else None,
                 "total": 0.0, "has_value": False, "value_missing": False,
                 "qty_missing": not valid_qty, "notes": [], "sources": [],
                 "extras": {}, "source_extras": {}, "ai_fields": set(),
                 "params": eff}
            groups[key] = g
        else:
            if valid_qty and isinstance(g.get("qty"), (int, float)):
                g["qty"] += qty
            if cls and not g.get("cls"):
                g["cls"] = cls
            if brand and not g.get("brand"):
                g["brand"] = brand
        if total is None:
            g["value_missing"] = True
        else:
            g["total"] += total
            g["has_value"] = True
        if r.get("note"):
            g["notes"].append(str(r["note"]).strip())
        src = r.get("_source")
        if src and src not in g["sources"]:
            g["sources"].append(src)
        for k, v in (r.get("_extra_fields") or {}).items():
            if v not in (None, "") and k not in g["extras"]:
                g["extras"][k] = v
        for k, v in (r.get("_extra") or {}).items():
            if v not in (None, "") and k not in g["source_extras"]:
                g["source_extras"][k] = v
        for k in (r.get("_ai_fields") or []):
            g["ai_fields"].add(k)

    groups = _merge_book_groups(groups, book_name=book_name)

    rows_out = []
    unclassified, missing_qty, missing_unit, missing_value = [], [], [], []
    tpl_info = None
    if template_id:
        try:
            tpl_info = template_registry.template_info(template_id)
        except Exception:
            tpl_info = None
    template_extra_missing = {}
    for g in groups.values():
        name, cls, unit = g["name"], g["cls"], g["unit"]
        p = g.get("params") or base_eff
        date_v = p.get("date")
        dept_v = p.get("dept")
        manager_v = p.get("manager")
        user_v = p.get("user")
        location_v = p.get("location")
        use_dept_v = p.get("use_dept") or dept_v
        project_code_v = p.get("project_code")
        for _key, _label in PROJECT_FIELD_LABELS:
            if p.get(_key) in (None, "") and _label not in project_missing:
                project_missing.append(_label)
        qty = g["qty"] if isinstance(g.get("qty"), (int, float)) else None
        value = _round_value(g["total"]) if g["has_value"] else None
        if not cls:
            unclassified.append(name)
        if g["qty_missing"] or qty in (None, "") or (isinstance(qty, (int, float)) and qty <= 0):
            missing_qty.append(name)
        if not unit:
            missing_unit.append(name)
        if g["value_missing"] or not g["has_value"]:
            missing_value.append(name)

        notes = _join_names(g["notes"])
        note_auto = None
        if price_note and qty is not None and qty > 1 and not g.get("_book_summary"):
            unit_price = g["price"]
            if unit_price is None and value is not None and qty:
                unit_price = _round_value(value / qty)
            if unit_price is not None:
                note_auto = f"单价{unit_price:g}元"
        note_value = "；".join(notes) if notes else note_auto

        if template_id == "device":
            row = dict(DEVICE_DEFAULTS)
            row.update({
                "资产分类": cls,
                "资产名称": name,
                "数量": qty if qty is not None else None,
                "项目代码": project_code_v,
                "数量计量单位": unit or None,
                "取得日期": date_v,
                "投入使用日期": date_v,
                "资产原值（元）": value,
                "财政拨款（元）": value,
                "使用部门": use_dept_v,
                "管理部门": dept_v,
                "使用人": user_v,
                "管理人": manager_v,
                "存放地点": location_v,
                "品牌": g["brand"] or DEVICE_DEFAULTS["品牌"],
                "规格型号": g["spec"] or "常规",
                "备注": note_value,
            })
        else:
            row = _generic_template_defaults(template_id, cls)
            row.update({
                "资产分类": cls,
                "资产名称": name,
                "被投资单位（项目）名称": name,
                "数量": qty if qty is not None else None,
                "数量/面积": qty if qty is not None else None,
                "数量/建筑面积": qty if qty is not None else None,
                "项目代码": project_code_v,
                "数量计量单位": unit or None,
                "取得日期": date_v,
                "投入使用日期": date_v,
                "交付使用日期": date_v,
                "储备日期": date_v,
                "初始投资日期": date_v,
                "资产原值（元）": value,
                "财政拨款（元）": value,
                "账面价值（元）": value,
                "使用部门": use_dept_v,
                "管理部门": dept_v,
                "使用人": user_v,
                "管理人": manager_v,
                "存放地点": location_v,
                "坐落位置": location_v,
                "管护单位": dept_v,
                "收储单位": dept_v,
                "保养维护单位": dept_v,
                "品牌": g["brand"] or "无",
                "规格型号": g["spec"] or "常规",
                "备注": note_value,
            })
        if tpl_info:
            col_by_norm = {re.sub(r"\s+", "", str(c)): c for c in (tpl_info.get("columns") or [])}
            for k, v in g["source_extras"].items():
                target = col_by_norm.get(re.sub(r"\s+", "", str(k)))
                if target and v not in (None, "") and (target not in row or row.get(target) in (None, "")):
                    row[target] = v
        for k, v in g["extras"].items():
            if v not in (None, ""):
                row[k] = v
        row["_ai_fields"] = sorted(g["ai_fields"])
        row["_item_key"] = _item_key(name, g.get("spec") or "", g.get("unit") or "")
        if cls:
            life = config.LIFE_BY_CLASS_CODE.get(str(cls).split("-")[0])
            if life:
                row["折旧/摊销年限（月）"] = life
        row_missing = []
        if g["qty_missing"] or not isinstance(qty, (int, float)) or qty <= 0:
            row_missing.append("数量")
        if not unit:
            row_missing.append("数量计量单位")
        if not cls:
            row_missing.append("资产分类")
        if g["value_missing"] or not g["has_value"]:
            row_missing.append("原值")
        if tpl_info is not None:
            for col in tpl_info.get("required", []):
                if col in _SKIP_REQUIRED_MISSING:
                    continue
                if row.get(col) in (None, ""):
                    label = f"{col}缺失"
                    template_extra_missing.setdefault(label, []).append(
                        row.get("资产名称") or row.get("被投资单位（项目）名称") or name)
                    if label not in row_missing:
                        row_missing.append(label)
        row["_row_missing"] = row_missing
        row["_source"] = "、".join(g["sources"]) if g["sources"] else None
        if g.get("_book_summary"):
            row["_book_summary"] = True
        rows_out.append(row)

    project_missing = [label for _key, label in PROJECT_FIELD_LABELS
                       if label in set(project_missing)]
    # 待补全清单（展示用可截断，复制用完整）
    display, full, entries = [], [], []

    def add(label, names=None, note=None):
        if names is None:
            display.append(label)
            full.append(label)
            entries.append({"label": label, "names": []})
            return
        names = _join_names(names)
        if not names:
            return
        shown = "、".join(names[:6]) + ("…" if len(names) > 6 else "")
        display.append(f"{label}（{len(names)} 项：{shown}）")
        full.append(f"{label}（{len(names)} 项）：{'、'.join(names)}")
        entries.append({"label": label, "names": names})

    for label in project_missing:
        add(label)
    add("资产分类待判定", unclassified)
    add("数量缺失", missing_qty)
    add("数量计量单位缺失", missing_unit)
    add("原值缺失", missing_value)
    for label, names in template_extra_missing.items():
        add(label, names)

    lines = ["【入库信息卡资料补充】"]
    if unit_name:
        lines.append(f"单位：{unit_name}")
    if full:
        lines.append("请补充以下信息：")
        for i, m in enumerate(full, 1):
            lines.append(f"{i}. {m}")
        lines.append("补充后请回复，谢谢！")
    else:
        lines.append("信息完整，无需补充。")
    missing_text = "\n".join(lines)

    values = {"date": base_eff.get("date"), "dept": base_eff.get("dept"),
              "manager": base_eff.get("manager"), "user": base_eff.get("user"),
              "location": base_eff.get("location"),
              "project_code": base_eff.get("project_code"),
              "use_dept": base_eff.get("use_dept")}
    ai_fields = {}
    for row in rows_out:
        nm = row.get("资产名称") or row.get("被投资单位（项目）名称") or ""
        for col in (row.get("_ai_fields") or []):
            ai_fields.setdefault(col, []).append(nm)

    preview = []
    for row in rows_out:
        preview.append({
            "source": row.get("_source"),
            "name": row.get("资产名称"),
            "spec": row.get("规格型号"),
            "brand": row.get("品牌"),
            "unit": row.get("数量计量单位"),
            "qty": row.get("数量"),
            "value": row.get("资产原值（元）"),
            "cls": row.get("资产分类"),
            "missing": row.get("_row_missing") or [],
            "ai_fields": row.get("_ai_fields") or [],
            "key": row.get("_item_key") or "",
        })
    return {"rows": rows_out, "missing": display, "missing_full": full, "missing_entries": entries,
            "missing_text": missing_text, "unclassified": unclassified,
            "values": values, "preview": preview,
            "project_missing": project_missing, "ai_fields": ai_fields}


def _format_missing(entries, unit_name=None):
    agg, order = {}, []
    for e in entries:
        label = e.get("label") or ""
        if not label:
            continue
        if label not in agg:
            agg[label] = []
            order.append(label)
        for n in e.get("names") or []:
            if n not in agg[label]:
                agg[label].append(n)
    display, full = [], []
    for label in order:
        names = agg[label]
        if not names:
            display.append(label)
            full.append(label)
        else:
            shown = "、".join(names[:6]) + ("…" if len(names) > 6 else "")
            display.append(f"{label}（{len(names)} 项：{shown}）")
            full.append(f"{label}（{len(names)} 项）：{'、'.join(names)}")
    lines = ["【入库信息卡资料补充】"]
    if unit_name:
        lines.append(f"单位：{unit_name}")
    if full:
        lines.append("请补充以下信息：")
        lines.extend(f"{i}. {m}" for i, m in enumerate(full, 1))
        lines.append("补充后请回复，谢谢！")
    else:
        lines.append("信息完整，无需补充。")
    return display, full, "\n".join(lines)


def _apply_fee_allocation(groups, fee_entries):
    """把非资产费用行（如安装调试、两年质保）的金额平摊到清单内资产原值，并写入备注。"""
    if not fee_entries:
        return
    from decimal import Decimal, ROUND_HALF_UP
    total_fee = sum(float(e["amount"]) for e in fee_entries if e.get("amount") is not None)
    recipients = []
    for g in groups:
        if not g.get("template_id"):
            continue
        for idx, row in enumerate(g.get("rows") or []):
            field = None
            if isinstance(row.get("资产原值（元）"), (int, float)) and row.get("资产原值（元）") > 0:
                field = "资产原值（元）"
            elif isinstance(row.get("账面价值（元）"), (int, float)) and row.get("账面价值（元）") > 0:
                field = "账面价值（元）"
            if field:
                recipients.append((g, idx, row, field, float(row[field])))
    base = sum(x[4] for x in recipients)
    for e in fee_entries:
        e.setdefault("allocated", False)
        if e.get("amount") is None:
            e["reason"] = "金额缺失，无法平摊"
    if not recipients or base <= 0 or total_fee <= 0:
        for e in fee_entries:
            if not e.get("reason"):
                e["reason"] = "清单内没有可平摊的资产原值"
        return
    ratio = Decimal(str(total_fee)) / Decimal(str(base))
    allocs = []
    for _, _, row, field, val in recipients:
        a = (Decimal(str(val)) * ratio).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
        allocs.append(a)
    diff = Decimal(str(total_fee)) - sum(allocs)
    if allocs and diff != 0:
        j = max(range(len(allocs)), key=lambda i: recipients[i][4])
        allocs[j] += diff
    for (g, idx, row, field, val), a in zip(recipients, allocs):
        alloc = float(a)
        if alloc <= 0:
            continue
        new_val = round(val + alloc, 2)
        row[field] = new_val
        if field == "资产原值（元）":
            old_f = row.get("财政拨款（元）")
            row["财政拨款（元）"] = round(float(old_f) + alloc, 2) if isinstance(old_f, (int, float)) else new_val
        cur_note = str(row.get("备注") or "").strip()
        fee_note = f"平摊其他费用{alloc:g}元"
        row["备注"] = f"{cur_note}；{fee_note}" if cur_note else fee_note
        pv = g.get("preview") or []
        if idx < len(pv):
            pv[idx]["value"] = new_val
            pv[idx]["fee_alloc"] = alloc
        g.setdefault("fee_allocations", []).append({
            "name": row.get("资产名称") or row.get("被投资单位（项目）名称") or "",
            "amount": alloc,
        })
    for e in fee_entries:
        e["allocated"] = True
        e["recipient_count"] = len(recipients)


def _apply_field_overrides(rows, field_overrides):
    """人工复核/修改 AI 提取字段：写入字段值并从 AI 待复核标记中移除。"""
    if not field_overrides:
        return
    from .parse_input import _to_date
    for r in rows:
        key = r.get("_item_key") or _row_item_key(r)
        r["_item_key"] = key
        vals = field_overrides.get(key) or {}
        if not vals:
            continue
        for k, v in vals.items():
            if v not in (None, ""):
                if k.endswith("日期") and not isinstance(v, (datetime.date, datetime.datetime)):
                    d = _to_date(v)
                    if not d:
                        continue
                    v = d
                r.setdefault("_extra_fields", {})[k] = v
            else:
                (r.get("_extra_fields") or {}).pop(k, None)
            ai = r.get("_ai_fields") or []
            if k in ai:
                ai.remove(k)


_BUNDLE_SOFT_WORDS = ("系统", "软件", "平台", "客户端", "APP", "app", "小程序")


def _lcs_text(a, b):
    """最长公共子串（去空白后比较）。"""
    a = re.sub(r"\s+", "", str(a or ""))
    b = re.sub(r"\s+", "", str(b or ""))
    best = ""
    for i in range(len(a)):
        for j in range(i + len(best) + 1, len(a) + 1):
            if a[i:j] in b:
                best = a[i:j]
            else:
                break
    return best


def _is_software_row(r):
    if _is_fee_row(r) or not r.get("_cls_resolved"):
        return False
    name = str(r.get("name") or "")
    if not any(w in name for w in _BUNDLE_SOFT_WORDS) and not re.search(r"v\d", name, re.I):
        return False
    return template_registry.route_by_class(r.get("_cls_resolved")) not in (None, "device")


def _bundle_device_software(rows):
    """把与设备配套的“系统/软件”条目并入对应设备，费用/原值合计，数量保留设备数量。"""
    rows = list(rows)
    soft_indices = {i for i, r in enumerate(rows) if _is_software_row(r)}
    used_hw = set()
    consumed = set()
    bundles = []
    for i in sorted(soft_indices):
        sw = rows[i]
        best_j, best_common = None, ""
        for j, hw in enumerate(rows):
            if j == i or j in consumed or j in used_hw:
                continue
            if template_registry.route_by_class(hw.get("_cls_resolved")) != "device":
                continue
            hname = str(hw.get("name") or "")
            if "（含" in hname:
                continue
            common = _lcs_text(hname, sw.get("name") or "")
            if len(common) >= 4 and len(common) > len(best_common):
                best_j, best_common = j, common
        if best_j is None:
            continue
        hw = rows[best_j]
        sw_name = str(sw.get("name") or "")
        keyword = next((w for w in _BUNDLE_SOFT_WORDS if w in sw_name), "")
        short = best_common + (keyword if keyword and not best_common.endswith(keyword) else "")
        if not short:
            short = sw_name
        merged = dict(hw)
        merged["name"] = f"{hw.get('name') or ''}（含{short}）"
        hq, sq = hw.get("qty"), sw.get("qty")
        hv, sv = hw.get("total"), sw.get("total")
        if hv is None and hw.get("price") is not None and isinstance(hq, (int, float)):
            hv = hw["price"] * hq
        if sv is None and sw.get("price") is not None and isinstance(sq, (int, float)):
            sv = sw["price"] * sq
        if isinstance(hv, (int, float)) and isinstance(sv, (int, float)):
            merged["total"] = hv + sv
            if isinstance(hq, (int, float)) and hq:
                merged["price"] = merged["total"] / hq
        merged["qty"] = hq
        merged["unit"] = hw.get("unit") or sw.get("unit") or ""
        merged["spec"] = hw.get("spec") or sw.get("spec") or ""
        merged["brand"] = hw.get("brand") or sw.get("brand") or ""
        notes = []
        for n in (hw.get("note"), sw.get("note")):
            if n and str(n).strip() not in notes:
                notes.append(str(n).strip())
        if notes:
            merged["note"] = "；".join(notes)
        merged["_cls_resolved"] = hw.get("_cls_resolved")
        # prepare_card 会再次执行分类，合并后的行必须携带已判定的完整分类；
        # 原 cls 在 AI 分类场景下通常为空，仅复制它会丢失分类并变成“待判定”。
        merged["cls"] = hw.get("_cls_resolved") or hw.get("cls")
        merged["_template_override"] = hw.get("_template_override")
        merged["_source"] = hw.get("_source") or sw.get("_source")
        merged["_bundle_from"] = [hw.get("name") or "", sw_name]
        rows[best_j] = merged
        used_hw.add(best_j)
        consumed.add(i)
        bundles.append({"hardware": hw.get("name") or "", "software": sw_name,
                        "merged_name": merged["name"]})
    return [r for i, r in enumerate(rows) if i not in consumed], bundles


def _apply_item_override(r, overrides_map):
    key = _row_item_key(r)
    r["_item_key"] = key
    ov = overrides_map.get(key) or {}
    if ov.get("cls"):
        r["_cls_resolved"] = ov["cls"]
        r["_cls_override"] = ov["cls"]
    forced = ov.get("template_id") or None
    if forced not in template_registry.TEMPLATES:
        forced = None
    if forced:
        r["_template_override"] = forced


def prepare_groups(parsed, *, project_code=None, date=None, dept=None, use_dept=None, manager=None,
                   user=None, location=None, price_note=True, class_overrides=None,
                   unit_name=None, item_overrides=None, field_overrides=None, book_name=None,
                   file_params=None):
    """按资产分类判定模板 → 拆分物品 → 每个模板生成一组信息卡行和缺项。"""
    ensure_classification(parsed, class_overrides, auto_classify=True)
    file_params_norm = normalize_file_params(parsed, file_params or {})
    overrides_map = item_overrides or {}
    field_overrides = field_overrides or {}
    rows0 = copy.deepcopy(parsed.get("rows", []))
    for r in rows0:
        _apply_item_override(r, overrides_map)
    rows_bundled, bundles = _bundle_device_software(rows0)
    eligible_rows, excluded = [], []
    for r in rows_bundled:
        _apply_item_override(r, overrides_map)
        reason = _non_asset_reason(r)
        if reason:
            price, total = _unit_price_and_total(r)
            excluded.append({
                "name": r.get("name") or "",
                "reason": reason,
                "unit_price": price,
                "amount": total,
                "cls": r.get("_cls_resolved") or r.get("cls") or "",
                "source": r.get("_source") or "",
            })
        else:
            eligible_rows.append(r)
    buckets, unassigned, fee_raw = {}, [], []
    for r in eligible_rows:
        forced = r.get("_template_override") or None
        if forced not in template_registry.TEMPLATES:
            forced = None
        if not forced and _is_fee_row(r):
            fee_raw.append(r)
            continue
        tid = forced or template_registry.route_by_class(r.get("_cls_resolved") or r.get("cls"))
        r["_template_id"] = tid
        if tid:
            buckets.setdefault(tid, []).append(r)
        else:
            unassigned.append(r)
    tids = [tid for tid in template_registry.ordered_ids() if tid in buckets]
    tids += [tid for tid in buckets if tid not in tids]
    groups, all_items, all_entries = [], [], []
    params_ctx = {"project_code": project_code, "date": date, "dept": dept, "use_dept": use_dept,
                  "manager": manager, "user": user, "location": location,
                  "unit_name": unit_name}
    for tid in tids:
        subset = dict(parsed)
        subset["rows"] = buckets[tid]
        meta = template_registry.template_meta(tid)
        tinfo, terr = None, None
        try:
            tinfo = template_registry.template_info(tid)
        except Exception as e:
            terr = f"{type(e).__name__}: {e}"
        if tinfo:
            _ai_extract_template_fields(tid, buckets[tid], parsed, params_ctx, tinfo)
        _apply_field_overrides(buckets[tid], field_overrides)
        prep = prepare_card(subset, project_code=project_code, date=date, dept=dept, use_dept=use_dept,
                            manager=manager, user=user, location=location,
                            price_note=price_note, class_overrides=class_overrides,
                            unit_name=unit_name, template_id=tid, auto_classify=False,
                            book_name=book_name, file_params=file_params_norm)
        # 图书汇总行使用新的 _item_key；人工在预览里对它修正分类时，按汇总行的 key 回写。
        for i, row in enumerate(prep["rows"]):
            if not row.get("_book_summary"):
                continue
            ov = overrides_map.get(row.get("_item_key") or "") or {}
            if ov.get("cls"):
                row["资产分类"] = ov["cls"]
                if i < len(prep["preview"]):
                    prep["preview"][i]["cls"] = ov["cls"]
        for p in prep["preview"]:
            p["template_id"] = tid
            p["template_name"] = meta["display"]
        group = {
            "template_id": tid, "template_name": meta["display"],
            "template_path": meta["path"], "template_sheet": meta["sheet"],
            "order": meta["order"], "rows": prep["rows"], "preview": prep["preview"],
            "columns": tinfo["columns"] if tinfo else [],
            "required": tinfo["required"] if tinfo else [],
            "row_count": len(prep["rows"]), "item_count": len(prep["preview"]),
            "missing": prep["missing"], "missing_full": prep["missing_full"],
            "missing_text": prep["missing_text"], "missing_entries": prep["missing_entries"],
            "ai_fields": prep.get("ai_fields") or {},
            "available": bool(tinfo) and not terr, "error": terr,
            "sources": sorted({r.get("_source") for r in buckets[tid] if r.get("_source")}),
        }
        groups.append(group)
        all_items.extend(prep["preview"])
        all_entries.extend(prep["missing_entries"])
    if unassigned:
        subset = dict(parsed)
        subset["rows"] = unassigned
        prep = prepare_card(subset, project_code=project_code, date=date, dept=dept, use_dept=use_dept,
                            manager=manager, user=user, location=location,
                            price_note=price_note, class_overrides=class_overrides,
                            unit_name=unit_name, template_id="device", auto_classify=False,
                            book_name=book_name, file_params=file_params_norm)
        for p in prep["preview"]:
            p["template_id"] = None
            p["template_name"] = "模板未判定"
        group = {
            "template_id": None, "template_name": "模板未判定",
            "template_path": None, "template_sheet": None, "order": 999,
            "rows": [], "preview": prep["preview"], "columns": [], "required": [],
            "row_count": 0, "item_count": len(prep["preview"]),
            "missing": prep["missing"], "missing_full": prep["missing_full"],
            "missing_text": prep["missing_text"], "missing_entries": prep["missing_entries"],
            "ai_fields": {},
            "available": False, "error": "无法判定物品应套用的模板，请先补充/修正资产分类",
            "sources": sorted({r.get("_source") for r in unassigned if r.get("_source")}),
        }
        groups.append(group)
        all_items.extend(prep["preview"])
        all_entries.extend(prep["missing_entries"])
    fee_entries = [{
        "name": r.get("name") or "", "amount": _row_fee_amount(r),
        "note": r.get("note") or "", "source": r.get("_source") or "",
        "allocated": False,
    } for r in fee_raw]
    _apply_fee_allocation(groups, fee_entries)
    # 预览保留折叠行（数量 6）；真正生成信息卡时使用 write_rows：
    # 非图书按数量拆成 N 行、每行数量 1。
    for group in groups:
        group["write_rows"] = _expand_rows_for_write(
            group.get("rows") or [], group.get("columns") or [])
    display, full, text = _format_missing(all_entries, unit_name)
    values = {"date": date, "dept": dept, "manager": manager, "user": user,
              "location": location, "project_code": project_code}
    warnings = [f"{item['name']}：{item['reason']}，未生成信息卡" for item in excluded]
    base_raw = _base_param_values(
        parsed, project_code=project_code, date=date, dept=dept, use_dept=use_dept,
        manager=manager, user=user, location=location, unit_name=unit_name,
        book_name=book_name,
    )
    file_entries, file_missing, file_values = [], [], {}
    for entry in _file_entries(parsed):
        eff = _effective_param_values(base_raw, file_params_norm.get(entry["name"]))
        missing = _missing_project_fields(eff)
        item = dict(entry)
        item["missing"] = missing
        item["effective_params"] = _serialize_param_values(eff)
        file_entries.append(item)
        file_missing.append({
            "index": item["index"], "label": item["label"], "name": item["name"],
            "display_name": item["display_name"], "missing": missing,
        })
        file_values[item["name"]] = _serialize_param_values(eff)
    source_to_label = {item["name"]: item["label"] for item in file_entries}
    for group in groups:
        group["file_labels"] = [source_to_label[s] for s in (group.get("sources") or [])
                                if s in source_to_label]
    global_params = {"project_code": project_code, "date": date, "dept": dept,
                     "use_dept": use_dept, "manager": manager, "user": user,
                     "location": location, "unit_kw": unit_name, "book_name": book_name}
    return {"groups": groups, "items": all_items, "all_items": all_items,
            "missing": display, "missing_full": full, "missing_text": text,
            "total_items": len(all_items), "values": values,
            "fee_rows": fee_entries, "bundles": bundles,
            "excluded": excluded, "warnings": warnings,
            "files": file_entries, "file_params": file_params_norm,
            "file_values": file_values, "file_missing": file_missing,
            "param_issues": validate_project_params(parsed, global_params, file_params_norm),
            "param_candidates": param_candidates(parsed, global_params, file_params_norm)}


def build_card(input_path, out_name, *, project_code=None, date=None, dept=None, use_dept=None, manager=None,
               user=None, location=None, price_note=True, sheet=None, template_path=None,
               sheet_name=None, class_overrides=None, unit_name=None, book_name=None):
    """生成设备及家具信息卡。返回 {out_path, rows, missing, warnings, validation, parse}。"""
    parsed = parse_any(input_path, sheet=sheet)
    prepared = prepare_card(parsed, project_code=project_code, date=date, dept=dept, use_dept=use_dept,
                            manager=manager, user=user, location=location,
                            price_note=price_note, class_overrides=class_overrides,
                            unit_name=unit_name, book_name=book_name)
    from .templates import card_template
    info = card_template(template_path or config.DEVICE_CARD_TEMPLATE,
                         sheet_name or config.DEVICE_CARD_SHEET)
    rows_out = _expand_rows_for_write(prepared["rows"], info.get("columns") or [])
    out_path = os.path.join(config.OUT_DIR, out_name)
    n = fill_card(out_path, rows_out, template_path=template_path, sheet_name=sheet_name)
    val = validate_card(out_path, sheet_name)
    val_summary = {}
    for _, kind, msg in val["issues"]:
        val_summary.setdefault(kind, []).append(msg)
    val_summary.pop("必填为空", None)  # 已在 missing 中体现
    return {"out_path": out_path, "rows": n, "missing": prepared["missing"],
            "missing_text": prepared["missing_text"], "warnings": parsed["warnings"],
            "validation": val_summary,
            "parse": {"mapping": parsed["mapping"], "header_row": parsed["header_row"],
                      "sections": parsed["sections"]}}
