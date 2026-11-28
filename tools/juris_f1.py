#!/usr/bin/env python3
"""Fase F1: snapshot offline-first de capas processuais e vínculos explícitos.

Fontes de verdade:
  * ``docs/F1_FONTES_OFICIAIS.json`` — curadoria de capas literalmente
    observadas em páginas oficiais (badge CURADO);
  * ``tools/cjhttp.py`` — único cliente HTTP, usado apenas com ``--rede`` para
    tentar a API pública do DataJud (badge OFICIAL) e registrar falhas como
    ``LACUNA_EXPLICITA``;
  * texto legislativo nos assets — única fonte permitida para vincular
    norma/artigo a processo: a citação ``(Vide ...)`` precisa existir
    literalmente no artigo indicado.

Nada aqui lê ou altera redação, vigência, ``recovery_status``, números
históricos ou ``history.json``. Nenhuma tese/ementa/texto decisório é
extraído. A saída é determinística para um mesmo ``--checked-at``.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))
import cjhttp  # noqa: E402
import fetch_redacoes as fr  # noqa: E402

CURADORIA = ROOT / "docs/F1_FONTES_OFICIAIS.json"
SAIDA = ROOT / "app/src/main/assets/juris/processos.json"
CARIMBO = "2026-11-28T14:20Z"
DATAJUD = "https://api-publica.datajud.cnj.jus.br"
ALIAS = "api_publica_trt2"
CHAVE_PUBLICA = "cDZHYzlZa0JadVREZDJCendQbXY6SkJlTzNjLV9TRENyQk1RdnFKZGRQdw=="
HOSTS_OFICIAIS = {
    "portal.stf.jus.br", "www.stf.jus.br", "api-publica.datajud.cnj.jus.br",
    "datajud-wiki.cnj.jus.br", "pje.trt2.jus.br", "pje.jus.br",
}
STATUS_PERMITIDOS = {"PENDENTE", "CONFIRMADO", "REJEITADO"}
BADGES = {"OFICIAL", "CURADO"}
METODOS = {"CITACAO_LITERAL", "CURADORIA_EXPLICITA"}


def compacto(obj: object) -> str:
    return json.dumps(obj, sort_keys=True, ensure_ascii=False, separators=(",", ":"))


def digest(valor: object) -> str:
    return hashlib.sha256(compacto(valor).encode("utf-8")).hexdigest()


def iso_utc(valor: str) -> str:
    parsed = datetime.fromisoformat(valor.replace("Z", "+00:00"))
    if parsed.tzinfo is None or parsed.utcoffset().total_seconds() != 0:
        raise ValueError(f"timestamp não UTC: {valor}")
    # Preserva o carimbo recebido (com ou sem segundos), sem inventar precisão.
    return valor if valor.endswith("Z") else parsed.isoformat().replace("+00:00", "Z")


def host_oficial(url: str) -> bool:
    parsed = urlparse(url)
    if parsed.scheme != "https" or not parsed.netloc:
        return False
    host = parsed.netloc.lower().split(":")[0]
    return host in HOSTS_OFICIAIS or host.endswith(".jus.br")


def link_type(url: str) -> str:
    host = urlparse(url).netloc.lower()
    if "stf.jus.br" in host:
        return "stf-portal"
    if "datajud" in host:
        return "datajud-oficial"
    return "tribunal-oficial"


def artigos_do_asset(caminho: str) -> dict[str, str]:
    caminho_rel = caminho[len("app/src/main/assets/"):]
    alvo = ROOT / "app/src/main/assets" / caminho_rel
    if not alvo.is_file():
        raise ValueError(f"arquivo de norma inexistente: {caminho}")
    _, artigos = fr.parse_markdown(alvo)
    return {
        str(numero): (item.get("text", "") if isinstance(item, dict) else str(item))
        for numero, item in artigos.items()
    }


def validar_fonte(fonte: dict, dados: dict) -> None:
    for campo in ("id", "jurisRef", "numeroProcesso", "tribunal", "badge",
                  "source", "evidenceUrl", "targets"):
        if not fonte.get(campo):
            raise ValueError(f"{fonte.get('id', '?')}: campo obrigatório ausente: {campo}")
    if fonte["badge"] not in BADGES:
        raise ValueError(f"{fonte['id']}: badge inválido: {fonte['badge']}")
    for url in (fonte["evidenceUrl"], fonte.get("movementsUrl", "")):
        if url and not host_oficial(url):
            raise ValueError(f"{fonte['id']}: URL não oficial: {url}")
    if not fonte.get("targets"):
        raise ValueError(f"{fonte['id']}: sem vínculo norma↔processo")
    for alvo in fonte["targets"]:
        for campo in ("normUid", "articleNumber", "evidenceFile", "evidence", "method"):
            if not alvo.get(campo):
                raise ValueError(f"{fonte['id']}: alvo sem {campo}")
        if alvo["method"] not in METODOS:
            raise ValueError(f"{fonte['id']}: método inválido: {alvo['method']}")
        if alvo["evidence"] not in artigos_do_asset(alvo["evidenceFile"]).get(
                str(alvo["articleNumber"]), ""):
            raise ValueError(
                f"{fonte['id']}: citação literal não encontrada no artigo "
                f"{alvo['articleNumber']} de {alvo['evidenceFile']}"
            )
    for movimento in fonte.get("movimentos") or []:
        if not movimento.get("descricao") or not movimento.get("data"):
            raise ValueError(f"{fonte['id']}: movimento sem data/descrição")
        datetime.strptime(movimento["data"], "%Y-%m-%d")


def chave_alvo(alvo: dict, fonte: dict) -> dict:
    norm_uid = alvo["normUid"]
    article_uid = f"{norm_uid}#art-{alvo['articleNumber']}"
    evidencia = digest(alvo["evidence"])[:10]
    alvo_key = digest([norm_uid, article_uid, alvo["method"], evidencia])[:16]
    ref_id = digest([fonte["id"], alvo_key])[:16]
    return {
        "refId": ref_id,
        "targetKey": alvo_key,
        "normUid": norm_uid,
        "articleUid": article_uid,
        "articleNumber": str(alvo["articleNumber"]),
        "method": alvo["method"],
        "evidence": alvo["evidence"],
        "evidenceFile": alvo["evidenceFile"],
        "reviewStatus": alvo.get("reviewStatus", "PENDENTE"),
        "reviewedBy": alvo.get("reviewedBy"),
        "reviewedAt": alvo.get("reviewedAt"),
        "reviewNote": alvo.get("reviewNote"),
    }


def consultar_datajud(checked_at: str) -> dict:
    """Best-effort: falha vira lacuna explícita; nunca inventa capa vazia."""
    chave = os.environ.get("CJ_DATAJUD_APIKEY", CHAVE_PUBLICA)
    resultado = {"endpoint": f"{DATAJUD}/{ALIAS}/_search",
                 "consulta": "numeroProcesso=10047522120205020000",
                 "checkedAt": checked_at, "estado": "LACUNA_EXPLICITA"}
    try:
        resposta = cjhttp.post_json(
            f"{DATAJUD}/{ALIAS}/_search",
            {"query": {"match": {"numeroProcesso": "10047522120205020000"}}},
            source="datajud", attempts=1,
            headers={"Authorization": f"APIKey {chave}"},
        )
    except cjhttp.CircuitOpen as exc:
        resultado["motivo"] = f"circuit breaker aberto: {exc}"
        return resultado
    resultado.update({
        "httpStatus": resposta.http_status,
        "status": resposta.status,
        "tentativas": resposta.attempts,
        "erro": resposta.error,
    })
    if resposta.status == "OK":
        try:
            corpo = json.loads(resposta.text("utf-8"))
            hits = ((corpo.get("hits") or {}).get("hits") or [])
            resultado["hits"] = len(hits)
            if hits:
                resultado["estado"] = "OK"
                resultado["fonte"] = "(capa confirmada; preencher curadoria antes de publicar)"
        except (ValueError, TypeError) as exc:
            resultado["motivo"] = f"JSON inválido: {exc}"
    else:
        resultado["motivo"] = "consulta ao DataJud sem resposta confirmada; nenhum metadado inferido"
    return resultado


def montar(dados: dict, checked_at: str, com_rede: bool) -> dict:
    decisao = dados["decisao"]
    if decisao["carimbo"] != CARIMBO or decisao["autoridade"] != "Ledson" \
            or str(decisao["opcao"]) != "ii":
        raise ValueError("carimbo de aprovação F1 ausente ou divergente")
    if dados["contract_version"] != 1:
        raise ValueError("contract_version de curadoria inesperado")
    iso_utc(checked_at)

    processos = []
    vistos: set[str] = set()
    for fonte in sorted(dados["fontes"], key=lambda f: f["id"]):
        validar_fonte(fonte, dados)
        if fonte["id"] in vistos:
            raise ValueError(f"fonte duplicada: {fonte['id']}")
        vistos.add(fonte["id"])
        alvos = []
        for alvo in fonte["targets"]:
            item = chave_alvo(alvo, fonte)
            status = item["reviewStatus"]
            if status not in STATUS_PERMITIDOS:
                raise ValueError(f"{fonte['id']}: reviewStatus inválido: {status}")
            if status == "PENDENTE" and any(
                item.get(campo) for campo in ("reviewedBy", "reviewedAt", "evidenceUrl", "reviewNote")
            ):
                raise ValueError(f"{fonte['id']}: PENDENTE não pode ter revisão")
            alvos.append(item)
        processos.append({
            "capaId": digest(fonte["id"])[:16],
            "refId": alvos[0]["refId"],
            "jurisRef": fonte["jurisRef"],
            "numeroProcesso": fonte["numeroProcesso"],
            "tribunal": fonte["tribunal"],
            "classe": fonte.get("classe"),
            "orgaoJulgador": fonte.get("orgaoJulgador"),
            "relator": fonte.get("relator"),
            "redator": fonte.get("redator"),
            "assuntos": fonte.get("assuntos") or [],
            "movimentos": fonte.get("movimentos") or [],
            "badge": fonte["badge"],
            "source": fonte["source"],
            "evidenceUrl": fonte["evidenceUrl"],
            "movementsUrl": fonte.get("movementsUrl"),
            "linkType": link_type(fonte["evidenceUrl"]),
            "checkedAt": checked_at,
            "targets": alvos,
        })

    por_tribunal: dict[str, int] = {}
    for processo in processos:
        por_tribunal[processo["tribunal"]] = por_tribunal.get(processo["tribunal"], 0) + 1
    coleta = {"datajud": {"endpoint": f"{DATAJUD}/{ALIAS}/_search",
                          "estado": "NAO_CONSULTADO",
                          "motivo": "geração determinística offline; use --rede no ciclo periódico"}}
    if com_rede:
        coleta["datajud"] = consultar_datajud(checked_at)

    return {
        "contract_version": 1,
        "decisao": decisao,
        "checkedAt": checked_at,
        "metodo": dados["metodo"],
        "regra": dados["regra"],
        "cobertura": {
            "declarada": True,
            "porTribunal": [
                {"tribunal": tribunal, "capas": total,
                 "escopo": "capas literalmente observadas nas páginas oficiais listadas"}
                for tribunal, total in sorted(por_tribunal.items())
            ],
            "semTextoDecisorio": True,
            "semTeseInferida": True,
        },
        "coleta": coleta,
        "lacunas": dados["lacunas"],
        "processes": processos,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checked-at", default=CARIMBO)
    parser.add_argument("--rede", action="store_true",
                        help="tentativa best-effort ao DataJud; falha vira lacuna explícita")
    parser.add_argument("--check", action="store_true", help="só valida a curadoria")
    args = parser.parse_args()
    dados = json.loads(CURADORIA.read_text(encoding="utf-8"))
    snapshot = montar(dados, iso_utc(args.checked_at), args.rede)
    if args.check:
        print(json.dumps({"valido": True, "processos": len(snapshot["processes"]),
                          "vinculos": sum(len(p["targets"]) for p in snapshot["processes"])},
                         ensure_ascii=False))
        return 0
    texto = json.dumps(snapshot, sort_keys=True, ensure_ascii=False, indent=2) + "\n"
    cjhttp.atomic_write(SAIDA, texto)
    print(json.dumps({
        "asset": str(SAIDA.relative_to(ROOT)), "sha256": hashlib.sha256(texto.encode()).hexdigest(),
        "processos": len(snapshot["processes"]),
        "vinculos": sum(len(p["targets"]) for p in snapshot["processes"]),
        "lacunas": len(snapshot["lacunas"]),
        "rede": args.rede,
    }, ensure_ascii=False, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
