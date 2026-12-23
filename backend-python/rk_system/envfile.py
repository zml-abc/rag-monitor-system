# -*- coding: utf-8 -*-
"""项目根目录 .env 的轻量读取与单值回写。

后端启动时把项目根目录的 .env 载入进程环境；已经存在的系统环境变量优先。
页面保存模型设置时，会通过 set_env_value 把 RK_MODEL_CONFIG_JSON 写回同一个
.env，避免再产生独立的 model_config.json。
"""
import os
import re
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parents[2]
ENV_FILE = ROOT_DIR / ".env"
_KEY = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")


def _parse_value(value):
    value = value.strip()
    if len(value) >= 2 and value[0] == value[-1] and value[0] in ("'", '"'):
        quote = value[0]
        value = value[1:-1]
        if quote == '"':
            value = (value.replace("\\n", "\n")
                     .replace("\\r", "\r")
                     .replace("\\t", "\t")
                     .replace('\\"', '"')
                     .replace("\\\\", "\\"))
    return value


def load_env_file(path=None):
    """Load KEY=VALUE lines into os.environ without overriding existing vars."""
    path = Path(path) if path else ENV_FILE
    try:
        text = path.read_text(encoding="utf-8-sig")
    except OSError:
        return
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[7:].lstrip()
        if "=" not in line:
            continue
        key, value = line.split("=", 1)
        key = key.strip()
        if not _KEY.match(key):
            continue
        os.environ.setdefault(key, _parse_value(value))


def set_env_value(key, value, path=None):
    """Replace one KEY=VALUE line in .env (append if missing), preserving other lines."""
    path = Path(path) if path else ENV_FILE
    try:
        lines = path.read_text(encoding="utf-8-sig").splitlines()
    except FileNotFoundError:
        lines = []
    value = str(value)
    if "\n" in value or "\r" in value:
        raise ValueError("环境变量值不能包含换行")
    out = []
    replaced = False
    prefix = key + "="
    for line in lines:
        stripped = line.strip()
        if stripped.startswith(prefix) or stripped.startswith(key + " ="):
            out.append(prefix + value)
            replaced = True
        else:
            out.append(line)
    if not replaced:
        out.append(prefix + value)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text("\n".join(out).rstrip("\n") + "\n", encoding="utf-8")
    os.replace(tmp, path)
