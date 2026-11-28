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
import re
from typing import Any
from urllib.parse import urlencode, urlparse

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


# --------------------------------------------------------------------------- #
# E2: proposições — rota ATUAL (a família /materia/atualizadas está deprecada)
# --------------------------------------------------------------------------- #

PROCESSO_BASE = f"{BASE}/processo"


def url_segura_processo(url: str) -> bool:
    try:
        parsed = urlparse(url)
    except ValueError:
        return False
    return (
        parsed.scheme == "https"
        and parsed.netloc == "legis.senado.leg.br"
        and parsed.path.startswith("/dadosabertos/processo")
    )


def url_processo(
    *,
    numdias: int = 7,
    sigla: str | None = None,
    tramitando: str | None = None,
    numero: str | None = None,
    ano: str | None = None,
) -> str:
    """Parâmetros confirmados no OpenAPI 3.1 4.1.3.120; ``numdias`` <= 30."""
    params: list[tuple[str, str]] = [("numdias", str(min(max(1, int(numdias)), 30)))]
    if sigla:
        params.append(("sigla", sigla))
    if tramitando in ("S", "N"):
        params.append(("tramitando", tramitando))
    if numero:
        params.append(("numero", str(numero)))
    if ano:
        params.append(("ano", str(ano)))
    return f"{PROCESSO_BASE}?{urlencode(params)}"


class SenadoProcessoConnector(Conector):
    nome = "senado-processo"

    def cobertura(self) -> dict:
        return {
            "fonte": "Senado Federal — Dados Abertos Legislativos (processos)",
            "especificacao": "OpenAPI 3.1 / 4.1.3.120",
            "openapi": f"{BASE}/v3/api-docs",
            "rota_atual": PROCESSO_BASE,
            "detalhe": f"{PROCESSO_BASE}/{{id}}",
            "parametros_confirmados": [
                "numdias (máximo 30)", "sigla", "numero", "ano", "tramitando", "alteracao",
            ],
            "rotas_deprecadas": {
                f"{BASE}/materia/atualizadas": PROCESSO_BASE,
                f"{BASE}/materia/atualizacoes/{{codigo}}": f"{PROCESSO_BASE}/{{id}}",
            },
            "limite_declarado": "429 acima de 10 requisições/segundo",
            "escopo": "processos legislativos atualizados na janela; detalhe só para impactados",
        }

    def atualizados_desde(self, cursor: str) -> list[Referencia]:
        """Cursor opaco: ``{"numdias","sigla","tramitando","numero","ano"}``."""
        try:
            estado = json.loads(cursor or "{}")
        except (TypeError, ValueError):
            estado = {}
        if not isinstance(estado, dict):
            estado = {}
        url = url_processo(
            numdias=int(estado.get("numdias") or 7),
            sigla=str(estado.get("sigla") or "").strip() or None,
            tramitando=str(estado.get("tramitando") or "").strip() or None,
            numero=str(estado.get("numero") or "").strip() or None,
            ano=str(estado.get("ano") or "").strip() or None,
        )
        return [Referencia(identificador=url, meta={"fonte": self.nome})]

    def resolver(self, referencia: str) -> DocumentoCru:
        if not url_segura_processo(referencia):
            return DocumentoCru(
                referencia=referencia or "", bytes=b"", mime_type="", url="",
                fetched_at="", status="ERROR", erro="URL fora da API atual do Senado",
            )
        try:
            return self._baixar(referencia, accept="application/json")
        except Exception as exc:
            return DocumentoCru(
                referencia=referencia, bytes=b"", mime_type="", url=referencia,
                fetched_at="", status="ERROR", erro=f"{type(exc).__name__}: {exc}",
            )

    def detalhe(self, identificador: str | int) -> DocumentoCru:
        url = f"{PROCESSO_BASE}/{str(identificador or '').strip()}"
        if not url_segura_processo(url) or url.rstrip("/") == PROCESSO_BASE:
            return DocumentoCru(
                referencia=str(identificador or ""), bytes=b"", mime_type="", url="",
                fetched_at="", status="ERROR", erro="id de processo inválido",
            )
        try:
            return self._baixar(url, accept="application/json")
        except Exception as exc:
            return DocumentoCru(
                referencia=str(identificador), bytes=b"", mime_type="", url=url,
                fetched_at="", status="ERROR", erro=f"{type(exc).__name__}: {exc}",
            )


_IDENTIFICACAO_REGEX = re.compile(
    r"^\s*([A-Za-zÇÇÃÕÉÊÁÍÓÚ]+)\s+(\d{1,5})\s*/\s*((?:19|20)\d{2})\s*$"
)


def campos_identificacao(texto: str) -> tuple[str, str, str]:
    """Extrai sigla/número/ano da própria `identificacao` oficial, quando presente."""
    encontrado = _IDENTIFICACAO_REGEX.match(str(texto or ""))
    if not encontrado:
        return "", "", ""
    return (
        encontrado.group(1).upper(),
        encontrado.group(2).lstrip("0") or "0",
        encontrado.group(3),
    )


def extrair_processos(documento: DocumentoCru) -> list[dict[str, Any]]:
    """Lista `/processo`: campos observados na resposta oficial, sem inferência."""
    if documento.status != "OK" or not documento.bytes:
        return []
    try:
        payload = json.loads(documento.bytes)
    except (TypeError, ValueError):
        return []
    if not isinstance(payload, list):
        return []
    itens = []
    for bruto in payload:
        if not isinstance(bruto, dict) or bruto.get("id") is None:
            continue
        identificacao = str(bruto.get("identificacao") or "").strip()
        sigla_ident, numero_ident, ano_ident = campos_identificacao(identificacao)
        itens.append({
            "casa": "SF",
            "id": str(bruto["id"]),
            "codigoMateria": str(bruto.get("codigoMateria") or ""),
            "identificacao": identificacao,
            "sigla": str(bruto.get("sigla") or "").upper() or sigla_ident,
            "numero": str(bruto.get("numero") or "") or numero_ident,
            "ano": str(bruto.get("ano") or "") or ano_ident,
            "ementa": str(bruto.get("ementa") or "").strip(),
            "situacao": str(bruto.get("situacaoAtual") or "").strip(),
            "dataSituacao": str(bruto.get("dataSituacaoAtual") or ""),
            "dataAtualizacao": str(bruto.get("dataUltimaAtualizacao") or ""),
            "tramitando": str(bruto.get("tramitando") or "").strip(),
            "url": str(bruto.get("urlDocumento") or ""),
        })
    return itens


def extrair_processo(documento: DocumentoCru, limite: int = 5) -> dict[str, Any]:
    """Detalhe `/processo/{id}`: situação e informes legítimos, sem texto inventado."""
    if documento.status != "OK" or not documento.bytes:
        return {}
    try:
        bruto = json.loads(documento.bytes)
    except (TypeError, ValueError):
        return {}
    if not isinstance(bruto, dict):
        return {}
    conteudo = bruto.get("conteudo") if isinstance(bruto.get("conteudo"), dict) else {}
    documento_oficial = bruto.get("documento") if isinstance(bruto.get("documento"), dict) else {}
    url = str(documento_oficial.get("url") or "")
    informes = bruto.get("informesLegislativos")
    tramitacoes = []
    if isinstance(informes, list):
        for informe in informes[-limite:]:
            if not isinstance(informe, dict):
                continue
            tramitacoes.append({
                "data": str(informe.get("data") or ""),
                "descricao": str(informe.get("descricao") or "").strip(),
                "situacao": str(informe.get("siglaSituacaoIniciada") or ""),
                "url": "",
            })
    return {
        "casa": "SF",
        "id": str(bruto.get("id") or ""),
        "codigoMateria": str(bruto.get("codigoMateria") or ""),
        "identificacao": str(bruto.get("identificacao") or ""),
        "sigla": str(bruto.get("sigla") or "").upper(),
        "numero": str(bruto.get("numero") or ""),
        "ano": str(bruto.get("ano") or ""),
        "ementa": str(conteudo.get("ementa") or "").strip(),
        "explicacaoEmenta": str(conteudo.get("explicacaoEmenta") or "").strip(),
        "situacao": str(bruto.get("situacaoAtual") or "").strip(),
        "dataSituacao": str(bruto.get("dataSituacaoAtual") or ""),
        "dataAtualizacao": str(bruto.get("dthUltimaAtualizacao") or ""),
        "tramitando": str(bruto.get("tramitando") or "").strip(),
        "url": url if url_segura_processo(url) or url.startswith("https://legis.senado.gov.br/") else "",
        "tramitacoes": tramitacoes,
    }
