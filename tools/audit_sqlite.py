#!/usr/bin/env python3
"""Auditoria real do SQLite: executa o SQL exato de LawDatabase.kt.

Cria o banco v3 em memória, carrega timeline.json + history.json + assets,
verifica FKs, índices, duplicatas, sequências e a migração v1 -> v3 sem DROP.
"""
import json
import re
import sqlite3
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))
import fetch_redacoes as fr  # noqa: E402

DB_SQL = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text()
statements = []
for block in re.findall(r'"""(.*?)"""', DB_SQL, re.S):
    sql = block.strip()
    if re.match(r"CREATE\s+(VIRTUAL\s+)?TABLE", sql, re.I) or sql.upper().startswith("CREATE INDEX"):
        statements.append(sql)
for line in DB_SQL.splitlines():
    match = re.match(r'\s*"(CREATE INDEX IF NOT EXISTS [^"]+)"', line)
    if match:
        statements.append(match.group(1))
# remove duplicatas exatas; para article_history prevalece a versão v3 (25 colunas)
statements = [
    sql for sql in dict.fromkeys(statements)
    if not (sql.lstrip().startswith("CREATE TABLE IF NOT EXISTS article_history(")
            and "effects_to" not in sql)
]

added_columns = re.search(
    r"ARTICLE_HISTORY_ADDED_COLUMNS: List<String> = listOf\((.*?)\)", DB_SQL, re.S
).group(1)
added_columns = re.findall(r'"([a-z_]+)"', added_columns)

timeline = json.loads((ROOT / "app/src/main/assets/senado/timeline.json").read_text())
history = json.loads((ROOT / "app/src/main/assets/lawversions/history.json").read_text())

db = sqlite3.connect(":memory:")
db.execute("PRAGMA foreign_keys=ON")
for sql in statements:
    db.execute(sql)

# ---------- carga ----------
meta_by_uid = {}
article_rows = []
for path in sorted((ROOT / "app/src/main/assets/laws").glob("*.md")):
    meta, articles = fr.parse_markdown(path)
    uid = meta.get("identifier")
    if not uid:
        continue
    meta_by_uid[uid] = meta
    db.execute(
        "INSERT OR REPLACE INTO norm(uid,title,short_name,type,date,status,ementa,source,citation,"
        "retrieved,file_name,article_count) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
        (uid, meta.get("title", ""), meta.get("title", "")[:12], meta.get("type", ""),
         meta.get("date", ""), meta.get("status", ""), meta.get("ementa", ""),
         meta.get("source", ""), "", meta.get("retrieved", ""), path.name, len(articles)),
    )
    for article in articles.values():
        article_rows.append((article["uid"], uid, article["label"], article["number"], 0,
                             article.get("divisionPath", ""), article["text"]))
db.executemany("INSERT OR REPLACE INTO article VALUES(?,?,?,?,?,?,?)", article_rows)

version_rows = []
validity_rows = []
verification_rows = []
for uid, entry in history["entries"].items():
    for version in entry["versions"]:
        verification = version.get("verification") or {}
        version_rows.append((
            uid, version["sequence"], version["kind"], version.get("text") or "",
            version.get("effectiveFrom"), version.get("effectiveTo"),
            version.get("normCausa"), version.get("note"), version.get("source"),
            version.get("confidence"), version.get("publishedAt"),
            version.get("eventId"), version.get("eventDate"), version.get("signedAt"),
            version.get("operation"), version.get("targetKey"), version.get("targetLabel"),
            version.get("recoveryStatus"), json.dumps(verification, ensure_ascii=False),
            version.get("evidenceUrl"), version.get("previousText"), version.get("nextText"),
            version.get("rationale"), version.get("effectsFrom"), version.get("effectsTo"),
        ))
        if version.get("effectiveFrom") or version.get("effectsFrom"):
            validity_rows.append((
                f"{uid}#{version['sequence']}", uid, version["sequence"],
                version.get("effectiveFrom"), version.get("effectiveTo"),
                version.get("effectsFrom"), version.get("effectsTo"),
                version.get("rationale"),
            ))
        verification_rows.append((
            f"{uid}#{version['sequence']}", uid, version.get("eventId"),
            "oficial" if version.get("confidence") == "oficial" else "nao-confirmada",
            version.get("recoveryStatus"), version.get("operation"), "confirmada",
            version.get("recoveryStatus"), version.get("note"),
        ))
db.executemany("INSERT INTO article_history VALUES(" + ",".join("?" * 25) + ")", version_rows)
db.executemany("INSERT INTO validity_period VALUES(" + ",".join("?" * 8) + ")", validity_rows)
events = []
targets = []
publications = []
sources = {}
for uid, norm in timeline["norms"].items():
    for key, group in norm.get("articles", {}).items():
        for event in group:
            source_id = fr.normas_urn(event.get("norm") or "") or "senado"
            sources[source_id] = event.get("norm") or ""
            events.append((
                event["id"], uid, event.get("targetKey"), event.get("targetLabel"),
                event.get("operation"), event.get("signedAt"), event.get("publishedAt"),
                None, event.get("url"), event.get("norm"), event.get("note"), source_id,
            ))
            targets.append((
                f"{event['id']}#{key}", event["id"], uid, None, key, event.get("targetLabel"),
            ))
            publications.append((
                f"pub-{event['id']}", event["id"], event.get("url"),
                event.get("publishedAt"), "DOU/Senado", None,
            ))
db.executemany("INSERT OR IGNORE INTO source_document(id,name,url,kind) VALUES(?,?,?,'ato')",
               [(key, name, "") for key, name in sources.items()])
db.executemany("INSERT OR REPLACE INTO legal_event VALUES(" + ",".join("?" * 12) + ")", events)
db.executemany("INSERT OR REPLACE INTO event_target VALUES(" + ",".join("?" * 6) + ")", targets)
db.executemany("INSERT OR REPLACE INTO publication VALUES(" + ",".join("?" * 6) + ")", publications)
db.executemany("INSERT INTO verification_log VALUES(" + ",".join("?" * 9) + ")", verification_rows)

db.commit()

# ---------- verificações ----------
checks = {}

def count(sql, *args):
    return db.execute(sql, args).fetchone()[0]

checks["foreign_key_check"] = db.execute("PRAGMA foreign_key_check").fetchall()
checks["integrity_check"] = db.execute("PRAGMA integrity_check").fetchone()[0]
checks["tabelas"] = [r[0] for r in db.execute(
    "SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")]
checks["indices"] = count("SELECT count(*) FROM sqlite_master WHERE type='index'")
checks["contagens"] = {
    "norm": count("SELECT count(*) FROM norm"),
    "article": count("SELECT count(*) FROM article"),
    "article_history": count("SELECT count(*) FROM article_history"),
    "legal_event": count("SELECT count(*) FROM legal_event"),
    "event_target": count("SELECT count(*) FROM event_target"),
    "publication": count("SELECT count(*) FROM publication"),
    "source_document": count("SELECT count(*) FROM source_document"),
    "validity_period": count("SELECT count(*) FROM validity_period"),
    "verification_log": count("SELECT count(*) FROM verification_log"),
}
checks["eventos_sem_publicacao"] = count(
    "SELECT count(*) FROM legal_event WHERE published_at IS NULL OR published_at=''")
checks["versoes_sem_texto"] = count(
    "SELECT count(*) FROM article_history WHERE text IS NULL OR text=''")
checks["versoes_com_vigencia_confirmada"] = count(
    "SELECT count(*) FROM article_history WHERE effective_from IS NOT NULL")
checks["event_target_orfaos"] = count(
    "SELECT count(*) FROM event_target e LEFT JOIN legal_event l ON e.event_id=l.event_id "
    "WHERE l.event_id IS NULL")
checks["historico_com_evento_inexistente"] = count(
    "SELECT count(*) FROM article_history h LEFT JOIN legal_event l ON h.event_id=l.event_id "
    "WHERE h.event_id IS NOT NULL AND l.event_id IS NULL")
checks["sequencias_descontiguas"] = count(
    "SELECT count(*) FROM (SELECT article_uid, group_concat(sequence) FROM article_history "
    "GROUP BY article_uid HAVING count(*) != max(sequence)+1)")
checks["versoes_duplicadas"] = count(
    "SELECT count(*) FROM (SELECT article_uid,sequence FROM article_history "
    "GROUP BY 1,2 HAVING count(*)>1)")
checks["eventos_duplicados"] = count(
    "SELECT count(*) FROM (SELECT event_id FROM legal_event GROUP BY 1 HAVING count(*)>1)")

# ---------- migração v1 -> v3 ----------
legacy = sqlite3.connect(":memory:")
legacy.execute("CREATE TABLE article_history(" +
               ",".join(f"{c} TEXT" for c in fr.__dict__.get("_BASE", [
                   "article_uid", "sequence", "kind", "text", "effective_from", "effective_to",
                   "norm_causa", "note", "source", "confidence", "published_at"])) + ")")
legacy.execute("INSERT INTO article_history VALUES(" + ",".join("?" * 11) + ")",
               ("urn:lex:teste#art-1", 0, "CURRENT", "texto antigo", None, None,
                None, "nota antiga", "origem antiga", "oficial", None))
legacy.execute("CREATE TABLE note(id TEXT PRIMARY KEY, text TEXT)")
legacy.execute("INSERT INTO note VALUES('n1','anotação preservada')")
legacy.commit()
for column in added_columns:
    legacy.execute(f"ALTER TABLE article_history ADD COLUMN {column} TEXT")
legacy.commit()
checks["migracao"] = {
    "colunas_v3_presentes": all(
        c in {r[1] for r in legacy.execute("PRAGMA table_info(article_history)")}
        for c in added_columns),
    "texto_preservado": legacy.execute(
        "SELECT text FROM article_history").fetchone()[0] == "texto antigo",
    "nota_preservada": legacy.execute("SELECT text FROM note WHERE id='n1'").fetchone()[0]
    == "anotação preservada",
    "drop_usado": "DROP " in DB_SQL.upper(),
}

print(json.dumps(checks, ensure_ascii=False, indent=2, default=str))
