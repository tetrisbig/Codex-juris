#!/usr/bin/env python3
"""Conector oficial da API de Dados Abertos do Senado (Fase C / C3).

Rotas e limites confirmados na especificação OpenAPI 3.1 `4.1.3.120`,
obtida pelo `configUrl` publicado na própria Swagger UI:
  https://legis.senado.leg.br/dadosabertos/api-docs/swagger-ui/index.html
  -> https://legis.senado.leg.br/dadosabertos/v3/api-docs

Nenhuma rota `(DEPRECATED)` da família `/materia/...` é usada aqui.
"""

from __future__ import annotations

import json
from typing import Any

from connectors import Conector, DocumentoCru, Referencia

BASE = "https://legis.senado.leg.br/dadosabertos"


class SenadoLegislacaoConnector(Conector):
    nome = "senado-legis"

    def cobertura(self) -> dict:
        return {
            "fonte": "Senado Federal — Dados Abertos Legislativos",
            "especificacao": "OpenAPI 3.1 / 4.1.3.120",
            "swagger_ui": f"{BASE}/api-docs/swagger-ui/index.html",
            "openapi": f"{BASE}/v3/api-docs",
            "rotas_ativas": [
                f"{BASE}/legislacao/lista",
                f"{BASE}/legislacao/urn",
                f"{BASE}/legislacao/{{codigo}}",
                f"{BASE}/legislacao/{{tipo}}/{{numdata}}/{{anoseq}}",
                f"{BASE}/legislacao/tiposVide",
            ],
            "rotas_deprecadas": {
                f"{BASE}/materia/atualizadas": f"{BASE}/processo",
                f"{BASE}/materia/atualizacoes/{{codigo}}": f"{BASE}/processo/{{id}}",
            },
            "limite_declarado": "429 acima de 10 requisições/segundo",
            "escopo": "normas federais e declarações (vides) oficiais",
        }

    def atualizados_desde(self, cursor: str) -> list[Referencia]:
        """Cursor opaco: ``{"desde": "AAAA-MM-DD"}`` (máximo 30 dias).

        A alimentação incremental de proposições pertence à Fase E; aqui o
        conector apenas expõe o contrato sem inventar campos da resposta.
        """
        try:
            estado = json.loads(cursor or "{}")
            desde = str(estado.get("desde") or "")
        except (TypeError, ValueError):
            desde = ""
        return [Referencia(identificador=desde, atualizado_em=desde,
                           meta={"cursor": "opaco", "escopo": "Fase E"})] if desde else []

    def resolver(self, referencia: str) -> DocumentoCru:
        """Baixa o detalhe oficial de uma norma pelo código do Senado."""
        codigo = str(referencia or "").strip()
        if not codigo or not codigo.isdigit():
            return DocumentoCru(
                referencia=referencia or "", bytes=b"", mime_type="", url="",
                fetched_at="", status="ERROR", erro="codigo do Senado invalido",
            )
        url = f"{BASE}/legislacao/{codigo}.json"
        try:
            return self._baixar(url, accept="application/json")
        except Exception as exc:  # CircuitOpen inclusive: nunca vaza para o orquestrador
            return DocumentoCru(
                referencia=codigo, bytes=b"", mime_type="", url=url,
                fetched_at="", status="ERROR", erro=f"{type(exc).__name__}: {exc}",
            )


def tipos_declaracao(documento: DocumentoCru) -> dict[str, dict[str, Any]]:
    """Indexa `tiposVide` pelo código oficial; vazio se a fonte falhou."""
    if documento.status != "OK" or not documento.bytes:
        return {}
    try:
        payload = json.loads(documento.bytes)
    except (ValueError, TypeError):
        return {}
    raiz = payload.get("ListaTiposDeclaracao") or {}
    tipos = ((raiz.get("TiposDeclaracao") or {}).get("TipoDeclaracao") or [])
    if isinstance(tipos, dict):
        tipos = [tipos]
    return {str(t.get("Codigo")): t for t in tipos if isinstance(t, dict) and t.get("Codigo")}


def extrair_vides(documento: DocumentoCru) -> list[dict[str, Any]]:
    """Converte `vides.vide[]` do detalhe oficial em arestas auditáveis."""
    if documento.status != "OK" or not documento.bytes:
        return []
    try:
        payload = json.loads(documento.bytes)
    except (ValueError, TypeError):
        return []
    docs = ((payload.get("DetalheDocumento") or {}).get("documentos") or {}).get("documento") or []
    if isinstance(docs, dict):
        docs = [docs]
    edges: list[dict[str, Any]] = []
    for doc in docs:
        vides = (doc.get("vides") or {}).get("vide") or []
        if isinstance(vides, dict):
            vides = [vides]
        for vide in vides:
            itens = ((vide.get("itens") or {}).get("item") or [])
            if isinstance(itens, dict):
                itens = [itens]
            edges.append({
                "codigo": str(vide.get("codnormaposterior") or ""),
                "normaPosterior": (vide.get("nomeNormaPosterior") or "").strip(),
                "comentario": (vide.get("comentario") or "").strip(),
                "dataAssinatura": vide.get("datAssinatura") or "",
                "dataPublicacao": vide.get("datapub") or "",
                "urlPubOficial": vide.get("urlPubOficial") or "",
                "itens": [
                    {
                        "dispositivo": (item.get("dispositivo") or "").strip(),
                        "comentario": (item.get("comentario") or "").strip(),
                    }
                    for item in itens if isinstance(item, dict)
                ],
            })
    return edges
