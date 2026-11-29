#!/usr/bin/env python3
"""Verificador L2 da Fase F1: capas processuais e vínculos literais.

Não faz rede. Valida que o snapshot é reproduzível por comando único, que a
vinculação norma↔processo existe literalmente no texto legislativo, que nenhum
texto decisório/tese foi introduzido, que falha do DataJud vira lacuna
explícita e que o modo padrão é offline-first.
"""
from __future__ import annotations

import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))
import cjhttp  # noqa: E402
import juris_f1 as jf  # noqa: E402

HISTORY_HASH = "fd9fb2e81520083864620aa6c94b759bdcc7cdbe16769d02e73896d05c78bacf"
DB = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text(encoding="utf-8")
LEGAL_SCHEMA = (ROOT / "app/src/main/java/com/codex/juris/data/LegalSchema.kt").read_text(encoding="utf-8")
PROIBIDAS = ("tese", "ementa", "decisao", "decision", "acordao", "texto_decisorio")


def host_oficial(url: str) -> bool:
    parsed = urlparse(url)
    return parsed.scheme == "https" and (parsed.hostname or "").endswith("jus.br")


def main() -> int:
    curadoria = json.loads(jf.CURADORIA.read_text(encoding="utf-8"))
    conteudo_asset = jf.SAIDA.read_text(encoding="utf-8")
    snapshot = json.loads(conteudo_asset)
    esperado = jf.montar(curadoria, snapshot["checkedAt"], False)
    processos = snapshot.get("processes") or []
    alvos = [alvo for processo in processos for alvo in (processo.get("targets") or [])]
    chaves = (
        {chave for processo in processos for chave in processo}
        | {chave for alvo in alvos for chave in alvo}
    )

    citacoes_literais = True
    for alvo in alvos:
        artigos = jf.artigos_do_asset(alvo["evidenceFile"])
        if alvo["evidence"] not in artigos.get(str(alvo["articleNumber"]), ""):
            citacoes_literais = False

    # Offline-first: nenhuma chamada de rede pode ocorrer sem --rede.
    post_original = jf.cjhttp.post_json
    fetch_original = jf.cjhttp.fetch_bytes

    def sem_rede(*_args, **_kwargs):
        raise AssertionError("rede chamada em geração offline")

    jf.cjhttp.post_json = sem_rede
    jf.cjhttp.fetch_bytes = sem_rede
    try:
        offline = jf.montar(curadoria, snapshot["checkedAt"], False)
        offline_ok = jf.compacto(offline) == jf.compacto(snapshot)
    finally:
        jf.cjhttp.post_json = post_original
        jf.cjhttp.fetch_bytes = fetch_original

    # Falha transitória do DataJud: lacuna explícita, nunca capa vazia.
    def erro_datajud(*_args, **_kwargs):
        return cjhttp.FetchResult(
            url=jf.DATAJUD, status="ERROR", mime_type="application/json",
            content=b"", source="datajud", attempts=1, http_status=504,
            error="504 Gateway Time-out",
        )

    jf.cjhttp.post_json = erro_datajud
    try:
        falha = jf.consultar_datajud(snapshot["checkedAt"])
    finally:
        jf.cjhttp.post_json = post_original
    falha_e_lacuna = (
        falha.get("estado") == "LACUNA_EXPLICITA"
        and falha.get("httpStatus") == 504
        and bool(falha.get("motivo"))
        and not any(campo in falha for campo in ("tribunal", "classe", "orgaoJulgador", "movimentos"))
    )

    auditado = subprocess.run(
        [sys.executable, str(ROOT / "tools/audit_sqlite.py")],
        cwd=ROOT, capture_output=True, text=True, check=False,
    )
    auditoria = json.loads(auditado.stdout) if auditado.returncode == 0 else {}

    # A CLI --check declarada no argparse precisa funcionar sem gravar o asset.
    antes_asset = jf.SAIDA.read_bytes()
    cli = subprocess.run(
        [sys.executable, str(ROOT / "tools/juris_f1.py"), "--check",
         "--checked-at", snapshot["checkedAt"]],
        cwd=ROOT, capture_output=True, text=True, check=False,
    )
    cli_dados = json.loads(cli.stdout) if cli.returncode == 0 else {}
    cli_valido = (
        cli.returncode == 0
        and cli_dados.get("valido") is True
        and cli_dados.get("processos") == len(processos)
        and cli_dados.get("vinculos") == len(alvos)
        and jf.SAIDA.read_bytes() == antes_asset
    )

    verificacoes = {
        "cli_check": cli_valido,
        "asset_reproduzivel": (
            jf.compacto(esperado) == jf.compacto(snapshot)
            and conteudo_asset == json.dumps(
                snapshot, sort_keys=True, ensure_ascii=False, indent=2) + "\n"
        ),
        "carimbo_aprovado": (
            snapshot["decisao"]["carimbo"] == jf.CARIMBO
            and snapshot["decisao"]["autoridade"] == "Ledson"
            and str(snapshot["decisao"]["opcao"]) == "ii"
        ),
        "citacao_literal": bool(alvos) and citacoes_literais,
        "vinculos_estaveis": (
            len({alvo["refId"] for alvo in alvos}) == len(alvos)
            and len({alvo["targetKey"] for alvo in alvos}) == len(alvos)
            and all(alvo["articleUid"].endswith("#art-" + alvo["articleNumber"]) for alvo in alvos)
        ),
        "sem_veredito_inventado": all(
            alvo["reviewStatus"] == "PENDENTE"
            and not alvo.get("reviewedBy")
            and not alvo.get("reviewedAt")
            and not alvo.get("reviewNote")
            for alvo in alvos
        ),
        "badge_e_origem": all(
            processo["badge"] in ("OFICIAL", "CURADO") and processo["source"].endswith("jus.br")
            for processo in processos
        ),
        "urls_oficiais": all(
            host_oficial(url)
            for processo in processos
            for url in (processo["evidenceUrl"], processo.get("movementsUrl") or "https://pje.jus.br/")
        ),
        "cobertura_declarada": (
            (snapshot.get("cobertura") or {}).get("declarada") is True
            and bool(snapshot.get("cobertura", {}).get("porTribunal"))
            and (snapshot.get("cobertura") or {}).get("semTextoDecisorio") is True
            and (snapshot.get("cobertura") or {}).get("semTeseInferida") is True
            and len(snapshot.get("lacunas") or []) > 0
        ),
        "sem_campos_decisorios": all(
            not any(palavra in chave.lower() for palavra in PROIBIDAS) for chave in chaves
        ),
        "schema_add_only": (
            "const val DB_VERSION = LegalSchema.VERSION" in DB
            and "const val VERSION = 8" in LEGAL_SCHEMA
            and "DROP " not in DB.upper()
            and all(re.match(r"\s*ADD\s+COLUMN\b", stmt, re.I) for stmt in alter_statements(DB))
            and len(jf_dbtables(DB)) == 3
            and all("CREATE TABLE IF NOT EXISTS" in sql for sql in jf_dbtables(DB))
            and "status TEXT NOT NULL DEFAULT 'SEM_TESE'" in DB
            and "badge TEXT NOT NULL CHECK(badge IN ('OFICIAL', 'CURADO'))" in DB
        ),
        "auditoria_aprovada": auditoria.get("gate_publicacao") is True
        and auditoria.get("f1_precedent") == 0
        and auditoria.get("f1_citacao_nao_literal") == 0,
        "cjhttp_unico": (
            "import cjhttp" in (ROOT / "tools/juris_f1.py").read_text(encoding="utf-8")
            and "requests." not in (ROOT / "tools/juris_f1.py").read_text(encoding="utf-8")
            and "urlopen(" not in (ROOT / "tools/juris_f1.py").read_text(encoding="utf-8")
        ),
        "offline_first": offline_ok,
        "datajud_falha_e_lacuna": falha_e_lacuna,
        "historico_inalterado": hashlib.sha256(
            (ROOT / "app/src/main/assets/lawversions/history.json").read_bytes()
        ).hexdigest() == HISTORY_HASH,
    }
    aprovado = all(verificacoes.values())
    print(json.dumps({
        "checks": verificacoes,
        "aprovado": aprovado,
        "contagens": {
            "processos": len(processos),
            "vinculos": len(alvos),
            "lacunas": len(snapshot.get("lacunas") or []),
            "history_sha256": hashlib.sha256(
                (ROOT / "app/src/main/assets/lawversions/history.json").read_bytes()
            ).hexdigest(),
            "asset_sha256": hashlib.sha256(conteudo_asset.encode("utf-8")).hexdigest(),
        },
    }, ensure_ascii=False, indent=2))
    return 0 if aprovado else 1


def alter_statements(fonte: str) -> list[str]:
    """Todo ALTER existente deve ser ADD COLUMN (contrato v1.7)."""
    return re.findall(r"ALTER\s+TABLE\s+\w+\s+(.+?)(?:\"|\)|$)", fonte, re.I | re.S)


def jf_dbtables(fonte: str) -> list[str]:
    """Tabelas F1 declaradas em HistorySchema, sem depender de Android."""
    inicio = fonte.find("val V7_TABLES:")
    fim = fonte.find("val V7_INDEXES:", inicio)
    if inicio < 0 or fim < 0:
        return []
    return re.findall(r'"""\s*(CREATE TABLE IF NOT EXISTS.*?)"""', fonte[inicio:fim], re.S)


if __name__ == "__main__":
    raise SystemExit(main())
