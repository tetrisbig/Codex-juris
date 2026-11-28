#!/usr/bin/env python3
"""E1: conector da API Dados Abertos da Câmara (v2).

Contratos confirmados na própria API (2026-11-27), sem inventar campos:

* ``GET /proposicoes?ano=2025&itens=1`` -> 200, ``dados[]`` + ``links[]``;
* ``GET /proposicoes?siglaTipo=PLP&ano=2025&itens=1`` -> 200;
* ``?sigla=PLP`` -> 400 (parâmetro ``sigla`` NÃO é filtro válido nesta rota);
* ``?dataInicio=...&dataFim=...&itens=1`` -> 200; a especificação OpenAPI 3.0.1
  publicada em ``/api/v2/api-docs`` confirma que a janela é o **intervalo de
  tramitação** (padrão: 30 dias anteriores à requisição até o dia corrente),
  distinto de ``dataApresentacaoInicio``/``dataApresentacaoFim``;
* ``GET /proposicoes/{id}`` e ``GET /proposicoes/{id}/tramitacoes`` -> 200.

A API avisa que a v2 é "ainda incompleta, sujeita a mudanças": o conector é
tolerante a campos ausentes e não faz inferência sobre valores inexistentes.
Todo download passa por ``cjhttp`` (A1) e é cacheado por sha256(URL) (A2).
"""

from __future__ import annotations

import json
from typing import Any
from urllib.parse import urlencode, urlparse

from connectors import Conector, DocumentoCru, Referencia

BASE = "https://dadosabertos.camara.leg.br/api/v2"
HOST = "dadosabertos.camara.leg.br"
TIPOS_RELEVANTES = ("PLP", "PLC", "PEC", "MPV", "PL")
LIMITE_ITENS = 100

# Parâmetros confirmados como aceitos na rota de listagem.
FILTROS_CONFIRMADOS = ("ano", "siglaTipo", "dataInicio", "dataFim", "itens", "pagina")


def url_segura(url: str) -> bool:
    """Só aceita URLs oficiais da própria API; evita seguir links inventados."""
    try:
        parsed = urlparse(url)
    except ValueError:
        return False
    return (
        parsed.scheme == "https"
        and parsed.netloc == HOST
        and parsed.path.startswith("/api/v2/proposicoes")
    )


def url_lista(
    *,
    ano: int | None = None,
    sigla_tipo: str | None = None,
    desde: str | None = None,
    ate: str | None = None,
    itens: int = LIMITE_ITENS,
    pagina: int | None = None,
) -> str:
    params: list[tuple[str, str]] = []
    if sigla_tipo:
        params.append(("siglaTipo", sigla_tipo))
    if ano:
        params.append(("ano", str(ano)))
    if desde and ate:
        params.extend((("dataInicio", desde), ("dataFim", ate)))
    params.append(("itens", str(min(max(1, int(itens)), LIMITE_ITENS))))
    if pagina:
        params.append(("pagina", str(pagina)))
    return f"{BASE}/proposicoes?{urlencode(params)}"


class CamaraProposicoesConnector(Conector):
    nome = "camara-proposicoes-v2"

    def cobertura(self) -> dict:
        return {
            "fonte": "Câmara dos Deputados — Dados Abertos v2",
            "base": BASE,
            "swagger": "https://dadosabertos.camara.leg.br/swagger/api.html",
            "rotas_ativas_confirmadas": [
                f"{BASE}/proposicoes",
                f"{BASE}/proposicoes/{{id}}",
                f"{BASE}/proposicoes/{{id}}/tramitacoes",
            ],
            "filtros_confirmados": list(FILTROS_CONFIRMADOS),
            "janela_confirmada": {
                "parametros": ["dataInicio", "dataFim"],
                "semantica": "intervalo em que houve tramitação; não é data de apresentação",
                "padrao_oficial": "dataInicio = 30 dias antes; dataFim = dia da requisição",
                "referencia": f"{BASE}/api-docs (OpenAPI 3.0.1)",
            },
            "filtros_rejeitados": {
                "sigla": "HTTP 400 em /proposicoes (usar siglaTipo)",
                "ordenarPor=dataApresentacao": "HTTP 400 na combinação testada; não usar",
            },
            "aviso_oficial": "v2 ainda incompleta e sujeita a mudanças; pinning e tolerância",
            "limite_declarado": "LACUNA_EXPLICITA: sem limite numérico confirmado na fonte; "
                                "cadência do coletor limitada pelo orquestrador",
            "escopo": "proposições em curso; detalhe e tramitações só para candidatos com impacto",
            "campos_listagem_confirmados": [
                "id", "uri", "siglaTipo", "codTipo", "numero", "ano", "ementa",
                "dataApresentacao",
            ],
            "campos_detalhe_confirmados": [
                "id", "uri", "siglaTipo", "numero", "ano", "ementa", "ementaDetalhada",
                "keywords", "urlInteiroTeor", "urnFinal",
                "statusProposicao.dataHora", "statusProposicao.descricaoSituacao",
                "statusProposicao.codSituacao", "statusProposicao.descricaoTramitacao",
                "statusProposicao.url",
            ],
        }

    def atualizados_desde(self, cursor: str) -> list[Referencia]:
        """Cursor opaco: ``{"desde","ate","ano","siglaTipo","paginas"}``.

        Cada referência é uma página da listagem; ``resolver`` baixa essa URL.
        O número de páginas é limitado para respeitar a cadência da fonte.
        """
        try:
            estado = json.loads(cursor or "{}")
        except (TypeError, ValueError):
            estado = {}
        if not isinstance(estado, dict):
            estado = {}
        desde = str(estado.get("desde") or "").strip()
        ate = str(estado.get("ate") or "").strip()
        ano = estado.get("ano")
        sigla = str(estado.get("siglaTipo") or "").strip().upper() or None
        paginas = min(max(1, int(estado.get("paginas") or 1)), 5)
        if sigla and sigla not in TIPOS_RELEVANTES:
            sigla = None

        refs: list[Referencia] = []
        for pagina in range(1, paginas + 1):
            url = url_lista(
                ano=int(ano) if str(ano or "").isdigit() else None,
                sigla_tipo=sigla, desde=desde or None, ate=ate or None,
                pagina=pagina,
            )
            refs.append(Referencia(
                identificador=url, atualizado_em=ate or desde,
                meta={"pagina": pagina, "fonte": self.nome},
            ))
        return refs

    def resolver(self, referencia: str) -> DocumentoCru:
        if not url_segura(referencia):
            return DocumentoCru(
                referencia=referencia or "", bytes=b"", mime_type="", url="",
                fetched_at="", status="ERROR", erro="URL fora da API oficial da Câmara",
            )
        try:
            return self._baixar(referencia, accept="application/json")
        except Exception as exc:  # CircuitOpen inclusive
            return DocumentoCru(
                referencia=referencia, bytes=b"", mime_type="", url=referencia,
                fetched_at="", status="ERROR", erro=f"{type(exc).__name__}: {exc}",
            )

    def detalhe(self, identificador: str | int) -> DocumentoCru:
        """Usa a URI oficial devolvida pela listagem; nunca monta ID inventado."""
        uri = str(identificador or "").strip()
        if not uri.startswith(f"{BASE}/proposicoes/") or not url_segura(uri):
            return DocumentoCru(
                referencia=uri, bytes=b"", mime_type="", url="", fetched_at="",
                status="ERROR", erro="uri oficial inválida ou fora da API da Câmara",
            )
        try:
            return self._baixar(uri, accept="application/json")
        except Exception as exc:
            return DocumentoCru(
                referencia=uri, bytes=b"", mime_type="", url=uri,
                fetched_at="", status="ERROR", erro=f"{type(exc).__name__}: {exc}",
            )

    def tramitacoes(self, identificador: str | int) -> DocumentoCru:
        uri = str(identificador or "").strip()
        if not uri.startswith(f"{BASE}/proposicoes/") or not url_segura(uri):
            return DocumentoCru(
                referencia=uri, bytes=b"", mime_type="", url="", fetched_at="",
                status="ERROR", erro="uri oficial inválida ou fora da API da Câmara",
            )
        url = f"{uri}/tramitacoes"
        try:
            return self._baixar(url, accept="application/json")
        except Exception as exc:
            return DocumentoCru(
                referencia=url, bytes=b"", mime_type="", url=url,
                fetched_at="", status="ERROR", erro=f"{type(exc).__name__}: {exc}",
            )


def _json(documento: DocumentoCru) -> Any:
    if documento.status != "OK" or not documento.bytes:
        return None
    try:
        return json.loads(documento.bytes)
    except (TypeError, ValueError):
        return None


def extrair_lista(documento: DocumentoCru) -> tuple[list[dict[str, Any]], list[str]]:
    """Normaliza apenas campos confirmados; devolve (itens, URLs de paginação)."""
    payload = _json(documento)
    if not isinstance(payload, dict):
        return [], []
    dados = payload.get("dados")
    itens: list[dict[str, Any]] = []
    if isinstance(dados, list):
        for bruto in dados:
            if not isinstance(bruto, dict) or bruto.get("id") is None:
                continue
            uri = str(bruto.get("uri") or "")
            itens.append({
                "casa": "CD",
                "id": str(bruto["id"]),
                "uri": uri if url_segura(uri) else "",
                "sigla": str(bruto.get("siglaTipo") or "").upper(),
                "numero": str(bruto.get("numero") or ""),
                "ano": str(bruto.get("ano") or ""),
                "ementa": str(bruto.get("ementa") or "").strip(),
                "dataApresentacao": str(bruto.get("dataApresentacao") or ""),
            })
    links = []
    for link in payload.get("links") or []:
        href = str(link.get("href") or "") if isinstance(link, dict) else ""
        if url_segura(href):
            links.append(href)
    return itens, links


def extrair_detalhe(documento: DocumentoCru) -> dict[str, Any]:
    payload = _json(documento)
    if not isinstance(payload, dict):
        return {}
    bruto = payload.get("dados")
    if not isinstance(bruto, dict):
        return {}
    status = bruto.get("statusProposicao")
    status = status if isinstance(status, dict) else {}
    uri = str(bruto.get("uri") or documento.url or "")
    return {
        "casa": "CD",
        "id": str(bruto.get("id") or ""),
        "uri": uri if url_segura(uri) else "",
        "sigla": str(bruto.get("siglaTipo") or "").upper(),
        "numero": str(bruto.get("numero") or ""),
        "ano": str(bruto.get("ano") or ""),
        "ementa": str(bruto.get("ementa") or "").strip(),
        "ementaDetalhada": str(bruto.get("ementaDetalhada") or "").strip(),
        "keywords": str(bruto.get("keywords") or "").strip(),
        "urlInteiroTeor": str(bruto.get("urlInteiroTeor") or ""),
        "urnFinal": str(bruto.get("urnFinal") or ""),
        "situacao": str(status.get("descricaoSituacao") or "").strip(),
        "codSituacao": str(status.get("codSituacao") or ""),
        "dataSituacao": str(status.get("dataHora") or ""),
        "tramitacao": str(status.get("descricaoTramitacao") or "").strip(),
        "url": str(status.get("url") or ""),
    }


def extrair_tramitacoes(documento: DocumentoCru, limite: int = 5) -> list[dict[str, str]]:
    """Últimas movimentações confirmadas; tolerante a resposta vazia."""
    payload = _json(documento)
    dados = payload.get("dados") if isinstance(payload, dict) else None
    if not isinstance(dados, list):
        return []
    itens = []
    for bruto in dados[-limite:]:
        if not isinstance(bruto, dict):
            continue
        itens.append({
            "data": str(bruto.get("dataHora") or ""),
            "descricao": str(bruto.get("descricaoTramitacao") or "").strip(),
            "situacao": str(bruto.get("descricaoSituacao") or "").strip(),
            "url": str(bruto.get("url") or ""),
        })
    return itens
