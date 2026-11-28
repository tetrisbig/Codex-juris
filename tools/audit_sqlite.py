#!/usr/bin/env python3
"""Auditoria real do SQLite: executa o SQL exato de LawDatabase.kt.

Cria o banco v4 em memória, carrega timeline.json + history.json + assets,
verifica FKs, índices, duplicatas, sequências e a migração v1 -> v4 sem DROP.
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
# remove duplicatas exatas; para article_history prevalece a versão v4 (26 colunas)
statements = [
    sql for sql in dict.fromkeys(statements)
    if not (sql.lstrip().startswith("CREATE TABLE IF NOT EXISTS article_history(")
            and "effective_basis" not in sql)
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
            version.get("effectiveBasis"),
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
db.executemany("INSERT INTO article_history VALUES(" + ",".join("?" * 26) + ")", version_rows)
db.executemany("INSERT INTO validity_period VALUES(" + ",".join("?" * 8) + ")", validity_rows)
events = []
targets = []
publications = []
sources = {}
for uid, norm in timeline["norms"].items():
    for key, group in norm.get("articles", {}).items():
        for event in group:
            source_id = fr.normas_urn(event.get("norm") or "") or "senado"
            # A URL do evento é a evidência documental; quando não há URL, o
            # rastro fica explicitamente vazio (não é inventado).
            sources[source_id] = (event.get("norm") or "", event.get("url") or "")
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
               [(key, name, url or "") for key, (name, url) in sources.items()])
db.executemany("INSERT OR REPLACE INTO legal_event VALUES(" + ",".join("?" * 12) + ")", events)
db.executemany("INSERT OR REPLACE INTO event_target VALUES(" + ",".join("?" * 6) + ")", targets)
db.executemany("INSERT OR REPLACE INTO publication VALUES(" + ",".join("?" * 6) + ")", publications)
db.executemany("INSERT INTO verification_log VALUES(" + ",".join("?" * 9) + ")", verification_rows)

# ---------- Fase E: proposições (assets produzidos por E1–E3) ----------
proposicoes = json.loads((ROOT / "app/src/main/assets/proposicoes/proposicoes.json").read_text())
janela = proposicoes.get("janela") or {}
for proposta in proposicoes.get("propositions") or []:
    identificador = str(proposta.get("id") or "")
    if not identificador or not (proposta.get("targets") or []):
        continue
    db.execute(
        "INSERT OR REPLACE INTO proposition VALUES(" + ",".join("?" * 15) + ")",
        (
            identificador, proposta.get("sigla", ""), proposta.get("numero", ""),
            proposta.get("ano", ""), proposta.get("ementa", ""), proposta.get("situacao", ""),
            proposta.get("situacaoTramitacao", "DESCONHECIDA"), proposta.get("codSituacao", ""),
            proposta.get("dataSituacao", ""), proposta.get("dataAtualizacao", ""),
            proposta.get("url", ""), proposicoes.get("checkedAt", ""),
            janela.get("desde", ""), janela.get("ate", ""),
            json.dumps(proposta.get("lacunas") or [], ensure_ascii=False),
        ),
    )
    for fonte in proposta.get("fontes") or []:
        db.execute(
            "INSERT OR REPLACE INTO proposition_source VALUES(" + ",".join("?" * 6) + ")",
            (
                f"{identificador}|{fonte.get('casa', '')}|{fonte.get('id', '')}",
                identificador, fonte.get("casa", ""), str(fonte.get("id", "")),
                fonte.get("url", ""), fonte.get("situacao", ""),
            ),
        )
    for alvo in proposta["targets"]:
        db.execute(
            "INSERT OR REPLACE INTO proposition_target VALUES(" + ",".join("?" * 8) + ")",
            (
                f"{identificador}|{alvo.get('normUid', '')}", identificador,
                alvo.get("normUid", ""),
                json.dumps(alvo.get("articleNumbers") or []),
                alvo.get("method", ""), alvo.get("evidence", ""),
                alvo.get("confidence", ""), proposicoes.get("checkedAt", ""),
            ),
        )
    situacao = proposta.get("situacao")
    if situacao:
        db.execute(
            "INSERT OR REPLACE INTO proposition_status_log VALUES(" + ",".join("?" * 6) + ")",
            (
                f"{identificador}|{proposta.get('dataSituacao', '')}|{situacao}",
                identificador, situacao, proposta.get("codSituacao", ""),
                proposta.get("dataSituacao", ""), proposicoes.get("checkedAt", ""),
            ),
        )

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
checks["versoes_com_data_de_vigencia"] = count(
    "SELECT count(*) FROM article_history WHERE effective_from IS NOT NULL")
checks["versoes_com_vigencia_calculada"] = count(
    "SELECT count(*) FROM article_history WHERE effective_basis LIKE 'CALCULATED_%'")
checks["effective_basis_ausente"] = count(
    "SELECT count(*) FROM article_history WHERE effective_basis IS NULL OR effective_basis=''")
checks["vigencia_calculada_sem_rationale"] = count(
    "SELECT count(*) FROM article_history WHERE effective_basis LIKE 'CALCULATED_%' "
    "AND (rationale IS NULL OR rationale='')")
checks["vigencia_sem_basis"] = count(
    "SELECT count(*) FROM article_history WHERE effective_from IS NOT NULL "
    "AND (effective_basis IS NULL OR effective_basis='')")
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

# ---------- verificações da Fase E ----------
checks["proposicoes"] = {
    "proposition": count("SELECT count(*) FROM proposition"),
    "proposition_source": count("SELECT count(*) FROM proposition_source"),
    "proposition_target": count("SELECT count(*) FROM proposition_target"),
    "proposition_status_log": count("SELECT count(*) FROM proposition_status_log"),
}
checks["proposition_target_orfaos"] = count(
    "SELECT count(*) FROM proposition_target t LEFT JOIN proposition p "
    "ON t.proposition_id=p.id WHERE p.id IS NULL")
checks["proposition_target_norm_inexistente"] = count(
    "SELECT count(*) FROM proposition_target t LEFT JOIN norm n ON t.norm_uid=n.uid "
    "WHERE n.uid IS NULL")
checks["proposition_sem_evidencia"] = count(
    "SELECT count(*) FROM proposition_target WHERE evidence IS NULL OR evidence=''")
checks["proposition_sem_metodo"] = count(
    "SELECT count(*) FROM proposition_target WHERE method IS NULL OR method=''")
checks["proposition_status_orfaos"] = count(
    "SELECT count(*) FROM proposition_status_log s LEFT JOIN proposition p "
    "ON s.proposition_id=p.id WHERE p.id IS NULL")
checks["proposition_tramitacao_invalida"] = count(
    "SELECT count(*) FROM proposition WHERE situacao_tramitacao NOT IN "
    "('EM_TRAMITE','ENCERRADA','DESCONHECIDA')")
checks["proposition_url_nao_oficial"] = count(
    "SELECT count(*) FROM proposition WHERE url IS NOT NULL AND url<>'' "
    "AND url NOT LIKE 'https://%.camara.leg.br/%' "
    "AND url NOT LIKE 'https://www.camara.leg.br/%' "
    "AND url NOT LIKE 'https://%.senado.leg.br/%' "
    "AND url NOT LIKE 'https://senado.leg.br/%' "
    "AND url NOT LIKE 'https://%.senado.gov.br/%' "
    "AND url NOT LIKE 'https://senado.gov.br/%'")

# ---------- requisitos v1.7 (Fases A/G) ----------
checks["recovery_status_ausente"] = count(
    "SELECT count(*) FROM article_history WHERE recovery_status IS NULL OR recovery_status=''")
checks["recovery_status_invalido"] = count(
    "SELECT count(*) FROM article_history WHERE recovery_status NOT IN "
    "('CONFIRMED_FULL','CONFIRMED_PARTIAL','EVENT_ONLY')")
checks["source_document_sem_url"] = count(
    "SELECT count(*) FROM source_document WHERE url IS NULL OR url=''")
checks["publicacao_sem_url"] = count(
    "SELECT count(*) FROM publication WHERE url IS NULL OR url=''")
checks["versao_com_texto_sem_fonte"] = count(
    "SELECT count(*) FROM article_history WHERE text IS NOT NULL AND text<>'' "
    "AND (source IS NULL OR source='')")

alter_statements = re.findall(r"ALTER\s+TABLE\s+\w+\s+(.+?)(?:\"|\)|$)", DB_SQL, re.I | re.S)
checks["migracao_sem_drop"] = "DROP " not in DB_SQL.upper()
checks["migracao_somente_add_column"] = all(
    re.match(r"\s*ADD\s+COLUMN\b", stmt, re.I) for stmt in alter_statements
)

# Gate de publicação: nenhuma verificação abaixo pode passar com dado inventado.
checks["gate_publicacao"] = all((
    checks["foreign_key_check"] == [],
    checks["integrity_check"] == "ok",
    checks["eventos_sem_publicacao"] == 0,
    checks["event_target_orfaos"] == 0,
    checks["historico_com_evento_inexistente"] == 0,
    checks["sequencias_descontiguas"] == 0,
    checks["versoes_duplicadas"] == 0,
    checks["eventos_duplicados"] == 0,
    checks["recovery_status_ausente"] == 0,
    checks["recovery_status_invalido"] == 0,
    checks["versao_com_texto_sem_fonte"] == 0,
    checks["effective_basis_ausente"] == 0,
    checks["vigencia_calculada_sem_rationale"] == 0,
    checks["vigencia_sem_basis"] == 0,
    checks["proposition_target_orfaos"] == 0,
    checks["proposition_target_norm_inexistente"] == 0,
    checks["proposition_sem_evidencia"] == 0,
    checks["proposition_sem_metodo"] == 0,
    checks["proposition_status_orfaos"] == 0,
    checks["proposition_tramitacao_invalida"] == 0,
    checks["proposition_url_nao_oficial"] == 0,
))

# ---------- migração v1 -> v4 ----------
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
    "colunas_v4_presentes": "effective_basis" in added_columns,
    "texto_preservado": legacy.execute(
        "SELECT text FROM article_history").fetchone()[0] == "texto antigo",
    "nota_preservada": legacy.execute("SELECT text FROM note WHERE id='n1'").fetchone()[0]
    == "anotação preservada",
    "drop_usado": "DROP " in DB_SQL.upper(),
}

print(json.dumps(checks, ensure_ascii=False, indent=2, default=str))
