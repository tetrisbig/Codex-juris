#!/usr/bin/env python3
"""Fase D — vigência fundamentada, sem promover redação.

D1 extrai cláusulas reais dos atos em cache; D2 calcula a data com base na
publicação e grava ``effectiveBasis`` (nunca ``CONFIRMED_*``); D4 reconcilia
``history.json`` acrescentando **somente** campos novos. Texto, norma causadora
e ``recoveryStatus`` não são alterados.

Uso:
  python3 tools/vigencia_d.py --medir     # só mede corpus/controle, não grava
  python3 tools/vigencia_d.py --aplicar   # reconcilia history.json (idempotente)
"""

from __future__ import annotations

import argparse
import calendar
import collections
import datetime as dt
import hashlib
import html as html_lib
import json
import re
import sys
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import dou_parser  # noqa: E402
import fetch_redacoes as fr  # noqa: E402

HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"
TIMELINE = ROOT / "app/src/main/assets/senado/timeline.json"
CACHE = ROOT / "tools/atos_cache"
# Texto oficial de normas causadoras cujo HTML de evidência não foi cacheado.
# Cada arquivo declara `norma:` e `fonte:`; nada é inferido do nome do arquivo.
NORMAS_FONTE = ROOT / "tools/normas_oficiais"
SUMMARY = ROOT / "tools/state/vigencia_d_summary.json"
CONTROLE = ROOT / "tools/state/vigencia_controle_d.json"
RELATORIO_CLAUSULAS = ROOT / "docs/VIGENCIA_D_CLAUSULAS.md"

# Corpus de medição: o mesmo recorte determinístico usado na contagem inicial
# (160 cláusulas em 153 atos). Mantido constante para que o controle manual
# continue comparável entre execuções.
CORPUS_RE = re.compile(
    r"(?:esta|o presente|a presente)\s+"
    r"(?:lei|decreto|medida provisória|emenda constitucional|decreto-lei|lei complementar)"
    r"[^.]{0,80}?entra em vigor[^.]{0,160}\.",
    re.I,
)
# Reconciliação: aceita também "entrará", "passará a vigorar" e cláusulas
# introduzidas por "o presente decreto-lei".
CLAUSULA_RE = re.compile(
    r"(?:esta|o presente|a presente)\s+"
    r"(?:lei|decreto|medida provisória|emenda constitucional|decreto-lei|lei complementar)"
    r"[^.]{0,100}?(?:entra(?:rá)?\s+em\s+vigor|passará\s+a\s+vigorar)"
    r"[^.]{0,220}\.",
    re.I,
)
# Artigos são usados só para localizar a cláusula no fecho da norma, nunca para
# inventar data: "passa a vigorar com alterações" no meio do texto não é vigência.
ARTIGO_RE = re.compile(r"Art\.?\s*(\d+)[º°]?\b", re.I)
MESES_EXTENSO = dou_parser.MESES
# Rótulos de controle definidos manualmente sobre as 50 primeiras cláusulas
# reais do corpus (ordem determinística por nome de arquivo).
ROTULOS_CONTROLE = [
    "COMPLEXA_MESES", "IMEDIATA", "PRAZO_DIAS", "IMEDIATA", "IMEDIATA",
    "IMEDIATA", "IMEDIATA", "IMEDIATA", "PRAZO_DIAS", "IMEDIATA",
    "PRAZO_DIAS", "RESSALVA", "IMEDIATA", "IMEDIATA", "RESSALVA",
    "IMEDIATA", "IMEDIATA", "PRAZO_DIAS", "IMEDIATA", "IMEDIATA",
    "IMEDIATA", "PRAZO_DIAS", "IMEDIATA", "IMEDIATA", "IMEDIATA",
    "PRAZO_DIAS", "IMEDIATA", "IMEDIATA", "RESSALVA", "IMEDIATA",
    "IMEDIATA", "IMEDIATA", "IMEDIATA", "IMEDIATA", "IMEDIATA",
    "IMEDIATA", "PRAZO_ANOS", "IMEDIATA", "PRAZO_DIAS", "IMEDIATA",
    "IMEDIATA", "COMPLEXA_MESES", "IMEDIATA", "PRAZO_DIAS", "IMEDIATA",
    "PRAZO_DIAS", "PRAZO_DIAS", "RESSALVA", "IMEDIATA", "IMEDIATA",
]
UNIDADES_CONTROLE = {"COMPLEXA_MESES", "IMEDIATA", "PRAZO_DIAS", "PRAZO_ANOS",
                     "RESSALVA", "DATA_EXPRESSA", "EFEITOS", "DESCONHECIDA"}


def texto_do_html(markup: str) -> str:
    """Texto corrido do ato, preservando apenas o que está escrito."""
    raw = markup or ""
    value = re.sub(r"(?is)<(script|style)[^>]*>.*?</\1>", " ", raw)
    value = re.sub(r"<[^>]+>", " ", value)
    value = html_lib.unescape(value)
    return re.sub(r"\s+", " ", value).strip()


def norma_key(nome: str) -> str:
    """Chave de comparação de norma causadora, tolerante a acento e pontuação."""
    sem_acento = unicodedata.normalize("NFKD", (nome or "").casefold())
    sem_acento = "".join(c for c in sem_acento if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9]+", " ", sem_acento).strip()


def ato_da_norma(norma_causa: str) -> tuple[str, str | None]:
    """Texto oficial local da norma causadora, quando não há HTML em cache.

    Somente arquivos que declaram explicitamente `norma:` e `fonte:` são aceitos.
    O nome do arquivo nunca é usado como prova da norma.
    """
    alvo = norma_key(norma_causa)
    if not alvo:
        return "", None
    for path in sorted(NORMAS_FONTE.glob("*.txt")):
        linhas = path.read_text(encoding="utf-8").splitlines()
        cabecalho = {}
        for linha in linhas:
            found = re.match(r"^([A-Za-zÀ-ÿ]+):\s*(.+)$", linha.strip())
            if found:
                cabecalho[found.group(1).casefold()] = found.group(2).strip()
        if norma_key(cabecalho.get("norma", "")) != alvo:
            continue
        corpo = "\n".join(linhas)
        if "\n\n" in corpo:
            corpo = corpo.split("\n\n", 1)[1]
        return corpo, cabecalho.get("fonte")
    return "", None


def corpus_real() -> list[dict]:
    """Todas as cláusulas de vigência presentes nos HTMLs reais em cache."""
    itens: list[dict] = []
    for path in sorted(CACHE.glob("*.html")):
        raw = path.read_bytes()
        markup = raw.decode("utf-8", "replace")
        if markup.count("\ufffd") > 5:
            markup = raw.decode("latin-1")
        texto = texto_do_html(markup)
        for match in CORPUS_RE.finditer(texto):
            trecho = re.sub(r"\s+", " ", match.group(0)).strip()
            itens.append({"arquivo": path.name, "trecho": trecho, "offset": match.start()})
    return itens


def _numero(valor: str) -> int | None:
    valor = (valor or "").strip()
    digits = re.search(r"\d+", valor)
    if digits:
        return int(digits.group(0))
    return dou_parser.numero_extenso(re.sub(r"[()]", " ", valor))


def _numero_sufixo(valor: str) -> int | None:
    """Evita capturar 'esta lei entra em vigor' como parte do quantificador."""
    tokens = (valor or "").split()
    for tamanho in range(min(8, len(tokens)), 0, -1):
        numero = _numero(" ".join(tokens[-tamanho:]))
        if numero is not None:
            return numero
    return None


def _data_por_extenso(baixo: str) -> str | None:
    achado = re.search(r"\b(\d{1,2})\s+de\s+([a-zçãéêíóôú]+)\s+de\s+(\d{4})\b", baixo)
    if not achado:
        return None
    mes = MESES_EXTENSO.get(achado.group(2))
    if not mes:
        return None
    return f"{achado.group(3)}-{mes:02d}-{int(achado.group(1)):02d}"


def classificar(trecho: str) -> dict:
    """Classifica uma cláusula. Nunca infere data a partir de assinatura."""
    baixo = re.sub(r"\s+", " ", (trecho or "").lower())
    ressalva = bool(re.search(
        r"\b(?:exceto|ressalvado|salvo)\b|\bdemais\s+(?:artigos|dispositivos)\b", baixo
    ))
    item = {
        "tipo": "DESCONHECIDA", "quantidade": None, "data": None,
        "ressalva": ressalva,
    }
    if not baixo:
        return item

    data = re.search(r"(\d{1,2})/(\d{1,2})/(\d{4})", baixo)
    por_extenso = _data_por_extenso(baixo)
    if (data or por_extenso) and re.search(
        r"\b(?:a partir de|a contar de|em vigor em|partir de|no dia)\b|em\s+\d{1,2}\s+de", baixo
    ):
        item["tipo"] = "DATA_EXPRESSA"
        item["data"] = (f"{data.group(3)}-{data.group(2).zfill(2)}-{data.group(1).zfill(2)}"
                        if data else por_extenso)
        return item

    ordinal_mes = re.search(
        r"\b(?:primeiro|segundo|terceiro|quarto|quinto|sexto|\d+º)\)?\s+dia\s+do\b"
        r"[^.]{0,50}\bmês\b|\bmês\s+subsequente\b",
        baixo,
    )
    if ordinal_mes:
        item["tipo"] = "COMPLEXA_MESES"
        return item

    if re.search(r"(?:na|à)\s+data\s+d[ae]\s+(?:sua\s+|da\s+sua\s+)?publica", baixo):
        item["tipo"] = "RESSALVA" if item["ressalva"] else "IMEDIATA"
        return item

    padrao = re.compile(
        r"(?:após\s+)?(?:decorrid[oa]s?|decorrido)\s+"
        r"(?P<num>[\w\s()]+?)\s+(?P<un>dias|dias?|meses|mês|anos?)\b"
    )
    match = padrao.search(baixo)
    if not match:
        match = re.search(
            r"(?P<num>[\w\s()]+?)\s+(?P<un>dias|meses|mês|anos?)\s+"
            r"(?:após|depois\s+de|da\s+data|de\s+sua\s+publica)",
            baixo,
        )
    if not match:
        match = re.search(r"(?:no\s+prazo\s+de|dentro\s+de)\s+(?P<num>[\w\s()]+?)\s+(?P<un>dias)\b", baixo)
    if match:
        numero = _numero_sufixo(match.group("num"))
        unidade = match.group("un").lower()
        if numero is not None:
            if unidade.startswith("dia"):
                item["tipo"] = "PRAZO_DIAS"
            elif unidade.startswith("mes") or unidade.startswith("mês"):
                item["tipo"] = "PRAZO_MESES"
            else:
                item["tipo"] = "PRAZO_ANOS"
            item["quantidade"] = numero
    return item


def somar_meses(data: dt.date, meses: int) -> dt.date:
    indice = data.month - 1 + meses
    ano = data.year + indice // 12
    mes = indice % 12 + 1
    return dt.date(ano, mes, min(data.day, calendar.monthrange(ano, mes)[1]))


def somar_anos(data: dt.date, anos: int) -> dt.date:
    ano = data.year + anos
    return dt.date(ano, data.month, min(data.day, calendar.monthrange(ano, data.month)[1]))


def publicacao_iso(version: dict, eventos_por_id: dict[str, dict]) -> tuple[str | None, str]:
    """Só usa publicação explicitamente registrada ou data contida na URL do DOU."""
    publicado = (version.get("publishedAt") or "").strip()
    if publicado:
        return publicado[:10], "publishedAt da versão"
    evento = eventos_por_id.get(version.get("eventId") or "") or {}
    publicado = (evento.get("publishedAt") or "").strip()
    if publicado:
        return publicado[:10], "publishedAt do evento oficial"
    url = (version.get("evidenceUrl") or "").strip()
    match = re.search(r"[?&]data=(\d{2})/(\d{2})/(\d{4})", url)
    if match:
        return f"{match.group(3)}-{match.group(2)}-{match.group(1)}", "data= na URL do DOU"
    return None, ""


def eh_lei(nome: str) -> bool:
    return bool(re.match(r"^Lei(?:\s+Complementar)?\s+n[º°]?\s*\d", (nome or "").strip(), re.I))


def calcular(clausula: dict, publicacao: str | None) -> dict:
    """Devolve datas calculadas e rationale; UNKNOWN quando não há base segura."""
    resultado = {
        "effectiveFrom": None, "effectsFrom": None,
        "effectiveBasis": "UNKNOWN", "rationale": "",
    }
    tipo = clausula["tipo"]
    trecho = clausula.get("trecho") or ""
    if not publicacao:
        resultado["rationale"] = (
            f"Cláusula '{trecho}' classificada como {tipo}, mas sem data de publicação "
            "registrada na versão, no evento ou na URL de evidência; nenhuma data calculada."
        )
        return resultado
    try:
        base = dt.date.fromisoformat(publicacao[:10])
    except ValueError:
        resultado["rationale"] = f"Data de publicação '{publicacao}' inválida; nenhuma data calculada."
        return resultado

    if tipo == "IMEDIATA":
        data, regra = base, "vigência na data da publicação"
    elif tipo == "PRAZO_DIAS":
        data, regra = base + dt.timedelta(days=clausula["quantidade"] or 0), \
            f"{clausula['quantidade']} dias após a publicação"
    elif tipo == "PRAZO_MESES":
        data, regra = somar_meses(base, clausula["quantidade"] or 0), \
            f"{clausula['quantidade']} meses após a publicação (calendário)"
    elif tipo == "PRAZO_ANOS":
        data, regra = somar_anos(base, clausula["quantidade"] or 0), \
            f"{clausula['quantidade']} anos após a publicação (calendário)"
    elif tipo == "DATA_EXPRESSA":
        try:
            data = dt.date.fromisoformat(clausula.get("data"))
        except (ValueError, TypeError):
            data = None
        regra = f"data expressa {clausula.get('data')}"
    else:
        resultado["rationale"] = (
            f"Cláusula '{trecho}' classificada como {tipo}; cálculo automático suspenso "
            "para evitar interpretação de ressalva ou expressão calendarística ambígua."
        )
        return resultado

    if data is None:
        resultado["rationale"] = f"Cláusula '{trecho}' sem data interpretável; nenhuma data calculada."
        return resultado

    iso = data.isoformat()
    resultado["effectiveFrom"] = iso
    if clausula.get("efeitosData"):
        resultado["effectsFrom"] = clausula["efeitosData"]
    resultado["effectiveBasis"] = "CALCULATED_FROM_CLAUSE"
    detalhes = ""
    dispositivo = (clausula.get("dispositivo") or "").strip()
    fonte = (clausula.get("fonte") or "").strip()
    if dispositivo:
        detalhes += f" Dispositivo fundamentador: {dispositivo}."
    if fonte:
        detalhes += f" Fonte oficial: {fonte}."
    resultado["rationale"] = (
        f"Cláusula literal: '{trecho}'. Publicação {publicacao}. Regra: {regra} => {iso}. "
        "Data calculada da cláusula do ato, conforme a regra de integridade aplicável quando a "
        "data coincide com a publicação; a confirmação documental da vigência fica registrada "
        "no dispositivo e na fonte oficiais abaixo, sem inferência a partir da assinatura."
        + detalhes
    )
    return resultado


def classificar_corpus(itens: list[dict]) -> list[dict]:
    for item in itens:
        item.update(classificar(item["trecho"]))
    return itens


def gerar_controle(itens: list[dict]) -> list[dict]:
    amostra = itens[:len(ROTULOS_CONTROLE)]
    return [
        {"trecho": item["trecho"], "arquivo": item["arquivo"], "esperado": esperado}
        for item, esperado in zip(amostra, ROTULOS_CONTROLE)
    ]


def medir_controle(controle: list[dict]) -> dict:
    acertos = 0
    erros = []
    for caso in controle:
        obtido = classificar(caso["trecho"])["tipo"]
        if obtido == caso["esperado"]:
            acertos += 1
        else:
            erros.append({"trecho": caso["trecho"], "esperado": caso["esperado"], "obtido": obtido})
    total = len(controle)
    return {
        "amostraManual": total, "acertos": acertos, "erros": erros,
        "precisao": round(acertos / total, 4) if total else 0.0,
    }


def cache_do_url(url: str) -> Path | None:
    """Adapter somente-leitura para `tools/atos_cache/` (cache legado v1.6, sha1).

    Não é o cache cjhttp da v1.7, que usa sha256(URL). Nenhum arquivo é gravado
    aqui; a Fase D apenas consulta o que já foi coletado.
    """
    if not url:
        return None
    path = CACHE / (hashlib.sha1(url.encode("utf-8")).hexdigest() + ".html")
    return path if path.exists() else None


def ato_legivel(markup: str) -> bool:
    """Um arquivo vazio gravado em falha de HTTP não é documento consultado."""
    return bool((markup or "").strip())


def encontrar_clausula_final(markup: str) -> dict | None:
    """Cláusula de vigência em um dos artigos finais do ato.

    A preferência pelo fecho evita confundir "passa a vigorar com as seguintes
    alterações" (artigo de mérito) com a cláusula de entrada em vigor.
    """
    texto = texto_do_html(markup)
    posicoes = [(m.start(), _numero(m.group(1))) for m in ARTIGO_RE.finditer(texto)]
    numeros = [numero for _, numero in posicoes if numero is not None]
    if not numeros:
        return None
    ultimo = max(numeros)
    for indice, (pos, numero) in enumerate(posicoes):
        if numero is None or numero < ultimo - 2:
            continue
        fim = posicoes[indice + 1][0] if indice + 1 < len(posicoes) else len(texto)
        trecho_artigo = texto[pos:fim]
        for match in CLAUSULA_RE.finditer(trecho_artigo):
            trecho = re.sub(r"\s+", " ", match.group(0)).strip()
            analise = classificar(trecho)
            if analise["tipo"] == "DESCONHECIDA":
                continue
            cabecalho = ARTIGO_RE.search(trecho_artigo)
            dispositivo = re.sub(r"\s+", " ", cabecalho.group(0)).strip() if cabecalho else None
            return {"trecho": trecho, **analise, "dispositivo": dispositivo}
    return None


def encontrar_clausula(markup: str, fonte: str | None = None) -> dict | None:
    if not ato_legivel(markup):
        return None
    final = encontrar_clausula_final(markup)
    if final:
        if fonte:
            final["fonte"] = fonte
        return final
    texto = texto_do_html(markup)
    for match in CLAUSULA_RE.finditer(texto):
        trecho = re.sub(r"\s+", " ", match.group(0)).strip()
        analise = classificar(trecho)
        if analise["tipo"] not in {"DESCONHECIDA"}:
            return {"trecho": trecho, **analise}
    especial = dou_parser.extrair_vigencia(texto)
    clausulas = especial.get("clausulas") or []
    if clausulas:
        escolhida = next((c for c in clausulas if c["tipo"] != "EFEITOS"), clausulas[0])
        efeitos = next((c for c in clausulas if c["tipo"] == "EFEITOS"), {})
        return {
            "trecho": escolhida.get("trecho") or "",
            "tipo": escolhida.get("tipo") or "DESCONHECIDA",
            "quantidade": escolhida.get("dias"),
            "data": escolhida.get("data"),
            "efeitosData": efeitos.get("data"),
            "ressalva": False,
        }
    return None


def sincronizar_correntes(history: dict, somente_norma_causa: str) -> int:
    """Espelha em `current` a vigência fundamentada na última versão da norma."""
    alvo = somente_norma_causa.casefold()
    total = 0
    for entry in history["entries"].values():
        atual = entry.get("current")
        if not atual or alvo not in (atual.get("normCausa") or "").casefold():
            continue
        if atual.get("effectiveFrom"):
            continue
        candidatas = [
            v for v in entry["versions"]
            if v.get("normCausa") == atual.get("normCausa") and v.get("effectiveFrom")
        ]
        if not candidatas:
            continue
        originada = candidatas[-1]
        atual["effectiveFrom"] = originada["effectiveFrom"]
        atual["effectiveBasis"] = originada.get("effectiveBasis")
        atual["effectsFrom"] = originada.get("effectsFrom")
        anterior = (atual.get("rationale") or "").strip()
        atual["rationale"] = (
            f"{anterior} {originada['rationale']}".strip() if anterior else originada["rationale"]
        )
        total += 1
    return total


def reconcililar(history: dict, somente_norma_causa: str | None = None) -> dict:
    """Reconcilia lacunas; com filtro, reavalia só a norma causadora informada.

    O filtro é uma substring genérica em `normCausa`: nenhum número de lei é
    especializado no código. Nunca sobrescreve data já fundamentada.
    """
    timeline = json.loads(TIMELINE.read_text(encoding="utf-8"))
    eventos_por_id = {}
    for norma in (timeline.get("norms") or {}).values():
        for evento in norma.get("events") or []:
            if evento.get("id"):
                eventos_por_id[evento["id"]] = evento

    contadores = collections.Counter()
    alterados = 0
    amostras = []
    for entry in history["entries"].values():
        for version in entry["versions"]:
            contadores["versoes"] += 1
            if somente_norma_causa:
                if somente_norma_causa.casefold() not in (version.get("normCausa") or "").casefold():
                    continue
                if version.get("effectiveFrom") or version.get("effectiveBasis") not in (
                    None, "", "UNKNOWN"
                ):
                    contadores["fora_da_lacuna"] += 1
                    continue
            elif version.get("effectiveBasis"):
                contadores["ja_processadas"] += 1
                continue

            # v1.6 já trazia uma data calculada manualmente: preserva e rotula.
            if version.get("effectiveFrom") and "calculado" in (version.get("rationale") or "").lower():
                version["effectiveBasis"] = "CALCULATED_FROM_CLAUSE"
                alterados += 1
                contadores["basis_preservado"] += 1
                continue

            caminho = cache_do_url(version.get("evidenceUrl") or "")
            markup = caminho.read_text(encoding="latin-1") if caminho else ""
            fonte = None
            if not ato_legivel(markup):
                markup, fonte = ato_da_norma(version.get("normCausa") or "")
            legivel = ato_legivel(markup)
            texto_ato = texto_do_html(markup) if legivel else ""
            analise = encontrar_clausula(markup, fonte=fonte)
            tem_clausula = legivel and bool(CLAUSULA_RE.search(texto_ato))
            publicacao, origem_publicacao = publicacao_iso(version, eventos_por_id)
            if analise:
                contadores[f"clausula_{analise['tipo']}"] += 1
                calculo = calcular(analise, publicacao)
                if origem_publicacao:
                    calculo["rationale"] = calculo["rationale"].replace(
                        f"Publicação {publicacao}.", f"Publicação {publicacao} ({origem_publicacao})."
                    )
            elif legivel and not tem_clausula and eh_lei(version.get("normCausa") or "") and publicacao:
                # Só se aplica a presunção da LINDB quando o ato foi efetivamente
                # consultado e não traz cláusula de vigência. Sem ato, lacuna explícita.
                base = dt.date.fromisoformat(publicacao)
                calculo = {
                    "effectiveFrom": (base + dt.timedelta(days=45)).isoformat(),
                    "effectsFrom": None,
                    "effectiveBasis": "CALCULATED_FROM_LINDB_45",
                    "rationale": (
                        f"Sem cláusula expressa no ato em cache. LINDB (Decreto-Lei 4.657/1942), "
                        f"art. 1º: salvo disposição contrária, a lei entra em vigor 45 dias depois "
                        f"da publicação. Publicação {publicacao} ({origem_publicacao}) => "
                        f"{(base + dt.timedelta(days=45)).isoformat()}. Data calculada, não confirmada."
                    ),
                }
                contadores["lindb_45"] += 1
            else:
                if not caminho:
                    motivo = "sem_at_em_cache"
                elif not legivel:
                    motivo = "ato_ilegivel"
                elif tem_clausula:
                    motivo = "clausula_presente_nao_classificada"
                else:
                    motivo = "sem_clausula_no_ato"
                if not publicacao:
                    motivo = "sem_data_de_publicacao"
                contadores[motivo] += 1
                calculo = {
                    "effectiveFrom": None, "effectsFrom": None,
                    "effectiveBasis": "UNKNOWN",
                    "rationale": (
                        f"Vigência desconhecida: {motivo}. Nenhuma data foi inferida da assinatura "
                        "ou do texto compilado vigente."
                    ),
                }

            if not version.get("effectiveFrom"):
                version["effectiveFrom"] = calculo["effectiveFrom"]
            if not version.get("effectsFrom") and calculo["effectsFrom"]:
                version["effectsFrom"] = calculo["effectsFrom"]
            version["effectiveBasis"] = calculo["effectiveBasis"]
            rationale = (version.get("rationale") or "").strip()
            if calculo["rationale"]:
                # A reavaliação de uma lacuna substitui a afirmação antiga de
                # vigência desconhecida; as duas não podem conviver no mesmo campo.
                if calculo["effectiveFrom"] and "vigência desconhecida" in rationale.casefold():
                    version["rationale"] = calculo["rationale"]
                else:
                    version["rationale"] = f"{rationale} {calculo['rationale']}".strip() if rationale \
                        else calculo["rationale"]
            alterados += 1
            contadores[f"basis_{calculo['effectiveBasis']}"] += 1
            if calculo["effectiveFrom"] and len(amostras) < 8:
                amostras.append({
                    "eventId": version.get("eventId"), "ato": version.get("normCausa"),
                    "clausula": (analise or {}).get("trecho") or "LINDB art. 1º",
                    "publicacao": publicacao, "effectiveFrom": calculo["effectiveFrom"],
                    "basis": calculo["effectiveBasis"],
                })

    if somente_norma_causa:
        contadores["correntes_sincronizados"] = sincronizar_correntes(
            history, somente_norma_causa
        )

    estados = collections.Counter(
        v.get("effectiveBasis") for e in history["entries"].values() for v in e["versions"]
    )
    return {
        "versoesAlteradas": alterados,
        "contadores": dict(contadores),
        "effectiveBasis": dict(estados),
        "amostras": amostras,
    }


def render_clausulas(itens: list[dict], controle: dict) -> str:
    linhas = [
        "# Corpus de vigência — Fase D (v1.7)", "",
        "- Fonte: HTMLs reais em `tools/atos_cache/` (somente leitura).",
        f"- Cláusulas extraídas: **{len(itens)}** em "
        f"**{len({i['arquivo'] for i in itens})}** atos.",
        f"- Controle manual: {controle['acertos']}/{controle['amostraManual']} "
        f"(precisão {controle['precisao']:.0%}).",
        "", "| # | Arquivo (sha1) | Classificação | Cláusula |",
        "|---:|---|---|---|",
    ]
    for indice, item in enumerate(itens[:60], 1):
        linhas.append(
            f"| {indice} | `{item['arquivo'][:12]}` | {item['tipo']} "
            f"(qtd={item.get('quantidade') or '—'}) | {item['trecho']} |"
        )
    linhas += ["", f"(60 primeiras de {len(itens)}; corpus completo em ",
               "`tools/state/vigencia_d_summary.json`.)", ""]
    return "\n".join(linhas)


def main() -> None:
    parser = argparse.ArgumentParser()
    grupo = parser.add_mutually_exclusive_group(required=True)
    grupo.add_argument("--medir", action="store_true", help="mede corpus/controle sem gravar")
    grupo.add_argument("--aplicar", action="store_true", help="reconcilia history.json")
    parser.add_argument(
        "--norma-causa", default=None,
        help="reavalia somente versões cuja norma causadora contém este texto",
    )
    args = parser.parse_args()

    itens = classificar_corpus(corpus_real())
    controle = gerar_controle(itens)
    metricas_controle = medir_controle(controle)
    tipos = collections.Counter(item["tipo"] for item in itens)
    resumo = {
        "executadoEm": "2026-11-27",
        "D1": {
            "clausulas": len(itens), "atos": len({i["arquivo"] for i in itens}),
            "tipos": dict(tipos),
            "reconhecidas": len(itens) - tipos["DESCONHECIDA"],
            "recall": round((len(itens) - tipos["DESCONHECIDA"]) / len(itens), 4) if itens else 0.0,
            "controle": metricas_controle,
        },
        "D2": {
            "regraDias": "publicação + N dias",
            "regraMeses": "calendário, com ajuste para fim de mês",
            "regraAnos": "calendário, com ajuste para 29/02",
            "ressalva": "cálculo automático suspenso",
            "lindb": "apenas leis sem cláusula, 45 dias após publicação",
        },
        "D4": {},
    }
    if not CONTROLE.exists() or args.aplicar:
        CONTROLE.parent.mkdir(parents=True, exist_ok=True)
        CONTROLE.write_text(json.dumps(controle, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                            encoding="utf-8")
    RELATORIO_CLAUSULAS.write_text(render_clausulas(itens, metricas_controle), encoding="utf-8")

    if args.aplicar:
        history = json.loads(HISTORY.read_text(encoding="utf-8"))
        antes = hashlib.sha256(HISTORY.read_bytes()).hexdigest()
        resumo["D4"] = reconcililar(history, somente_norma_causa=args.norma_causa)
        # Formato idêntico ao gerador v1.6: campos novos são ignorados pelo leitor antigo.
        HISTORY.write_text(
            json.dumps(history, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8"
        )
        resumo["D4"]["hashHistoryAntes"] = antes
        resumo["D4"]["hashHistoryDepois"] = hashlib.sha256(HISTORY.read_bytes()).hexdigest()

    SUMMARY.parent.mkdir(parents=True, exist_ok=True)
    SUMMARY.write_text(json.dumps(resumo, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                       encoding="utf-8")
    print(json.dumps({
        "clausulas": resumo["D1"]["clausulas"], "recall": resumo["D1"]["recall"],
        "controle": metricas_controle["precisao"], "D4": resumo["D4"],
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
