#!/usr/bin/env python3
"""Verificação de saída da Fase E (proposições em curso).

Só usa dados já produzidos: asset de proposições, conectores oficiais, SQL de
`LawDatabase.kt` e a auditoria real do SQLite. Nenhuma requisição de rede.
"""

from __future__ import annotations

import copy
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
import overlay_e3 as oe  # noqa: E402
import proposicoes_e as pe  # noqa: E402

ASSETS = ROOT / "app/src/main/assets"
DB = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text()
LEGAL_SCHEMA = (ROOT / "app/src/main/java/com/codex/juris/data/LegalSchema.kt").read_text()
HISTORY_HASH = "fd9fb2e81520083864620aa6c94b759bdcc7cdbe16769d02e73896d05c78bacf"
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
    try:
        overlay = oe.carregar()
        decisoes = oe.indice(overlay["decisions"])
        overlay_ok = True
    except oe.OverlayInvalido:
        overlay, decisoes, overlay_ok = {}, {}, False
    refs_validas = False
    if overlay_ok:
        try:
            oe.aplicar(copy.deepcopy(props), overlay)
            refs_validas = True
        except (oe.OverlayInvalido, KeyError):
            refs_validas = False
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
            "const val DB_VERSION = LegalSchema.VERSION" in DB
            and "const val VERSION = 8" in LEGAL_SCHEMA
            and "DROP " not in DB.upper()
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

    gerados: dict[tuple[str, str], dict] = {}
    duplicadas = False
    for proposta in props:
        for alvo in proposta.get("targets") or []:
            chave = (str(proposta.get("id") or ""), str(alvo.get("targetKey") or ""))
            if chave in gerados:
                duplicadas = True
            gerados[chave] = alvo
    Status = lambda alvo: alvo.get("reviewStatus") or "PENDENTE"
    campos_revisao = ("targetKey", "reviewedBy", "reviewedAt", "evidenceUrl", "reviewNote")
    pendentes = [a for a in gerados.values() if Status(a) == "PENDENTE"]
    confirmados = [a for a in gerados.values() if Status(a) == "CONFIRMADO"]
    rejeitados = [a for a in gerados.values() if Status(a) == "REJEITADO"]
    decisoes_por_chave = decisoes
    veredito_por_status = {"CONFIRMADO": "CONFIRMED", "REJEITADO": "REJECTED"}

    def tem_decisao(chave: tuple[str, str], verdict: str) -> bool:
        decisao = decisoes_por_chave.get(chave)
        return decisao is not None and decisao["verdict"] == verdict

    verificacoes.update({
        "C09_overlay_valido": overlay_ok,
        "C09_overlay_refs_validas": refs_validas,
        "C09_chaves_estaveis": bool(gerados) and not duplicadas and all(
            chave[0] and chave[1] for chave in gerados),
        "C09_status_explicito": all(
            Status(alvo) in oe.STATUS and all(campo in alvo for campo in campos_revisao)
            for alvo in gerados.values()),
        "C09_pendente_sem_revisao": all(
            not any(str(alvo.get(campo) or "") for campo in campos_revisao[1:])
            for alvo in pendentes),
        "C09_confirmado_com_evidencia": all(
            alvo.get("reviewedBy") and alvo.get("reviewedAt")
            and host_permitido(str(alvo.get("evidenceUrl") or ""))
            and tem_decisao(chave, "CONFIRMED")
            for chave, alvo in gerados.items() if Status(alvo) == "CONFIRMADO"),
        "C09_rejeitado_com_motivo": all(
            str(alvo.get("reviewNote") or "").strip()
            and tem_decisao(chave, "REJECTED")
            for chave, alvo in gerados.items() if Status(alvo) == "REJEITADO"),
        "C09_sem_veredito_inventado": all(
            Status(alvo) == "PENDENTE" or tem_decisao(chave, veredito_por_status[Status(alvo)])
            for chave, alvo in gerados.items()),
        "C09_overlay_refletido_no_asset": all(
            Status(gerados[chave]) == oe.VEREDITOS[decisao["verdict"]]
            for chave, decisao in decisoes_por_chave.items() if chave in gerados),
        "C09_contagens_consistentes": (
            (dados.get("estatisticas") or {}).get("revisao") == oe.contagens(props)
            and auditoria.get("proposition_target_revisao") == oe.contagens(props)),
        "C09_migracao_add_only": (
            "alterPropositionTargetStatements" in DB
            and "ADD COLUMN $coluna TEXT NOT NULL DEFAULT '$REVIEW_STATUS_PENDENTE'" in DB
            and "review_status TEXT NOT NULL DEFAULT 'PENDENTE'" in DB
            and not any("DROP " in item.upper() for item in (DB,))
            and auditoria.get("migracao", {}).get("v6_colunas_presentes") is True),
    })
    aprovado = all(verificacoes.values())
    print(json.dumps({
        "checks": verificacoes,
        "aprovado": aprovado,
        "contagens": {
            "proposicoes": len(props),
            "alvos": sum(len(p.get("targets") or []) for p in props),
            "situacao_tramitacao": dados["estatisticas"]["situacao_tramitacao"],
            "revisao_c09": oe.contagens(props),
            "decisoes_no_overlay": len(decisoes),
            "history_sha256": hash_history,
        },
    }, ensure_ascii=False, indent=2, sort_keys=True))
    return 0 if aprovado else 1


if __name__ == "__main__":
    raise SystemExit(main())
