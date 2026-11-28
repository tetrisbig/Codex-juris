#!/usr/bin/env python3
"""Parser do Diário Oficial da União (XML do INLABS/Imprensa Nacional).

Formato confirmado em payload real (fixture ``dou_article_do1.xml``)::

    <xml><article id="..." pubName="DO1" artType="Portaria" pubDate="26/06/2026"
                  artCategory="..." idMateria="..." numberPage="19"
                  pdfPage="http://pesquisa.in.gov.br/...">
      <body>
        <Identifica><![CDATA[...]]></Identifica>
        <Data><![CDATA[...]]></Data>
        <Ementa><![CDATA[...]]></Ementa>
        <Texto><![CDATA[<p>...</p>]]></Texto>
      </body>
    </article></xml>

O módulo só extrai o que está escrito. Não decide vigência, não associa
dispositivo e não promove redação: devolve trechos com offset para auditoria.
Quando um padrão não é reconhecido, o resultado é vazio/``DESCONHECIDA`` —
lacuna explícita, nunca inferência.
"""

from __future__ import annotations

import html as html_lib
import io
import re
import zipfile
from dataclasses import dataclass, field
from typing import Any
from xml.etree import ElementTree as ET


# --------------------------------------------------------------------------- #
# Texto e XML
# --------------------------------------------------------------------------- #

def limpar_bom(data: bytes) -> bytes:
    return data[3:] if data.startswith(b"\xef\xbb\xbf") else data


def html_para_texto(markup: str) -> str:
    """Converte o HTML interno do DOU em texto com quebras de parágrafo.

    O XML do DOU guarda HTML dentro de CDATA. Preservar as quebras é essencial
    para não colar o fim de um artigo no início do seguinte.
    """
    if not markup:
        return ""
    value = re.sub(r"(?i)<\s*br\s*/?\s*>", "\n", markup)
    value = re.sub(r"(?i)</\s*(p|div|tr|li|h[1-6])\s*>", "\n", value)
    value = re.sub(r"(?i)<\s*(p|div|tr|li|h[1-6])(\s[^>]*)?>", "\n", value)
    value = re.sub(r"<[^>]+>", " ", value)
    value = html_lib.unescape(value)
    linhas = [" ".join(linha.split()) for linha in value.splitlines()]
    return "\n".join(linha for linha in linhas if linha)


def normalizar_texto(texto: str) -> str:
    """Normaliza espaços mantendo parágrafos e offsets estáveis."""
    linhas = [" ".join(linha.split()) for linha in (texto or "").splitlines()]
    return "\n".join(linha for linha in linhas if linha)


@dataclass
class MateriaDOU:
    id: str
    id_materia: str
    secao: str
    tipo: str
    data_publicacao: str          # dd/mm/aaaa, como publicado
    orgao: str
    edicao: str
    pagina: str
    pdf_page: str
    identifica: str
    ementa: str
    texto_html: str
    texto: str
    erros: list[str] = field(default_factory=list)

    def resumo(self) -> dict[str, Any]:
        return {
            "id": self.id, "idMateria": self.id_materia, "secao": self.secao,
            "tipo": self.tipo, "dataPublicacao": self.data_publicacao,
            "orgao": self.orgao, "edicao": self.edicao, "pagina": self.pagina,
            "pdfPage": self.pdf_page, "identifica": self.identifica,
            "ementa": self.ementa,
        }


def parse_article(data: bytes) -> MateriaDOU | None:
    """Interpreta um ``<article>`` do DOU; ``None`` se o XML não for válido."""
    try:
        root = ET.fromstring(limpar_bom(data))
    except ET.ParseError:
        return None
    article = root if root.tag == "article" else root.find("article")
    if article is None:
        return None

    def attr(nome: str) -> str:
        return (article.attrib.get(nome) or "").strip()

    def campo(nome: str) -> str:
        node = article.find(f"body/{nome}")
        if node is None:
            return ""
        return (node.text or "").strip()

    texto_html = campo("Texto")
    return MateriaDOU(
        id=attr("id"),
        id_materia=attr("idMateria"),
        secao=attr("pubName"),
        tipo=attr("artType"),
        data_publicacao=attr("pubDate"),
        orgao=attr("artCategory"),
        edicao=attr("editionNumber"),
        pagina=attr("numberPage"),
        pdf_page=attr("pdfPage").replace("&amp;", "&"),
        identifica=campo("Identifica"),
        ementa=campo("Ementa"),
        texto_html=texto_html,
        texto=normalizar_texto(html_para_texto(texto_html)),
    )


def parse_zip(data: bytes) -> tuple[list[MateriaDOU], list[dict[str, str]]]:
    """Interpreta um ZIP de edição do DOU.

    Retorna ``(materias, erros)``. Um XML inválido não derruba a edição: entra
    em ``erros`` com o nome do arquivo, para o relatório de cobertura.
    """
    materias: list[MateriaDOU] = []
    erros: list[dict[str, str]] = []
    try:
        archive = zipfile.ZipFile(io.BytesIO(data))
    except (zipfile.BadZipFile, OSError) as exc:
        return [], [{"arquivo": "", "erro": f"zip inválido: {exc}"}]

    for nome in archive.namelist():
        if not nome.lower().endswith(".xml"):
            continue
        try:
            payload = archive.read(nome)
        except (KeyError, OSError, zipfile.BadZipFile) as exc:
            erros.append({"arquivo": nome, "erro": f"leitura: {exc}"})
            continue
        materia = parse_article(payload)
        if materia is None:
            erros.append({"arquivo": nome, "erro": "XML fora do formato DOU"})
            continue
        materias.append(materia)
    return materias, erros


# --------------------------------------------------------------------------- #
# Identificação da norma tratada
# --------------------------------------------------------------------------- #

TIPOS_NORMA = (
    "Lei Complementar", "Lei Delegada", "Lei", "Decreto-Lei", "Decreto",
    "Medida Provisória", "Emenda Constitucional",
)

_NORMA_RE = re.compile(
    r"\b(Lei\s+Complementar|Lei\s+Delegada|Lei|Decreto-Lei|Decreto|"
    r"Medida\s+Provisória|Emenda\s+Constitucional)\s*"
    r"n[º°o]?\.?\s*([\d.]+)\s*(?:,\s*de\s*|\s+de\s+)"
    r"(\d{1,2})\s+de\s+([a-zçãéêíóôú]+)\s+de\s+(\d{4})",
    re.I,
)

MESES = {
    "janeiro": 1, "fevereiro": 2, "março": 3, "marco": 3, "abril": 4,
    "maio": 5, "junho": 6, "julho": 7, "agosto": 8, "setembro": 9,
    "outubro": 10, "novembro": 11, "dezembro": 12,
}


def norma_tratada(ementa: str, texto: str = "") -> dict[str, Any] | None:
    """Norma citada de forma completa (tipo + número + data) no ato.

    Só devolve quando há **uma única** norma distinta citada com data
    completa. Se o ato cita várias (caso comum em consolidações), devolve
    ``None`` com ``motivo`` — o chamador deve tratar como ambíguo, nunca
    escolher a primeira.
    """
    corpo = f"{ementa or ''}\n{texto or ''}"
    achados: list[dict[str, Any]] = []
    vistos: set[tuple[str, str, str]] = set()
    for match in _NORMA_RE.finditer(corpo):
        tipo = " ".join(match.group(1).split()).title()
        tipo = tipo.replace("Decreto-Lei", "Decreto-Lei").replace("Medida Provisória", "Medida Provisória")
        numero = match.group(2).replace(".", "")
        mes = MESES.get(match.group(4).lower())
        ano = match.group(5)
        chave = (tipo, numero, ano)
        if chave in vistos:
            continue
        vistos.add(chave)
        achados.append({
            "tipo": tipo, "numero": numero, "ano": ano,
            "data": f"{ano}-{mes:02d}-{int(match.group(3)):02d}" if mes else None,
            "trecho": match.group(0), "offset": match.start(),
        })
    if len(achados) == 1:
        return achados[0]
    if not achados:
        return None
    return {"ambiguo": True, "motivo": "multiplas_normas_citadas", "candidatos": achados}


# --------------------------------------------------------------------------- #
# Citação do dispositivo alterado
# --------------------------------------------------------------------------- #

_CITACAO_RE = re.compile(
    r"\bart(?:igo)?\.?\s*(\d+[\wº°\-]*)\s*"
    r"(?:,?\s*(§\s*\d+[º°]?|par[áa]grafo\s+[úu]nico|inciso\s+[IVXLCDM]+|"
    r"al[íi]nea\s+[a-z]|item\s+\d+))?\s*"
    r"(?:do|da|de)\s+"
    r"(Lei\s+Complementar|Lei|Decreto-Lei|Decreto|Medida\s+Provisória|"
    r"Emenda\s+Constitucional)\s*n[º°o]?\.?\s*([\d.]+)",
    re.I,
)


def extrair_citacao(texto: str) -> list[dict[str, Any]]:
    """Dispositivos citados no corpo do ato, com trecho e offset."""
    saida = []
    for match in _CITACAO_RE.finditer(texto or ""):
        saida.append({
            "artigo": match.group(1).rstrip("."),
            "subdivisao": (match.group(2) or "").strip() or None,
            "normaTipo": " ".join(match.group(3).split()),
            "normaNumero": match.group(4).replace(".", ""),
            "trecho": match.group(0),
            "offset": match.start(),
        })
    return saida


# --------------------------------------------------------------------------- #
# Revogações
# --------------------------------------------------------------------------- #

_REVOGA_SE = re.compile(r"\bRevoga(?:-se|m-se)\b", re.I)
_REVOGA_FICA = re.compile(r"\b(?:Fica|Ficam)\s+revogad[oa]s?\b", re.I)
_REVOGA_PARENTETICO = re.compile(r"\(\s*Revogad[oa]s?\b[^)]*\)", re.I)
_ABREVIACOES = {"art", "arts", "n", "no", "nº", "sr", "sra", "dr", "dra",
                "etc", "cf", "p", "pp", "inc", "al", "par", "§"}


def _frase(texto: str, inicio: int, limite: int = 400) -> str:
    """Trecho auditável a partir do match, sem invadir o artigo seguinte."""
    fim = min(len(texto), inicio + limite)
    i = inicio
    while i < fim:
        char = texto[i]
        if char == "\n":
            break
        if char == ".":
            antes = texto[max(0, i - 12):i].strip().lower()
            palavra = re.split(r"\s+", antes)[-1] if antes else ""
            depois = texto[i + 1:i + 3]
            if palavra not in _ABREVIACOES and re.match(r"\s+[A-ZÁÉÍÓÚÂÊÔÃÕÇ]", depois):
                break
        i += 1
    return texto[inicio:i].strip()


def extrair_revogacoes(texto: str) -> list[dict[str, Any]]:
    """Cláusulas de revogação, classificadas e com offset.

    ``ruido=True`` marca o uso de "revogada" como anotação de redação
    (ex.: ``(Revogado pela Lei X)``), que **não** é cláusula revogatória do
    ato analisado. O chamador nunca deve usar ruído como prova.
    """
    texto = texto or ""
    saida: list[dict[str, Any]] = []
    vistos: set[int] = set()

    for match in _REVOGA_PARENTETICO.finditer(texto):
        saida.append({
            "tipo": "ANOTACAO", "escopo": "RUIDO", "ruido": True,
            "trecho": match.group(0), "offset": match.start(),
            "contemVeto": False,
        })
        vistos.add(match.start())

    for padrao, tipo in ((_REVOGA_SE, "REVOGA_SE"), (_REVOGA_FICA, "FICA_REVOGADO")):
        for match in padrao.finditer(texto):
            if any(abs(match.start() - usado) < 40 for usado in vistos):
                continue
            trecho = _frase(texto, match.start())
            baixo = trecho.lower()
            if "disposições em contrário" in baixo or "disposicoes em contrario" in baixo:
                escopo = "DISPOSICOES_CONTRARIAS"
            elif re.match(r"revoga(?:-se|m-se)\s*:", baixo):
                escopo = "LISTA"
            elif re.search(r"\bart(?:igo)?s?\.?\s*\d", baixo) or re.search(r"\binciso\b|\b§", baixo):
                escopo = "DISPOSITIVO"
            else:
                escopo = "NAO_CLASSIFICADO"
            saida.append({
                "tipo": tipo, "escopo": escopo, "ruido": False,
                "trecho": trecho, "offset": match.start(),
                "contemVeto": "vetado" in baixo,
            })
            vistos.add(match.start())
    saida.sort(key=lambda item: item["offset"])
    return saida


# --------------------------------------------------------------------------- #
# Vigência
# --------------------------------------------------------------------------- #

_UNIDADES = {
    "zero": 0, "um": 1, "uma": 1, "dois": 2, "duas": 2, "três": 3, "tres": 3,
    "quatro": 4, "cinco": 5, "seis": 6, "sete": 7, "oito": 8, "nove": 9,
    "dez": 10, "onze": 11, "doze": 12, "treze": 13, "quatorze": 14,
    "catorze": 14, "quinze": 15, "dezesseis": 16, "dezessete": 17,
    "dezoito": 18, "dezenove": 19,
}
_DEZENAS = {
    "vinte": 20, "trinta": 30, "quarenta": 40, "cinquenta": 50, "sessenta": 60,
    "setenta": 70, "oitenta": 80, "noventa": 90,
}
_CENTENAS = {
    "cem": 100, "cento": 100, "duzentos": 200, "duzentas": 200,
    "trezentos": 300, "trezentas": 300, "quatrocentos": 400, "quatrocentas": 400,
    "quinhentos": 500, "quinhentas": 500, "seiscentos": 600, "seiscentas": 600,
    "setecentos": 700, "setecentas": 700, "oitocentos": 800, "oitocentas": 800,
    "novecentos": 900, "novecentas": 900,
}


def numero_extenso(expressao: str) -> int | None:
    """Converte "cento e cinquenta" / "quarenta e cinco" em inteiro.

    Retorna ``None`` quando a expressão não é um número por extenso conhecido.
    """
    palavras = [p for p in re.split(r"[\s\-]+", (expressao or "").lower()) if p and p != "e"]
    if not palavras:
        return None
    total = 0
    encontrado = False
    for palavra in palavras:
        if palavra.isdigit():
            total += int(palavra)
            encontrado = True
        elif palavra in _CENTENAS:
            total += _CENTENAS[palavra]
            encontrado = True
        elif palavra in _DEZENAS:
            total += _DEZENAS[palavra]
            encontrado = True
        elif palavra in _UNIDADES:
            total += _UNIDADES[palavra]
            encontrado = True
        else:
            return None
    return total if encontrado else None


_VIGOR_RE = re.compile(
    r"(entra(?:rá)?|passa(?:rá)? a|começa(?:rá)? a)\s+(?:em\s+)?vigor"
    r"(?P<meio>[^.;\n]{0,90})",
    re.I,
)
_PRAZO_RE = re.compile(
    r"(?:após\s+decorridos?|no\s+prazo\s+de|dentro\s+de|vigor\s+em)\s+"
    r"(?P<num>[\w\s\-]+?)\s+(?P<unidade>dias?|meses|mês|anos?)\b",
    re.I,
)
_DATA_RE = re.compile(r"(\d{1,2})/(\d{1,2})/(\d{4})")
_DATA_ISO_RE = re.compile(r"(\d{4})-(\d{2})-(\d{2})")


def extrair_vigencia(texto: str) -> dict[str, Any]:
    """Cláusula de vigência/efeitos do próprio ato.

    Devolve ``tipo`` = ``IMEDIATA`` | ``PRAZO_DIAS`` | ``PRAZO_MESES`` |
    ``PRAZO_ANOS`` | ``DATA_EXPRESSA`` | ``DESCONHECIDA``. Não aplica a LINDB:
    essa é a Fase D (``CALCULATED_LC95_LINDB``), com rationale próprio.
    """
    texto = texto or ""
    clausulas: list[dict[str, Any]] = []

    for match in _VIGOR_RE.finditer(texto):
        trecho = _frase(texto, match.start(), 240)
        baixo = trecho.lower()
        item: dict[str, Any] = {
            "tipo": "DESCONHECIDA", "trecho": trecho, "offset": match.start(),
            "dias": None, "data": None,
        }
        if "data de sua publicação" in baixo or "data da sua publicação" in baixo \
                or "data de sua publicacao" in baixo:
            item["tipo"] = "IMEDIATA"
        else:
            prazo = _PRAZO_RE.search(baixo)
            if prazo:
                numero = numero_extenso(prazo.group("num"))
                unidade = prazo.group("unidade").lower()
                if numero is not None:
                    if unidade.startswith("dia"):
                        item["tipo"], item["dias"] = "PRAZO_DIAS", numero
                    elif unidade.startswith("mes") or unidade.startswith("mês"):
                        item["tipo"], item["dias"] = "PRAZO_MESES", numero * 30
                    else:
                        item["tipo"], item["dias"] = "PRAZO_ANOS", numero * 365
            data = _DATA_RE.search(trecho)
            if item["tipo"] == "DESCONHECIDA" and data:
                item["tipo"] = "DATA_EXPRESSA"
                item["data"] = f"{data.group(3)}-{data.group(2).zfill(2)}-{data.group(1).zfill(2)}"
            iso = _DATA_ISO_RE.search(trecho)
            if item["tipo"] == "DESCONHECIDA" and iso:
                item["tipo"] = "DATA_EXPRESSA"
                item["data"] = iso.group(0)
        clausulas.append(item)

    for match in re.finditer(r"produz(?:indo|irá)?\s+efeitos", texto, re.I):
        trecho = _frase(texto, match.start(), 240)
        data = _DATA_RE.search(trecho)
        iso = _DATA_ISO_RE.search(trecho)
        clausulas.append({
            "tipo": "EFEITOS", "trecho": trecho, "offset": match.start(),
            "dias": None,
            "data": (f"{data.group(3)}-{data.group(2).zfill(2)}-{data.group(1).zfill(2)}"
                     if data else (iso.group(0) if iso else None)),
        })

    if not clausulas:
        return {"tipo": "DESCONHECIDA", "trecho": "", "offset": None,
                "dias": None, "data": None, "clausulas": []}
    clausulas.sort(key=lambda item: item["offset"])
    principal = next((c for c in clausulas if c["tipo"] != "EFEITOS"), clausulas[0])
    return {**principal, "clausulas": clausulas}
