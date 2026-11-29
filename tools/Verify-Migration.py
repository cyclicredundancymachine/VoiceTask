"""Independent host SQLite check; does not replace Android Room migration testing."""
from pathlib import Path
import json
import re
import sqlite3

root = Path(__file__).resolve().parents[1]
schemas = root / "app/schemas/com.petecodex.voicetask.outbox.Store"
old = json.loads((schemas / "1.json").read_text())["database"]
new = json.loads((schemas / "2.json").read_text())["database"]
source = (root / "app/src/main/java/com/petecodex/voicetask/outbox/Store.kt").read_text()
statements = re.findall(r'db\.execSQL\("([^"\n]+)"\)', source)
assert len(statements) == 3, "Review changed migration before updating this verification"

def create(schema):
    db = sqlite3.connect(":memory:")
    db.execute("PRAGMA foreign_keys=ON")
    for entity in schema["entities"]:
        placeholder = chr(36) + "{TABLE_NAME}"
        db.execute(entity["createSql"].replace(placeholder, entity["tableName"]))
        for index in entity.get("indices", []):
            db.execute(index["createSql"].replace(placeholder, entity["tableName"]))
    return db

with create(old) as migrated, create(new) as expected:
    migrated.execute("INSERT INTO outbox VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        ("fixture", "Retained uncertain", "2026-11-28T23:59", "Asia/Bangkok", "2026-11-28", 1,
         "inbox", "account", "UNCERTAIN", 2, 0, "Interrupted create", "", "", "", 0, 0, 0, 0))
    migrated.execute("INSERT INTO drafts VALUES (?,?)", ("draft", "Keep this draft"))
    for statement in statements:
        migrated.execute(statement)
    for entity in new["entities"]:
        table = entity["tableName"]
        for pragma in ("table_info", "foreign_key_list", "index_list"):
            actual = migrated.execute(f"PRAGMA {pragma}('{table}')").fetchall()
            wanted = expected.execute(f"PRAGMA {pragma}('{table}')").fetchall()
            assert actual == wanted, (table, pragma, actual, wanted)
    assert migrated.execute("SELECT state,due,verificationMisses FROM outbox").fetchone() == ("UNCERTAIN", "2026-11-28", 0)
    assert migrated.execute("SELECT text FROM drafts").fetchone() == ("Keep this draft",)
    migrated.execute("INSERT INTO recovery_events(taskId,at,action,detail) VALUES ('fixture',1,'USER_APPROVED_RESEND','Interrupted create')")
    migrated.execute("DELETE FROM outbox WHERE id='fixture'")
    assert migrated.execute("SELECT count(*) FROM recovery_events").fetchone() == (0,)
print("PASS: v1-to-v2 SQLite schema, task/draft preservation, defaults, indexes, foreign keys and audit deletion cascade")
