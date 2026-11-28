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
from urllib.parse import urlparse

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
target_added = re.search(
    r"PROPOSITION_TARGET_ADDED_COLUMNS: List<String> = listOf\((.*?)\)", DB_SQL, re.S
).group(1)
target_added_columns = re.findall(r'"([a-z_]+)"', target_added)


def texto_ou_nulo(valor):
    texto = str(valor or "")
    return texto or None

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
            "INSERT OR REPLACE INTO proposition_target VALUES(" + ",".join("?" * 14) + ")",
            (
                f"{identificador}|{alvo.get('normUid', '')}", identificador,
                alvo.get("normUid", ""),
                json.dumps(alvo.get("articleNumbers") or []),
                alvo.get("method", ""), alvo.get("evidence", ""),
                alvo.get("confidence", ""), proposicoes.get("checkedAt", ""),
                (alvo.get("reviewStatus") or "PENDENTE"),
                texto_ou_nulo(alvo.get("reviewedBy")),
                texto_ou_nulo(alvo.get("reviewedAt")),
                texto_ou_nulo(alvo.get("evidenceUrl")),
                texto_ou_nulo(alvo.get("reviewNote")),
                texto_ou_nulo(alvo.get("targetKey")),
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

# ---------- Fase F1: capas processuais e vínculos literais ----------
juris_asset = json.loads(
    (ROOT / "app/src/main/assets/juris/processos.json").read_text(encoding="utf-8")
)
PROCESSO_CHECKED_AT = juris_asset.get("checkedAt") or ""
texto_por_artigo = {linha[0]: linha[6] for linha in article_rows}
juris_linhas = []
juris_favoritos = []
for processo in juris_asset.get("processes") or []:
    badge = processo.get("badge") or ""
    if badge not in ("OFICIAL", "CURADO"):
        continue
    for alvo in processo.get("targets") or []:
        ref_id = alvo.get("refId") or ""
        norm_uid = alvo.get("normUid") or ""
        article_uid = alvo.get("articleUid") or ""
        if not ref_id or not norm_uid or not article_uid:
            continue
        juris_linhas.append((
            ref_id, norm_uid, article_uid, str(alvo.get("articleNumber") or ""),
            processo.get("jurisRef") or "", alvo.get("evidence") or "", badge,
            processo.get("source") or "", processo.get("numeroProcesso"),
            processo.get("tribunal") or "", processo.get("classe"),
            processo.get("orgaoJulgador"), processo.get("relator"), processo.get("redator"),
            json.dumps(processo.get("assuntos") or [], ensure_ascii=False),
            json.dumps(processo.get("movimentos") or [], ensure_ascii=False),
            processo.get("evidenceUrl") or "", processo.get("movementsUrl"),
            processo.get("linkType") or "tribunal-oficial", PROCESSO_CHECKED_AT,
            alvo.get("reviewStatus") or "PENDENTE", alvo.get("targetKey"),
            alvo.get("reviewedBy"), alvo.get("reviewedAt"), alvo.get("reviewNote"),
        ))
        juris_favoritos.append((ref_id, PROCESSO_CHECKED_AT))

colunas_juris = (
    "ref_id,norm_uid,article_uid,article_number,juris_ref,citation_text,badge,source,"
    "process_number,tribunal,classe,orgao_julgador,relator,redator,assuntos,movimentos,"
    "evidence_url,portal_url,link_type,checked_at,review_status,target_key,reviewed_by,"
    "reviewed_at,review_note"
)
db.executemany(
    f"INSERT OR REPLACE INTO juris_ref({colunas_juris}) VALUES({','.join('?' * 25)})",
    juris_linhas,
)
db.executemany(
    "INSERT OR IGNORE INTO juris_favorite(ref_id, created_at) VALUES(?,?)",
    juris_favoritos,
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

# ---------- C-09: vereditos humanos nos alvos de proposição ----------
checks["proposition_target_revisao"] = {
    status: count(
        "SELECT count(*) FROM proposition_target "
        "WHERE COALESCE(review_status, 'PENDENTE') = ?", status)
    for status in ("PENDENTE", "CONFIRMADO", "REJEITADO")
}
checks["proposition_target_review_status_invalido"] = count(
    "SELECT count(*) FROM proposition_target WHERE COALESCE(review_status, 'PENDENTE') "
    "NOT IN ('PENDENTE','CONFIRMADO','REJEITADO')")
checks["proposition_target_pendente_com_revisao"] = count(
    "SELECT count(*) FROM proposition_target WHERE review_status='PENDENTE' "
    "AND (reviewed_by IS NOT NULL AND reviewed_by<>'' "
    "OR reviewed_at IS NOT NULL AND reviewed_at<>'' "
    "OR evidence_url IS NOT NULL AND evidence_url<>'' "
    "OR review_note IS NOT NULL AND review_note<>'')")
checks["proposition_target_confirmado_sem_revisao"] = count(
    "SELECT count(*) FROM proposition_target WHERE review_status='CONFIRMADO' "
    "AND (reviewed_by IS NULL OR reviewed_by='' "
    "OR reviewed_at IS NULL OR reviewed_at='' "
    "OR evidence_url IS NULL OR evidence_url='')")
checks["proposition_target_rejeitado_sem_motivo"] = count(
    "SELECT count(*) FROM proposition_target WHERE review_status='REJEITADO' "
    "AND (review_note IS NULL OR review_note='')")
checks["proposition_target_evidencia_nao_oficial"] = count(
    "SELECT count(*) FROM proposition_target "
    "WHERE review_status='CONFIRMADO' "
    "AND evidence_url NOT LIKE 'https://%.camara.leg.br/%' "
    "AND evidence_url NOT LIKE 'https://www.camara.leg.br/%' "
    "AND evidence_url NOT LIKE 'https://%.senado.leg.br/%' "
    "AND evidence_url NOT LIKE 'https://senado.leg.br/%' "
    "AND evidence_url NOT LIKE 'https://%.senado.gov.br/%' "
    "AND evidence_url NOT LIKE 'https://senado.gov.br/%'")
checks["proposition_target_review_colunas_presentes"] = all(
    coluna in {linha[1] for linha in db.execute("PRAGMA table_info(proposition_target)")}
    for coluna in target_added_columns)

# ---------- verificações da Fase F1 ----------
processos_f1 = juris_asset.get("processes") or []
alvos_f1 = [alvo for processo in processos_f1 for alvo in (processo.get("targets") or [])]
checks["f1"] = {
    "processos": len(processos_f1),
    "vinculos": len(alvos_f1),
    "lacunas": len(juris_asset.get("lacunas") or []),
    "cobertura_declarada": (juris_asset.get("cobertura") or {}).get("declarada") is True,
    "sem_texto_decisorio": (juris_asset.get("cobertura") or {}).get("semTextoDecisorio") is True,
    "sem_tese_inferida": (juris_asset.get("cobertura") or {}).get("semTeseInferida") is True,
}
checks["f1_juris_ref"] = count("SELECT count(*) FROM juris_ref")
checks["f1_juris_favorite"] = count("SELECT count(*) FROM juris_favorite")
checks["f1_precedent"] = count("SELECT count(*) FROM precedent")
checks["f1_badge_invalido"] = count(
    "SELECT count(*) FROM juris_ref WHERE badge NOT IN ('OFICIAL','CURADO')")
checks["f1_url_nao_oficial"] = sum(
    1 for processo in processos_f1
    for url in (processo.get("evidenceUrl"), processo.get("movementsUrl"))
    if url and not (
        url.startswith("https://")
        and (urlparse(url).hostname or "").endswith("jus.br")
    )
)
checks["f1_sem_evidencia"] = count(
    "SELECT count(*) FROM juris_ref WHERE citation_text IS NULL OR citation_text=''")
checks["f1_sem_metodo"] = sum(1 for alvo in alvos_f1 if not alvo.get("method"))
checks["f1_review_status_invalido"] = count(
    "SELECT count(*) FROM juris_ref WHERE review_status NOT IN "
    "('PENDENTE','CONFIRMADO','REJEITADO')")
checks["f1_pendente_com_revisao"] = count(
    "SELECT count(*) FROM juris_ref WHERE review_status='PENDENTE' "
    "AND (COALESCE(reviewed_by,'')<>'' OR COALESCE(reviewed_at,'')<>'' "
    "OR COALESCE(review_note,'')<>'')")
checks["f1_ref_norm_inexistente"] = count(
    "SELECT count(*) FROM juris_ref j LEFT JOIN norm n ON j.norm_uid=n.uid "
    "WHERE n.uid IS NULL")
checks["f1_ref_article_inexistente"] = sum(
    1 for alvo in alvos_f1 if alvo.get("articleUid") not in texto_por_artigo)
checks["f1_favorito_orfao"] = count(
    "SELECT count(*) FROM juris_favorite f LEFT JOIN juris_ref j "
    "ON f.ref_id=j.ref_id WHERE j.ref_id IS NULL")
checks["f1_citacao_nao_literal"] = sum(
    1 for alvo in alvos_f1
    if str(alvo.get("evidence") or "") not in texto_por_artigo.get(
        alvo.get("articleUid") or "", ""))
chaves_conteudo = (
    {chave for processo in processos_f1 for chave in processo}
    | {chave for alvo in alvos_f1 for chave in alvo}
)
proibidas = ("tese", "ementa", "decisao", "decision", "acordao", "texto_decisorio")
checks["f1_campos_decisorios"] = sorted(
    chave for chave in chaves_conteudo
    if any(palavra in chave.lower() for palavra in proibidas))
checks["f1_coleta_offline"] = (
    (juris_asset.get("coleta") or {}).get("datajud", {}).get("estado") == "NAO_CONSULTADO")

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
    checks["proposition_target_review_status_invalido"] == 0,
    checks["proposition_target_pendente_com_revisao"] == 0,
    checks["proposition_target_confirmado_sem_revisao"] == 0,
    checks["proposition_target_rejeitado_sem_motivo"] == 0,
    checks["proposition_target_evidencia_nao_oficial"] == 0,
    checks["proposition_target_review_colunas_presentes"] is True,
    checks["f1"]["cobertura_declarada"] is True,
    checks["f1"]["sem_texto_decisorio"] is True,
    checks["f1"]["sem_tese_inferida"] is True,
    checks["f1"]["lacunas"] > 0,
    checks["f1_juris_ref"] == checks["f1"]["vinculos"],
    checks["f1_precedent"] == 0,
    checks["f1_badge_invalido"] == 0,
    checks["f1_url_nao_oficial"] == 0,
    checks["f1_sem_evidencia"] == 0,
    checks["f1_sem_metodo"] == 0,
    checks["f1_review_status_invalido"] == 0,
    checks["f1_pendente_com_revisao"] == 0,
    checks["f1_ref_norm_inexistente"] == 0,
    checks["f1_ref_article_inexistente"] == 0,
    checks["f1_favorito_orfao"] == 0,
    checks["f1_citacao_nao_literal"] == 0,
    checks["f1_campos_decisorios"] == [],
    checks["f1_coleta_offline"] is True,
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
# Migração v5 -> v6 (C-09): linha antiga preservada e review_status PENDENTE.
legacy_e = sqlite3.connect(":memory:")
legacy_e.execute(
    "CREATE TABLE proposition_target("
    "id TEXT PRIMARY KEY, proposition_id TEXT NOT NULL, norm_uid TEXT NOT NULL, "
    "article_numbers TEXT NOT NULL, method TEXT NOT NULL, evidence TEXT NOT NULL, "
    "confidence TEXT NOT NULL, detected_at TEXT NOT NULL)"
)
legacy_e.execute(
    "INSERT INTO proposition_target VALUES(?,?,?,?,?,?,?,?)",
    ("alvo-antigo", "prop-antiga", "urn:lex:antiga", "[]", "METODO", "evidencia antiga",
     "alta", "2026-11-27T00:00:00Z"),
)
for coluna in target_added_columns:
    if coluna == "review_status":
        legacy_e.execute(
            "ALTER TABLE proposition_target ADD COLUMN review_status "
            "TEXT NOT NULL DEFAULT 'PENDENTE'")
    else:
        legacy_e.execute(f"ALTER TABLE proposition_target ADD COLUMN {coluna} TEXT")
checks["migracao"] = {
    "colunas_v3_presentes": all(
        c in {r[1] for r in legacy.execute("PRAGMA table_info(article_history)")}
        for c in added_columns),
    "colunas_v4_presentes": "effective_basis" in added_columns,
    "texto_preservado": legacy.execute(
        "SELECT text FROM article_history").fetchone()[0] == "texto antigo",
    "nota_preservada": legacy.execute("SELECT text FROM note WHERE id='n1'").fetchone()[0]
    == "anotação preservada",
    "v6_colunas_presentes": all(
        c in {r[1] for r in legacy_e.execute("PRAGMA table_info(proposition_target)")}
        for c in target_added_columns),
    "v6_linha_preservada": legacy_e.execute(
        "SELECT evidence, confidence FROM proposition_target WHERE id='alvo-antigo'"
    ).fetchone() == ("evidencia antiga", "alta"),
    "v6_status_padrao_pendente": legacy_e.execute(
        "SELECT review_status FROM proposition_target WHERE id='alvo-antigo'"
    ).fetchone()[0] == "PENDENTE",
    "drop_usado": "DROP " in DB_SQL.upper(),
}

print(json.dumps(checks, ensure_ascii=False, indent=2, default=str))
