#!/usr/bin/env python3
"""Verificação de saída da Fase E (proposições em curso).

Só usa dados já produzidos: asset de proposições, conectores oficiais, SQL de
`LawDatabase.kt` e a auditoria real do SQLite. Nenhuma requisição de rede.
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

import connectors_camara as cc  # noqa: E402
import connectors_senado as cs  # noqa: E402
import proposicoes_e as pe  # noqa: E402

ASSETS = ROOT / "app/src/main/assets"
DB = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text()
HISTORY_HASH = "251697e5c4d1e6ca91b813dd1d7019a58d91d1008c3f10c2126068c245973a3b"
ESTADOS = ("EM_TRAMITE", "ENCERRADA", "DESCONHECIDA")
HOSTS_OFICIAIS = (
    "camara.leg.br", "senado.leg.br", "senado.gov.br",
)


def host_permitido(url: str) -> bool:
    try:
        host = (urlparse(url).hostname or "").lower()
    except ValueError:
        return False
    return host in HOSTS_OFICIAIS or any(host.endswith("." + h) for h in HOSTS_OFICIAIS)


def main() -> int:
    dados = json.loads((ASSETS / "proposicoes/proposicoes.json").read_text(encoding="utf-8"))
    auditoria = json.loads(subprocess.run(
        [sys.executable, str(ROOT / "tools/audit_sqlite.py")],
        cwd=ROOT, capture_output=True, text=True, check=True,
    ).stdout)

    props = dados.get("propositions") or []
    hash_history = hashlib.sha256(
        (ASSETS / "lawversions/history.json").read_bytes()
    ).hexdigest()

    verificacoes = {
        "E1_conector_camara_v2": (
            "siglaTipo" in str(cc.FILTROS_CONFIRMADOS)
            and "/api/v2/proposicoes" in str(cc.CamaraProposicoesConnector().cobertura())
        ),
        "E1_janela_aplicada_a_coleta": (
            bool((dados.get("janela") or {}).get("desde"))
            and bool((dados.get("janela") or {}).get("ate"))
            and all(str((dados.get("janela") or {}).get(chave)) in
                    (dados.get("coleta", {}).get("camara", {}).get("cursor") or "")
                    for chave in ("desde", "ate"))
            and not any("sem interpretação confirmada" in lacuna
                        for lacuna in (dados.get("lacunas") or []))
        ),
        "E1_sem_http_direto": all(
            "requests." not in (ROOT / f"tools/{arquivo}").read_text()
            and "urlopen(" not in (ROOT / f"tools/{arquivo}").read_text()
            for arquivo in ("connectors_camara.py", "connectors_senado.py", "proposicoes_e.py")
        ),
        "E2_rota_atual_e_deprecada": (
            "/dadosabertos/processo" in str(cs.SenadoProcessoConnector().cobertura()["rota_atual"])
            and "/materia/atualizadas" in str(
                cs.SenadoProcessoConnector().cobertura()["rotas_deprecadas"])
        ),
        "E3_toda_relacao_com_evidencia": all(
            alvo.get("evidence") and alvo.get("method") and alvo.get("normUid")
            for proposta in props for alvo in (proposta.get("targets") or [])
        ),
        "E3_sem_alvo_vazio": all(proposta.get("targets") for proposta in props),
        "E3_proveniencia_confidence": all(
            alvo.get("confidence") in ("alta", "media")
            for proposta in props for alvo in (proposta.get("targets") or [])
        ),
        "E4_status_explicito": all(
            proposta.get("situacaoTramitacao") in ESTADOS for proposta in props
        ),
        "E4_status_inesperado_nao_confirmado": (
            pe.classificar_tramitacao({"situacao": "SIGLA INESPERIDA"}) == "DESCONHECIDA"
            and pe.classificar_tramitacao({
                "tramitando": "Sim", "situacao": "Perdeu a Eficácia"}) == "DESCONHECIDA"
        ),
        "E4_urls_oficiais_ou_vazias": all(
            not proposta.get("url") or host_permitido(proposta["url"])
            for proposta in props
        ),
        "E5_schema_add_only": (
            "const val DB_VERSION = 5" in DB and "DROP " not in DB.upper()
            and "CREATE TABLE IF NOT EXISTS proposition" in DB
            and "CREATE TABLE IF NOT EXISTS proposition_target" in DB
        ),
        "E5_auditoria_aprovada": auditoria.get("gate_publicacao") is True,
        "E5_dados_persistidos": all(
            auditoria["proposicoes"][tabela] > 0
            for tabela in ("proposition", "proposition_source", "proposition_target",
                           "proposition_status_log")
        ),
        "E5_sem_orfaos": all(auditoria[chave] == 0 for chave in (
            "proposition_target_orfaos", "proposition_target_norm_inexistente",
            "proposition_status_orfaos",
        )),
        "E5_juridico_inalterado": hash_history == HISTORY_HASH,
    }
    aprovado = all(verificacoes.values())
    print(json.dumps({
        "checks": verificacoes,
        "aprovado": aprovado,
        "contagens": {
            "proposicoes": len(props),
            "alvos": sum(len(p.get("targets") or []) for p in props),
            "situacao_tramitacao": dados["estatisticas"]["situacao_tramitacao"],
            "history_sha256": hash_history,
        },
    }, ensure_ascii=False, indent=2, sort_keys=True))
    return 0 if aprovado else 1


if __name__ == "__main__":
    raise SystemExit(main())
