#!/usr/bin/env python3
"""E3: detector conservador de impacto proposição ↔ norma do catálogo.

Regra de ouro: melhor perder uma menção do que exibir uma relação falsa.
Só aceita uma relação quando a ementa traz:

1. referência nominal inequívoca a uma norma do catálogo (nome canônico), ou
2. ``<tipo> nº <número>[, de <ano>]`` com tipo e número presentes no catálogo
   (quando o ano vem junto, ele precisa conferir).

Se a ementa apontar para **duas ou mais normas do catálogo**, o item é
descartado como ambíguo — nunca é escolhida uma delas ao acaso. O dispositivo
só é preenchido quando há exatamente uma norma e até quatro artigos explícitos.
Todo aceite guarda o trecho exato usado como evidência.
"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any

import fetch_redacoes as fr

TIPO_PADRAO = {
    "lei": "LEI",
    "lei complementar": "LCP",
    "lei delegada": "LD",
    "decreto-lei": "DL",
    "decreto lei": "DL",
    "medida provisória": "MPV",
    "medida provisoria": "MPV",
}

NUMERO_REGEX = re.compile(
    r"\b(lei\s+complementar|lei\s+delegada|decreto[\s-]lei|medida\s+provis(?:o|ó)ria|lei)"
    r"\s*(?:n[ºo°.]?\s*)?(\d{1,3}(?:\.\d{3})+|\d{1,5})"
    r"(?:\s*,\s*de\s+(?:\d{1,2}\s+de\s+\w+\s+de\s+)?((?:19|20)\d{2}))?",
    re.IGNORECASE,
)
_NUM_ART = r"\d{1,4}(?:\.\d{3})*(?:-[A-Za-z0-9]?)?"
ARTIGO_REGEX = re.compile(
    rf"\barts?\.?\s*((?:{_NUM_ART}\s*[º°]?)(?:\s*(?:,|e)\s*{_NUM_ART}\s*[º°]?)*)",
    re.IGNORECASE,
)
NUM_ART_REGEX = re.compile(rf"{_NUM_ART}\s*[º°]?", re.IGNORECASE)

ALIASES_EXTRA = {
    "consolidação das leis do trabalho - clt": ["Consolidação das Leis do Trabalho", "CLT"],
    "constituição da república federativa do Brasil de 1988": [
        "Constituição Federal", "Constituição da República Federativa do Brasil",
    ],
    "estatuto da criança e do adolescente": ["Estatuto da Criança e do Adolescente", "ECA"],
}


def normalizar(texto: str) -> str:
    return re.sub(r"\s+", " ", str(texto or "").replace("\u00a0", " ")).strip()


def numero_limpo(valor: str) -> str:
    return str(valor or "").replace(".", "").lstrip("0") or "0"


def contem_frase(texto: str, frase: str) -> bool:
    padrao = r"(?<!\w)" + re.escape(frase) + r"(?!\w)"
    return re.search(padrao, texto, re.IGNORECASE) is not None


def carregar_catalogo(raiz_assets: Path) -> list[dict[str, Any]]:
    """Lê o frontmatter real dos assets; nenhuma norma é assumida de antemão."""
    catalogo: list[dict[str, Any]] = []
    for caminho in sorted((raiz_assets / "laws").glob("*.md")):
        meta, _ = fr.parse_markdown(caminho)
        uid = str(meta.get("identifier") or "").strip()
        if not uid:
            continue
        titulo = normalizar(meta.get("title") or "")
        identificador = uid.lower()
        tipo_re = re.search(r"federal:([^:]+):", identificador)
        tipo_urn = tipo_re.group(1) if tipo_re else ""
        ano_urn = re.search(r":((?:19|20)\d{2})-\d{2}-\d{2};(\d+)$", identificador)
        tipo = str(meta.get("senado_tipo") or "").strip().upper()
        numero = str(meta.get("senado_numero") or "").strip()
        ano = str(meta.get("senado_ano") or "").strip()
        if not tipo and tipo_urn:
            tipo = {
                "lei": "LEI", "lei_complementar": "LCP", "decreto.lei": "DL",
                "decreto-lei": "DL", "medida.provisoria": "MPV",
                "constituicao": "CF", "decreto": "DL",
            }.get(tipo_urn, "")
        if not numero and ano_urn:
            numero = numero_limpo(ano_urn.group(2))
        if not ano and ano_urn:
            ano = ano_urn.group(1)
        aliases = []
        if titulo and not re.match(r"^(lei|decreto[- ]lei)\b", titulo, re.IGNORECASE):
            aliases.append(titulo)
        for alias in ALIASES_EXTRA.get(titulo.lower(), []):
            if alias not in aliases:
                aliases.append(alias)
        catalogo.append({
            "uid": uid, "title": titulo, "tipo": tipo,
            "numero": numero_limpo(numero), "ano": str(ano),
            "aliases": sorted(set(aliases), key=len, reverse=True),
            "file": caminho.name,
        })
    return catalogo


def _categorias(catalogo: list[dict[str, Any]]) -> dict[str, list[dict[str, Any]]]:
    indice: dict[str, list[dict[str, Any]]] = {}
    for norma in catalogo:
        for chave in (norma.get("tipo", ""), f"{norma.get('tipo', '')}|{norma.get('numero', '')}"):
            indice.setdefault(chave, []).append(norma)
    return indice


def detectar(texto: str, catalogo: list[dict[str, Any]]) -> dict[str, Any]:
    """Avalia uma ementa. Nunca lança; devolve aceites, ambiguidades e motivo."""
    limpo = normalizar(texto)
    if not limpo:
        return {"aceitos": [], "descartados": [], "motivo": "EMENTA_VAZIA"}
    indice = _categorias(catalogo)
    encontrados: dict[str, dict[str, Any]] = {}

    for match in NUMERO_REGEX.finditer(limpo):
        tipo = TIPO_PADRAO.get(normalizar(match.group(1)).lower())
        numero = numero_limpo(match.group(2))
        ano = match.group(3) or ""
        candidatos = [
            norma for norma in indice.get(f"{tipo}|{numero}", [])
            if not ano or not norma.get("ano") or norma["ano"] == ano
        ]
        if len(candidatos) != 1:
            continue
        norma = candidatos[0]
        anterior = encontrados.get(norma["uid"])
        evidencia = match.group(0).strip()
        if anterior is None or len(evidencia) > len(anterior["evidence"]):
            encontrados[norma["uid"]] = {
                "normUid": norma["uid"], "method": "NUMERO_TIPO_ANO" if ano else "NUMERO_TIPO",
                "evidence": evidencia, "confidence": "alta" if ano else "media",
            }

    for norma in catalogo:
        for alias in norma.get("aliases", []):
            if contem_frase(limpo, alias):
                anterior = encontrados.get(norma["uid"])
                if anterior is None or len(alias) > len(anterior["evidence"]):
                    encontrados[norma["uid"]] = {
                        "normUid": norma["uid"], "method": "NOME_CANONICO",
                        "evidence": alias, "confidence": "alta",
                    }

    if not encontrados:
        return {"aceitos": [], "descartados": [], "motivo": "SEM_REFERENCIA_AO_CATALOGO"}
    if len(encontrados) > 1:
        return {
            "aceitos": [],
            "descartados": list(encontrados.values()),
            "motivo": "AMBIGUO_MULTIPLAS_NORMAS",
        }

    unico = next(iter(encontrados.values()))
    numeros: list[str] = []
    for artigo in ARTIGO_REGEX.finditer(limpo):
        for pedaco in NUM_ART_REGEX.finditer(artigo.group(1)):
            valor = re.sub(r"[^0-9A-Za-z]", "", pedaco.group(0)).lstrip("0") or "0"
            if valor not in numeros:
                numeros.append(valor)
    if len(numeros) > 4:
        numeros = []
    unico["articleNumbers"] = numeros
    return {"aceitos": [unico], "descartados": [], "motivo": "ACEITO"}
