#!/usr/bin/env python3
"""C-09: overlay versionado de revisões humanas da amostra E3.

Este arquivo é a **única** fonte de verdade dos vereditos humanos.
`docs/E3_REVISAO_AMOSTRA.md` e `docs/E3_KIT_REVISAO.md` são gerados e nunca
devem ser editados à mão: a próxima execução os reconstrói a partir do overlay.

Nenhuma decisão é inferida. Ausência de decisão significa `PENDENTE`.
"""

from __future__ import annotations

import datetime as dt
import hashlib
import json
import re
import sys
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import cjhttp  # noqa: E402

OVERLAY = ROOT / "docs/E3_REVISOES_APROVADAS.json"

VEREDITOS = {"CONFIRMED": "CONFIRMADO", "REJECTED": "REJEITADO"}
STATUS = ("PENDENTE", "CONFIRMADO", "REJEITADO")
HOSTS_OFICIAIS = ("camara.leg.br", "senado.leg.br", "senado.gov.br")
RE_ISO = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$")
CAMPOS_OBRIGATORIOS = (
    "propositionRef", "targetKey", "verdict", "evidenceUrl",
    "reviewedBy", "reviewedAt",
)


class OverlayInvalido(ValueError):
    """Overlay ausente, malformado ou inconsistente com a amostra gerada."""


def agora() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def iso_valido(valor: Any) -> bool:
    if not isinstance(valor, str) or not RE_ISO.match(valor):
        return False
    try:
        dt.datetime.strptime(valor, "%Y-%m-%dT%H:%M:%SZ")
    except ValueError:
        return False
    return True


def url_oficial(url: Any) -> bool:
    if not isinstance(url, str) or not url.startswith("https://"):
        return False
    host = (urlparse(url).hostname or "").lower()
    return any(host == permitido or host.endswith("." + permitido)
               for permitido in HOSTS_OFICIAIS)


def alvo_key(alvo: dict[str, Any]) -> str:
    """Chave estável: norma + dispositivos + método + digest da evidência.

    O digest impede que um veredito dado sobre uma evidência antiga seja
    silenciosamente reaproveitado caso o detector mude o texto detectado.
    """
    norma = str(alvo.get("normUid") or "")
    artigos = ",".join(sorted(str(item) for item in (alvo.get("articleNumbers") or [])))
    metodo = str(alvo.get("method") or "")
    evidencia = str(alvo.get("evidence") or "")
    digest = hashlib.sha256(evidencia.encode("utf-8")).hexdigest()[:10]
    return f"{norma}::{artigos or '-'}::{metodo or '-'}::{digest}"


def indice(decisoes: list[dict[str, Any]]) -> dict[tuple[str, str], dict[str, Any]]:
    resultado: dict[tuple[str, str], dict[str, Any]] = {}
    for decisao in decisoes:
        chave = (decisao["propositionRef"], decisao["targetKey"])
        if chave in resultado:
            raise OverlayInvalido(
                f"decisão duplicada: propositionRef={chave[0]!r} targetKey={chave[1]!r}")
        resultado[chave] = decisao
    return resultado


def carregar(caminho: Path = OVERLAY) -> dict[str, Any]:
    if not caminho.is_file():
        raise OverlayInvalido(f"overlay ausente: {caminho}")
    try:
        raiz = json.loads(caminho.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as erro:
        raise OverlayInvalido(f"overlay ilegível: {caminho}: {erro}") from erro
    if not isinstance(raiz, dict):
        raise OverlayInvalido("overlay deve ser um objeto JSON")
    if type(raiz.get("overlayVersion")) is not int or raiz["overlayVersion"] != 1:
        raise OverlayInvalido("overlayVersion deve ser o inteiro 1")
    meta = raiz.get("meta")
    if not isinstance(meta, dict):
        raise OverlayInvalido("meta deve ser um objeto JSON")
    if not isinstance(meta.get("reviewerName"), str):
        raise OverlayInvalido("meta.reviewerName deve ser texto (vazio antes da revisão)")
    if not iso_valido(meta.get("updatedAt")):
        raise OverlayInvalido("meta.updatedAt deve ser ISO8601 UTC (AAAA-MM-DDTHH:MM:SSZ)")
    decisoes = raiz.get("decisions")
    if not isinstance(decisoes, list):
        raise OverlayInvalido("decisions deve ser uma lista")

    for posicao, decisao in enumerate(decisoes):
        where = f"decisions[{posicao}]"
        if not isinstance(decisao, dict):
            raise OverlayInvalido(f"{where} deve ser um objeto JSON")
        faltando = [campo for campo in CAMPOS_OBRIGATORIOS
                    if not isinstance(decisao.get(campo), str) or not decisao[campo].strip()]
        if faltando:
            raise OverlayInvalido(f"{where}: campos obrigatórios ausentes: {', '.join(faltando)}")
        if decisao["verdict"] not in VEREDITOS:
            raise OverlayInvalido(
                f"{where}: verdict inválido {decisao['verdict']!r}; use CONFIRMED ou REJECTED")
        if not iso_valido(decisao["reviewedAt"]):
            raise OverlayInvalido(f"{where}: reviewedAt deve ser ISO8601 UTC")
        if not url_oficial(decisao["evidenceUrl"]):
            raise OverlayInvalido(
                f"{where}: evidenceUrl deve ser HTTPS de camara.leg.br, senado.leg.br "
                "ou senado.gov.br")
        if decisao["verdict"] == "REJECTED":
            nota = decisao.get("note")
            if not isinstance(nota, str) or not nota.strip():
                raise OverlayInvalido(f"{where}: REJECTED exige note com o motivo")
        elif "note" in decisao and not isinstance(decisao["note"], str):
            raise OverlayInvalido(f"{where}: note deve ser texto")
    indice(decisoes)
    return raiz


def salvar(raiz: dict[str, Any], caminho: Path = OVERLAY) -> None:
    """Importador: valida antes de gravar e usa escrita atômica."""
    candidato = dict(raiz)
    texto = json.dumps(candidato, ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    prova = caminho.with_suffix(caminho.suffix + ".validar")
    cjhttp.atomic_write(prova, texto)
    try:
        carregar(prova)
    finally:
        prova.unlink(missing_ok=True)
    cjhttp.atomic_write(caminho, texto)


def contagens(propostas: list[dict[str, Any]]) -> dict[str, int]:
    resultado = {status: 0 for status in STATUS}
    for proposta in propostas:
        for alvo in proposta.get("targets") or []:
            status = alvo.get("reviewStatus") or "PENDENTE"
            if status not in resultado:
                raise OverlayInvalido(f"reviewStatus inesperado no asset: {status!r}")
            resultado[status] += 1
    return resultado


def aplicar(propostas: list[dict[str, Any]], overlay: dict[str, Any]) -> dict[str, int]:
    """Aplica vereditos por (propositionRef, targetKey); nada é inferido."""
    decisoes = indice(overlay["decisions"])
    gerados: dict[tuple[str, str], dict[str, Any]] = {}
    for proposta in propostas:
        prop_ref = str(proposta.get("id") or "")
        if not prop_ref:
            raise OverlayInvalido("proposição sem id estável não pode receber veredito")
        for alvo in proposta.get("targets") or []:
            chave = (prop_ref, alvo_key(alvo))
            if chave in gerados:
                raise OverlayInvalido(
                    f"targetKey duplicado na amostra gerada: propositionRef={prop_ref!r} "
                    f"targetKey={chave[1]!r}; chaves ambíguas não recebem veredito")
            gerados[chave] = alvo
            alvo["targetKey"] = chave[1]

    inexistentes = sorted(chave for chave in decisoes if chave not in gerados)
    if inexistentes:
        detalhes = ", ".join(f"({ref}, {chave})" for ref, chave in inexistentes[:5])
        raise OverlayInvalido(
            f"overlay referencia {len(inexistentes)} alvo(s) inexistente(s) na amostra: {detalhes}")

    for chave, alvo in gerados.items():
        decisao = decisoes.get(chave)
        if decisao is None:
            alvo.update({
                "reviewStatus": "PENDENTE", "reviewedBy": "", "reviewedAt": "",
                "evidenceUrl": "", "reviewNote": "",
            })
        else:
            alvo.update({
                "reviewStatus": VEREDITOS[decisao["verdict"]],
                "reviewedBy": decisao["reviewedBy"],
                "reviewedAt": decisao["reviewedAt"],
                "evidenceUrl": decisao["evidenceUrl"],
                "reviewNote": decisao.get("note") or "",
            })
    return contagens(propostas)


def veredito_do_alvo(alvo: dict[str, Any]) -> str:
    """Texto exibido no documento gerado; decisões são preservadas literalmente."""
    status = alvo.get("reviewStatus") or "PENDENTE"
    if status == "CONFIRMADO":
        return f"CONFIRMADO por {alvo.get('reviewedBy', '')} em {alvo.get('reviewedAt', '')}"
    if status == "REJEITADO":
        return f"REJEITADO por {alvo.get('reviewedBy', '')} em {alvo.get('reviewedAt', '')}"
    return "PENDENTE — não revisado"


def main() -> int:
    overlay = carregar()
    print(json.dumps({
        "overlay": str(OVERLAY.relative_to(ROOT)),
        "overlayVersion": overlay["overlayVersion"],
        "decisoes": len(overlay["decisions"]),
        "meta": overlay["meta"],
    }, ensure_ascii=False, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
