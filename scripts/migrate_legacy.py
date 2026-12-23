# -*- coding: utf-8 -*-
"""把 rag-kb 的 SQLite 历史数据（ticket / ask_log）导出成 MySQL SQL。

用法：
    python scripts/migrate_legacy.py <kb.sqlite> <out.sql>
然后用 mysql 客户端导入 rag_monitor 库。
"""

from __future__ import annotations

import sqlite3
import sys
from pathlib import Path


def q(value):
    if value is None:
        return "NULL"
    if isinstance(value, (int, float)):
        return str(value)
    return "'" + str(value).replace("'", "''") + "'"


def main() -> int:
    if len(sys.argv) != 3:
        print(__doc__)
        return 2
    source = Path(sys.argv[1])
    target = Path(sys.argv[2])
    conn = sqlite3.connect(str(source))
    conn.row_factory = sqlite3.Row
    lines: list[str] = [
        "SET NAMES utf8mb4;",
        "DELETE FROM ticket;",
        "DELETE FROM ask_log;",
    ]

    tickets = conn.execute("SELECT * FROM ticket ORDER BY id").fetchall()
    for row in tickets:
        lines.append(
            "INSERT INTO ticket"
            "(id,question,asker,conversation,channel,status,notify_state,hits,intent,subtype,notice,replied,created_at,resolved_answer,resolved_at,faq_id) VALUES("
            + ",".join(
                [
                    q(row["id"]),
                    q(row["question"]),
                    q(row["asker"]),
                    q(row["conversation"]),
                    q(row["channel"]),
                    q(row["status"]),
                    q(row["notify_state"]),
                    q(row["hits"] or "[]"),
                    q(row["intent"] or ""),
                    q(row["subtype"] or ""),
                    q(row["notice"] or ""),
                    q(row["replied"] or 0),
                    q(row["created_at"]),
                    q(row["resolved_answer"]),
                    q(row["resolved_at"]),
                    "NULL",
                ]
            )
            + ");"
        )

    logs = conn.execute("SELECT * FROM ask_log ORDER BY id").fetchall()
    for row in logs:
        lines.append(
            "INSERT INTO ask_log"
            "(id,question,answer,confidence,mode,top_faq_id,matched,ticket_id,client,created_at) VALUES("
            + ",".join(
                [
                    q(row["id"]),
                    q(row["question"]),
                    q(row["answer"]),
                    q(row["confidence"] or 0),
                    q(row["mode"] or ""),
                    "NULL" if row["top_faq_id"] is None else q(row["top_faq_id"]),
                    q(row["matched"] or 0),
                    "NULL" if row["ticket_id"] is None else q(row["ticket_id"]),
                    q(row["client"] or ""),
                    q(row["created_at"]),
                ]
            )
            + ");"
        )

    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"tickets={len(tickets)} ask_logs={len(logs)} -> {target}")
    conn.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())