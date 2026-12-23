# -*- coding: utf-8 -*-
"""接口冒烟测试：上传 → 解析 → 预览 → 生成 → 下载 → 任务恢复。

前置：后端已启动（默认 http://127.0.0.1:8000），并已运行 tests/make_sample.py。
用法：
    python tests/smoke_test.py
    set SMOKE_BASE=http://127.0.0.1:8000
"""
import json
import os
import sys
import urllib.parse
import urllib.request
import uuid

BASE = os.environ.get("SMOKE_BASE", "http://127.0.0.1:8000").rstrip("/")
HERE = os.path.dirname(os.path.abspath(__file__))
SAMPLE = os.environ.get("SMOKE_FILE", os.path.join(HERE, "fixtures", "厨房设备采购清单.xlsx"))


def multipart(fields, files):
    boundary = "----smoke" + uuid.uuid4().hex
    chunks = []
    for key, value in fields.items():
        chunks.append(f"--{boundary}\r\nContent-Disposition: form-data; name=\"{key}\"\r\n\r\n{value}\r\n".encode("utf-8"))
    for key, path in files.items():
        name = os.path.basename(path)
        with open(path, "rb") as f:
            data = f.read()
        chunks.append(
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"{key}\"; filename=\"{name}\"\r\n"
            "Content-Type: application/octet-stream\r\n\r\n".encode("utf-8") + data + b"\r\n")
    chunks.append(f"--{boundary}--\r\n".encode("utf-8"))
    return b"".join(chunks), f"multipart/form-data; boundary={boundary}"


def post(path, fields=None, files=None, payload=None):
    url = BASE + path
    if payload is not None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(url, data=body, headers={"Content-Type": "application/json"})
    elif files:
        body, ctype = multipart(fields or {}, files)
        req = urllib.request.Request(url, data=body, headers={"Content-Type": ctype})
    else:
        body = urllib.parse.urlencode(fields or {}).encode("utf-8")
        req = urllib.request.Request(url, data=body,
                                     headers={"Content-Type": "application/x-www-form-urlencoded"})
    with urllib.request.urlopen(req, timeout=180) as resp:
        return resp.status, resp.read()


def get(path):
    with urllib.request.urlopen(BASE + path, timeout=60) as resp:
        return resp.status, resp.read(), dict(resp.headers)


def main():
    if not os.path.exists(SAMPLE):
        raise SystemExit(f"缺少测试样本：{SAMPLE}，请先运行 python tests/make_sample.py")

    health = json.loads(get("/api/health")[1])
    print("health:", health.get("service"), health.get("templates_available"), "/", health.get("templates_total"))
    assert health.get("ok") is True

    status, raw = post("/api/upload", files={"file": SAMPLE})
    uploaded = json.loads(raw)
    print("upload:", status, uploaded["name"], uploaded["size"])
    assert uploaded.get("path")

    fields = {
        "path": uploaded["path"], "unit_kw": "示例小学",
        "project_code": "4403080012026001", "date": "2026-01-09",
        "dept": "后勤部", "use_dept": "厨房", "manager": "李老师",
        "user": "公用", "location": "食堂",
    }
    status, raw = post("/api/parse", fields=fields)
    parsed = json.loads(raw)
    print("parse:", status, "task", parsed.get("task_id"), "raw", parsed.get("raw_count"),
          "items", parsed.get("total_items"), "groups", len(parsed.get("groups") or []),
          "missing", parsed.get("missing"))
    assert status == 200 and parsed.get("task_id") and parsed.get("total_items")

    fields["task_id"] = parsed["task_id"]
    status, raw = post("/api/preview", fields=fields)
    preview = json.loads(raw)
    usable = [g for g in preview.get("groups") or [] if g.get("available") and g.get("rows")]
    print("preview:", status, "groups", len(preview.get("groups") or []),
          "usable", len(usable), "missing", preview.get("missing"))
    assert status == 200 and usable
    assert usable[0]["columns"] and usable[0]["rows"]

    # 人工修正：改物品分类/模板 + 复核 AI 字段，再预览应能看到修正值
    row_key = usable[0]["row_keys"][0]
    brand_index = usable[0]["columns"].index("品牌")
    status, raw = post("/api/tasks/item_override",
                       payload={"task_id": parsed["task_id"], "key": row_key,
                                "cls": "A05020199-其他厨卫用具", "template_id": ""})
    print("item_override:", status, json.loads(raw).get("ok"))
    assert status == 200
    status, raw = post("/api/tasks/field_override",
                       payload={"task_id": parsed["task_id"],
                                "overrides": {row_key: {"品牌": "冒烟测试品牌"}}})
    print("field_override:", status, json.loads(raw).get("ok"))
    assert status == 200
    status, raw = post("/api/preview", fields=fields)
    repreview = json.loads(raw)
    first = [g for g in repreview.get("groups") or [] if g.get("available") and g.get("rows")][0]
    print("preview-after-override:", status, "品牌 =", first["rows"][0][brand_index])
    assert first["rows"][0][brand_index] == "冒烟测试品牌"

    status, raw = post("/api/generate", fields=fields)
    generated = json.loads(raw)
    print("generate:", status, [(g["name"], g["rows"]) for g in generated.get("generated") or []])
    assert status == 200 and generated.get("generated")

    job = generated["generated"][0]
    status, data, headers = get("/download/" + job["id"])
    print("download:", status, len(data), headers.get("content-disposition"))
    assert status == 200 and len(data) > 1000

    status, raw, _ = get("/api/tasks")
    tasks = json.loads(raw)["tasks"]
    print("tasks:", len(tasks), tasks[0]["id"], tasks[0]["status"], tasks[0].get("generated_count"))
    assert any(t["id"] == parsed["task_id"] for t in tasks)

    status, raw, _ = get("/api/tasks/" + parsed["task_id"])
    restored = json.loads(raw)
    print("restore:", status, "items", restored.get("total_items"),
          "last_jobs", len(restored.get("last_jobs") or []))
    assert restored.get("last_jobs")

    status, raw = post("/api/tasks/rename", payload={"task_id": parsed["task_id"], "name": "冒烟测试任务"})
    print("rename:", status, json.loads(raw).get("ok"))
    assert status == 200

    status, raw, _ = get("/api/templates")
    templates = json.loads(raw)["templates"]
    print("templates:", status, len(templates), "available",
          len([t for t in templates if t["available"]]))
    assert len(templates) == 17

    status, raw, _ = get("/api/units?kw=%E7%A4%BA%E4%BE%8B")
    units = json.loads(raw)
    print("units:", status, [u[0] for u in units.get("units") or []][:3])
    assert units.get("units")

    print("SMOKE OK")


if __name__ == "__main__":
    sys.exit(main())