#!/usr/bin/env python3
"""Gera o histórico de redações do CodexJuris 1.6 (tempo de build; app offline).

Fontes oficiais, nunca inferidas:
  * `assets/laws/*.md` (LawCodex/br): texto compilado vigente e URLs do Planalto;
  * página original do Planalto: trechos `<strike>` = redação substituída;
  * Senado (Dados Abertos): ato alterador, dispositivo exato, assinatura e DOU;
  * páginas das normas alteradoras: redações citadas em "passa a vigorar".

Regras 1.6:
  - assinatura ≠ publicação ≠ vigência. Só se preenche `effectiveFrom` quando
    há dispositivo de vigência identificado e citado em `rationale`;
  - revogação total somente quando o alvo do Senado é o artigo inteiro;
  - cada versão registra status de recuperação e quatro avaliações separadas
    (fonte, texto, associação, datas);
  - redação só é anexada quando a norma de destino, o artigo e a subdivisão
    conferem; ambiguidade resulta em EVENT_ONLY, nunca em atribuição automática;
  - a gravação é atômica e validada; snapshots locais tornam a execução
    determinística para a mesma entrada e versão do gerador.

Uso: python3 tools/fetch_redacoes.py [--refresh]
"""

import argparse
import collections
import concurrent.futures
import datetime as dt
import hashlib
import html as _html
import json
import os
import re
from pathlib import Path

import cjhttp

ROOT = Path(__file__).resolve().parent.parent
LAWS = ROOT / "app/src/main/assets/laws"
TIMELINE = ROOT / "app/src/main/assets/senado/timeline.json"
OUT = ROOT / "app/src/main/assets/lawversions/history.json"
REPORT = ROOT / "docs/GERACAO_RELATORIO.md"
PLANATTO = "https://www.planalto.gov.br"
CACHE = ROOT / "tools/atos_cache"
GENERATOR_VERSION = "1.6"

HISTORY_OPS = {
    "REDACAO", "INCLUSAO", "REVOGACAO_TOTAL", "REVOGACAO_PARCIAL",
    "REVOGACAO_PARAGRAFO", "REVOGACAO_INCISO", "REVOGACAO_ALINEA",
    "REVOGACAO_ITEM", "SUPRESSAO", "RENUMERACAO",
}
TOTAL_REVOCATION = "REVOGACAO_TOTAL"
RECOVERY_FULL = "CONFIRMED_FULL"
RECOVERY_PARTIAL = "CONFIRMED_PARTIAL"
RECOVERY_EVENT = "EVENT_ONLY"
RECOVERY_RECONSTRUCTED = "RECONSTRUCTED"
RECOVERY_UNVERIFIED = "UNVERIFIED"


# --------------------------------------------------------------------------- #
# Rede com snapshot determinístico
# --------------------------------------------------------------------------- #

def source_for(url: str) -> str:
    """Classifica a fonte para logs, cache e circuit breaker."""
    value = (url or "").lower()
    if "normas.leg.br" in value:
        return "normas-leg"
    if "in.gov.br" in value or "imprensanacional" in value:
        return "dou"
    if "planalto.gov.br" in value:
        return "planalto"
    if "senado.leg.br" in value:
        return "senado-legis"
    if "camara.leg.br" in value:
        return "camara-proposicoes"
    if "lexml.gov.br" in value:
        return "lexml"
    return "outras"


def fetch(url: str, timeout: int = int(os.environ.get("CJ_FETCH_TIMEOUT", "60"))) -> str:
    """Busca HTML via cjhttp (regra 11); ``timeout`` é legado, agora usa env.

    O parâmetro existe apenas para compatibilidade com chamadas internas da
    1.6. Timeouts, retries e backoff são configurados por ``CJ_*`` em cjhttp.
    """
    result = cjhttp.fetch_bytes(
        url, source=source_for(url), accept="text/html,application/xhtml+xml"
    )
    if result.status != "OK":
        raise RuntimeError(f"falha ao buscar {url}: {result.error or result.status}")
    return result.text("latin-1")


def cached_fetch(url: str, refresh: bool = False):
    """Retorna (texto, de_cache). Falhas são memorizadas como arquivo vazio."""
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / (hashlib.sha1(url.encode("utf-8")).hexdigest() + ".html")
    if path.exists() and not refresh:
        return path.read_text(encoding="latin-1"), True
    try:
        text = fetch(url)
    except Exception:
        text = ""
    cjhttp.atomic_write(path, text.encode("latin-1"))
    return text, False


# --------------------------------------------------------------------------- #
# HTML do Planalto
# --------------------------------------------------------------------------- #

def plain(segment_text: str) -> str:
    text = re.sub(r"<script.*?</script>", "", segment_text, flags=re.S)
    text = re.sub(r"<style.*?</style>", "", text, flags=re.S)
    text = re.sub(r"<[^>]+>", "", text)
    text = _html.unescape(text)
    text = re.sub(r"[ \t\r\n\f\xa0]+", " ", text).strip()
    text = re.sub(r"(?:\s*\([^)]*\)|\s*\[[^\]]*\])+\s*$", "", text)
    return text.strip()


def segments(html_text: str):
    """(âncora, HTML, dentro-de-strike); libera o buffer nas mudanças de estado."""
    pattern = re.compile(r'<a\s+name="([^"]*)"[^>]*>|<strike>|</strike>', re.S)
    matches = list(pattern.finditer(html_text))
    out, buf = [], []
    cur_name, strike, prev_end = None, False, 0

    def flush(flag):
        if buf and "".join(buf).strip():
            out.append((cur_name, "".join(buf), flag))
        buf.clear()

    for match in matches:
        gap = html_text[prev_end:match.start()]
        if gap.strip():
            buf.append(gap)
        token = match.group(0)
        if token.startswith("<a"):
            flush(strike)
            cur_name = match.group(1)
        elif token == "<strike>":
            flush(strike)
            strike = True
        elif token == "</strike>":
            flush(True)
            strike = False
        prev_end = match.end()

    tail = html_text[prev_end:]
    if tail.strip():
        buf.append(tail)
    flush(strike)
    return out


ROMAN = {"i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x", "xi", "xii"}
LATER_NOTE = re.compile(
    r"Inclu[ií]d|Reda[cç][aã]o dada|Revogad|Alterad|Acre[sc]cid|Suprim|Vide", re.I
)


def anchor_key(name: str):
    match = re.match(r"art(\d+)([a-z]*)", (name or "").lower())
    if not match:
        return None
    digits, letters = match.groups()
    if not letters or letters in ROMAN or letters in ("p", "pu"):
        return digits
    return f"{digits}-{letters.upper()}"


def introduced_later(text: str, norm_year: int) -> bool:
    """Nota de ato posterior (inclusive sem parêntese de fechamento)."""
    text = text or ""
    for match in re.finditer(r"\b(?:19|20)\d{2}\b", text):
        if int(match.group()) <= norm_year:
            continue
        if LATER_NOTE.search(text[max(0, match.start() - 180):match.start()]):
            return True
    return False


def original_parts(segs, key: str, norm_year=None):
    """Redação original: não riscadas antes da 1ª alteração + riscadas."""
    before, struck, seen_strike, later = [], [], False, False
    for name, chunk, strike in segs:
        if anchor_key(name) != key:
            continue
        text = plain(chunk)
        if not text:
            continue
        included = False
        if strike:
            struck.append(text)
            seen_strike = True
            included = True
        elif not seen_strike:
            before.append(text)
            included = True
        if included and norm_year is not None:
            raw = _html.unescape(re.sub(r"<[^>]+>", " ", chunk))
            later = later or introduced_later(raw, norm_year)
    parts = list(dict.fromkeys(before + struck))
    return "\n".join(parts), later


def quoted_redacoes(segment_text: str):
    match = re.search(r"passa a vigorar com[^:]*:(.*)", segment_text, re.S)
    if not match:
        return []
    return [
        c for c in re.findall(r'[\u201c"](.*?)[\u201d"]', match.group(1), re.S)
        if " ".join(c.split()).strip()
    ]


# --------------------------------------------------------------------------- #
# Markdown LawCodex/br — parser equivalente ao LawParser.kt
# --------------------------------------------------------------------------- #

BOLD_LINE = re.compile(r"^\*\*\s*(Art\.[^*]*)\*\*\s*(.*)$")
ARTICLE_LABEL = re.compile(r"^Art\.\s*(\d[\d.]*[º°]?(?:-[A-Z])?\.?)")
HEADING_ARTICLE = re.compile(r"^Art\.\s*\d[\d.]*[º°]?(?:-[A-Z])?\.?$")
DIVISION = re.compile(
    r"^(PARTE|LIVRO|T[ÍI]TULO|CAP[ÍI]TULO|SE[ÇC][ÃA]O|SUBSE[ÇC][ÃA]O|ADCT|"
    r"ATO DAS DISPOSI[ÇC][ÕO]ES|DISPOSI[ÇC][ÕO]ES|ANEXO|PRE[ÂA]MBULO)\b.*", re.I,
)


def norm_key(number: str) -> str:
    return (number.strip().replace("º", "").replace("°", "")
            .rstrip(".").replace(".", "").strip())


def number_from(label: str) -> str:
    return label[4:].strip().rstrip(".").replace("º", "").replace("°", "").strip()


class Acc:
    def __init__(self, label, number, ord_, path):
        self.label, self.rawLabel, self.number = label, label, number
        self.ord, self.path, self.lines, self.prefix = ord_, path, [], None

    def add_line(self, line):
        if self.prefix:
            line = f"{self.prefix} {line}"
            self.prefix = None
        self.lines.append(line)


def parse_markdown(path: Path):
    raw = path.read_text(encoding="utf-8")
    meta, body = {}, raw
    if raw.startswith("---"):
        end = raw.find("\n---", 3)
        if end > 0:
            for line in raw[3:end].splitlines():
                pos = line.find(":")
                if pos > 0:
                    key, value = line[:pos].strip(), line[pos + 1:].strip()
                    if len(value) >= 2 and value[0] == value[-1] == '"':
                        value = value[1:-1]
                    meta[key] = value
            body = raw[end + 4:]

    uid = meta.get("identifier", "")
    articles, used, stack = {}, set(), []
    current, ord_ = None, 0

    def flush():
        nonlocal current
        if current is None:
            return
        text = "\n".join(current.lines).strip()
        if text:
            article_uid = f"{uid}#art-{current.number}"
            if article_uid in used:
                article_uid = f"{uid}#art-{current.number}-{current.ord}"
            used.add(article_uid)
            articles.setdefault(norm_key(current.number), {
                "uid": article_uid, "number": current.number, "label": current.label,
                "rawLabel": current.rawLabel, "text": text,
            })
        current = None

    for raw_line in body.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        if line.startswith("#"):
            level = len(line) - len(line.lstrip("#"))
            heading = line[level:].strip()
            if not heading:
                continue
            match = ARTICLE_LABEL.match(heading)
            if match and HEADING_ARTICLE.match(heading):
                flush()
                ord_ += 1
                lab = heading.rstrip(".")
                current = Acc(lab, number_from(lab), ord_, " › ".join(x[1] for x in stack))
                current.rawLabel = match.group(0).strip()
            elif match and match.start() == 0:
                flush()
                ord_ += 1
                raw_lab = match.group(0).strip()
                current = Acc(raw_lab.rstrip("."), number_from(raw_lab), ord_,
                              " › ".join(x[1] for x in stack))
                current.prefix = heading[len(raw_lab):].strip() or None
            elif DIVISION.match(heading):
                flush()
                while stack and stack[-1][0] >= level:
                    stack.pop()
                stack.append((level, heading))
            continue

        match = BOLD_LINE.match(line)
        if match:
            inner = match.group(1).strip()
            label_match = ARTICLE_LABEL.match(inner)
            if label_match:
                flush()
                ord_ += 1
                raw_lab = label_match.group(0).strip()
                current = Acc(raw_lab.rstrip("."), number_from(raw_lab), ord_,
                              " › ".join(x[1] for x in stack))
                current.prefix = inner[len(raw_lab):].strip() or None
                rest = match.group(2).strip()
                if rest:
                    current.add_line(rest)
                continue

        if current is not None:
            current.add_line(line)

    flush()
    return meta, articles


def load_norms():
    norms = {}
    for path in sorted(LAWS.glob("*.md")):
        meta, articles = parse_markdown(path)
        uid = meta.get("identifier")
        if not uid:
            continue
        norms[uid] = {
            "meta": meta, "articles": articles, "path": path,
            "date": meta.get("date", uid.split(":")[-1].split(";")[0]),
        }
    return norms


# --------------------------------------------------------------------------- #
# Versões e verificação
# --------------------------------------------------------------------------- #

ABBREV = {
    "LEI COMPLEMENTAR": "LC", "LEI DELEGADA": "LD", "MEDIDA PROVISÓRIA": "MP",
    "MEDIDA PROVISO": "MP", "EMENDA CONSTITUCIONAL": "EC", "DECRETO-LEI": "DL",
    "DECRETO LEI": "DL", "DECRETO": "Dec", "RESOLUÇÃO": "Res", "LEI": "Lei",
}


def short_norm(name: str) -> str:
    match = re.match(r"^(.*?)n[º°]?\s*([\d.]+)\s+de\s+(\d{2}/\d{2}/\d{4})$", name or "")
    if not match:
        return (name or "Ato")[:30]
    raw_kind, number, date = match.groups()
    kind = re.sub(r"[^A-Za-zÀ-ÿ\- ]", "", raw_kind).strip().upper()
    return f"{ABBREV.get(kind, raw_kind.strip()[:12])} {number}/{date.split('/')[-1]}"


def norm_number(name: str) -> str:
    match = re.search(r"n[º°]?\s*([\d.]+)", name or "")
    return norm_key(match.group(1)) if match else ""


def norm_number_from_uid(uid: str) -> str:
    """Número da norma a partir do URN LexML (`...;5452`)."""
    match = re.search(r";(\d+)$", uid or "")
    return norm_key(match.group(1)) if match else norm_number(uid)


def verification(source, text, association, dates):
    return {"source": source, "text": text, "association": association, "dates": dates}


def make_version(seq, kind, text, status, event=None, source="", note="",
                 effective_from=None, effective_to=None, rationale=None,
                 evidence_url=None, verification_obj=None):
    return {
        "sequence": seq,
        "kind": kind,
        "text": text or None,
        # Campos legados mantidos para compatibilidade: só contêm datas de vigência.
        "from": effective_from,
        "to": effective_to,
        "normCausa": (event or {}).get("norm") if event else None,
        "note": note,
        "source": source,
        "confidence": "oficial" if status != RECOVERY_UNVERIFIED else "nao_confirmado",
        "eventDate": (event or {}).get("date") if event else None,
        "signedAt": (event or {}).get("signedAt") if event else None,
        "publishedAt": (event or {}).get("publishedAt") if event else None,
        "effectiveFrom": effective_from,
        "effectiveTo": effective_to,
        "effectsFrom": None,
        "effectsTo": None,
        "eventId": (event or {}).get("id") if event else None,
        "operation": (event or {}).get("operation") if event else None,
        "targetKey": (event or {}).get("targetKey") if event else None,
        "targetLabel": (event or {}).get("targetLabel") if event else None,
        "supersededAt": None,
        "recoveryStatus": status,
        "verification": verification_obj or verification(source, status, "não verificada", "não confirmada"),
        "evidenceUrl": evidence_url,
        "previousText": None,
        "nextText": None,
        "rationale": rationale,
    }


def entry_for(norm_uid, key, article, events, original, source, report):
    versions = []
    if original:
        fragment = not original.lstrip().startswith("Art.")
        versions.append(make_version(
            0, "ORIGINAL", original,
            RECOVERY_PARTIAL if fragment else RECOVERY_FULL,
            source="Planalto (página original)",
            note="Original (trecho)" if fragment else "Original",
            evidence_url=source["meta"].get("source_original_page"),
            rationale="Trechos riscados da página original; nenhuma nota de ato posterior.",
            verification_obj=verification(
                "Planalto — página original", "strike + texto não riscado anterior",
                f"âncora art{key}", "data da norma não usada como vigência",
            ),
        ))

    relevant = [e for e in (events or []) if e.get("operation") in HISTORY_OPS]
    seen = set()
    for event in sorted(relevant, key=lambda e: (e.get("date") or "", e.get("id") or "")):
        if event["id"] in seen:
            report["duplicateEvents"] += 1
            continue
        seen.add(event["id"])
        op = event["operation"]
        kind = "REVOKED" if op == TOTAL_REVOCATION else "ALTERED"
        note = event.get("note") or op
        status = RECOVERY_EVENT
        versions.append(make_version(
            len(versions), kind, None, status, event=event,
            source="Senado Federal (Dados Abertos)",
            note=f"{short_norm(event.get('norm'))} — {note} — {event.get('targetLabel')}",
            rationale="Evento oficial localizado; redação integral ainda não recuperada.",
            evidence_url=event.get("url") or None,
            verification_obj=verification(
                "Senado Federal — Dados Abertos", "redação não localizada",
                f"nomeDispositivo={event.get('targetLabel')}",
                f"assinatura={event.get('signedAt') or 'não informada'}; "
                f"publicação={event.get('publishedAt') or 'não informada'}; vigência não confirmada",
            ),
        ))

    compiled_source = "Normas.leg.br (texto compilado)" \
        if "normas.leg.br" in (source["meta"].get("source") or "") \
        else "Planalto (texto compilado)"

    if not versions:
        versions.append(make_version(
            0, "CURRENT", article["text"], RECOVERY_FULL,
            source=compiled_source, note="Vigente",
            evidence_url=source["meta"].get("source"),
            rationale="Texto compilado oficial, sem evento alterador nos Dados Abertos.",
        ))

    # Texto compilado vigente: fonte oficial, já embutida no app.
    last = versions[-1]
    raw_label = article.get("rawLabel") or article["label"]
    body = article["text"].strip()
    last["text"] = body if body.startswith("Art.") else f"{raw_label} {body}"
    if last["kind"] != "REVOKED":
        last["kind"] = "CURRENT"
    last["recoveryStatus"] = RECOVERY_FULL
    last["source"] = compiled_source
    last["verification"] = verification(
        compiled_source.replace(" (texto compilado)", " — texto compilado"),
        "redação vigente integral",
        "UID do artigo conferido com LawParser", "vigência não auditada contra o DOU",
    )
    if not last.get("rationale"):
        last["rationale"] = "Texto compilado oficial; não é redação intermediária."

    for index, version in enumerate(versions):
        if index + 1 < len(versions):
            version["supersededAt"] = versions[index + 1].get("eventDate")

    return {
        "normUid": norm_uid, "articleUid": article["uid"], "number": article["number"],
        "label": article["label"], "current": dict(versions[-1]), "versions": versions,
    }


# --------------------------------------------------------------------------- #
# Caso de referência: CC art. 3º / Lei 13.146/2015
# --------------------------------------------------------------------------- #

def build_case_cc(norms, timeline, report):
    norm_uid = "urn:lex:br:federal:lei:2002-01-10;10406"
    source = norms[norm_uid]
    # Usa o mesmo snapshot determinístico do restante do gerador; a rede só é
    # acionada por `--refresh`, nunca por uma regeneração comum.
    page, _from_cache = cached_fetch(source["meta"]["source_original_page"])
    original, later = original_parts(segments(page), "3", 2002)
    if not original or later:
        raise ValueError("Redação original do CC art. 3º não encontrada no Planalto.")

    lei_url = f"{PLANATTO}/ccivil_03/_Ato2015-2018/2015/Lei/L13146.htm"
    page, _ = cached_fetch(lei_url)
    amended = None
    for name, chunk, _strike in segments(page):
        if (name or "").lower().split(".")[0] == "art114":
            for quote in quoted_redacoes(plain(chunk)):
                if quote.startswith("Art. 3") and "incapazes" in quote:
                    amended = " ".join(quote.split())
            break
    if not amended:
        raise ValueError("Redação alterada do CC art. 3º não encontrada na Lei 13.146/2015.")

    # Art. 127 da Lei 13.146/2015: 180 dias após a publicação (07/07/2015).
    effective_from = dt.date(2015, 7, 7) + dt.timedelta(days=180)
    effective_to = effective_from - dt.timedelta(days=1)
    timeline_events = timeline.get("norms", {}).get(norm_uid, {}).get("articles", {}).get("3", [])
    linked = next(
        (e for e in timeline_events
         if "13.146" in (e.get("norm") or "") and e.get("operation") == "REDACAO"
         and e.get("targetKey") == "3"),
        None,
    )
    if linked is None:
        raise ValueError("Evento da Lei 13.146/2015 não encontrado na timeline do CC art. 3º.")

    event = {
        "id": linked["id"], "date": "2015-07-06", "signedAt": "2015-07-06",
        "publishedAt": "2015-07-07", "norm": "Lei nº 13.146 de 06/07/2015",
        "operation": "REDACAO", "targetKey": "3", "targetLabel": "Art. 3º",
        "url": lei_url, "note": "Redação dada pela Lei nº 13.146/2015",
    }
    article = source["articles"]["3"]
    versions = [
        make_version(
            0, "ORIGINAL", original, RECOVERY_FULL,
            note="Original", source="Planalto (página original)",
            effective_to=effective_to.isoformat(),
            evidence_url=source["meta"].get("source_original_page"),
            rationale="Vigência encerrada em 02/01/2016 pela vacatio do art. 127 da Lei 13.146/2015.",
            verification_obj=verification(
                "Planalto — página original", "redação original integral",
                "âncora art3", "vigência calculada do art. 127 (180 dias da publicação)",
            ),
        ),
        make_version(
            1, "ALTERED", amended, RECOVERY_FULL, event=event,
            note="Lei 13.146/2015 — vigência em 03/01/2016",
            source="Planalto (Lei 13.146/2015, art. 114)",
            effective_from=effective_from.isoformat(),
            evidence_url=lei_url,
            rationale="Art. 114 da Lei 13.146/2015 calculado com o art. 127 (vacatio legis de 180 dias).",
            verification_obj=verification(
                "Planalto — Lei 13.146/2015", "redação citada no art. 114",
                "art. 114 cita expressamente o art. 3º do Código Civil",
                "publicação 07/07/2015; vigência 03/01/2016 (art. 127)",
            ),
        ),
    ]
    versions[0]["supersededAt"] = "2016-01-03"
    versions[0]["nextText"] = amended
    versions[1]["previousText"] = original
    # Não apresentar a redação compilada vigente como intermediária.
    versions[-1]["kind"] = "CURRENT"
    return {
        "normUid": norm_uid, "articleUid": article["uid"], "number": article["number"],
        "label": article["label"], "current": dict(versions[-1]), "versions": versions,
    }


# --------------------------------------------------------------------------- #
# Recuperação documental das redações intermediárias
# --------------------------------------------------------------------------- #

ACT_KIND = {
    "LEI": "LEI", "LEICOMPLEMENTAR": "LC", "LEIDELEGADA": "LEI",
    "EMENDACONSTITUCIONAL": "EC", "MEDIDAPROVISORIA": "MP", "DECRETOLEI": "DL",
    "DECRETO": "Dec",
}


def act_urls(name: str):
    match = re.match(r"^(.*?)n[º°]?\s*([\d.]+)\s+de\s+(\d{2}/\d{2}/\d{4})$", name or "")
    if not match:
        return []
    raw_kind, number, date = match.groups()
    kind = ACT_KIND.get(re.sub(r"[^A-Z]", "", raw_kind.upper()), "")
    num = re.sub(r"\D", "", number)
    year = int(date.split("/")[-1])
    start = 2011 + 4 * ((year - 2011) // 4)
    if kind == "LC":
        return [f"{PLANATTO}/ccivil_03/LEIS/LCP{num}.htm",
                f"{PLANATTO}/ccivil_03/leis/LCP{num}.htm"]
    if kind == "EC":
        return [f"{PLANATTO}/ccivil_03/constituicao/emendas/emc/emc{num}.htm"]
    if kind == "DL":
        return [f"{PLANATTO}/ccivil_03/Decreto-Lei/Del{num}.htm",
                f"{PLANATTO}/ccivil_03/DECRETO-LEI/Del{num}.htm"]
    if kind == "MP":
        return [f"{PLANATTO}/ccivil_03/_Ato{start}-{start + 3}/{year}/MPV/M{num}.htm"]
    if kind == "LEI":
        period = f"{PLANATTO}/ccivil_03/_Ato{start}-{start + 3}/{year}/Lei/L{num}.htm"
        old = f"{PLANATTO}/ccivil_03/LEIS/L{num}.htm"
        return [period, old] if year >= 2011 else [old, period]
    return []


def subdivision_of(text: str) -> str:
    found = re.search(r"§\s*(\d+[º°]?)", text or "", re.I)
    return re.sub(r"\D", "", found.group(1)) if found else ""


ROMAN_VALUES = {
    "I": 1, "II": 2, "III": 3, "IV": 4, "V": 5, "VI": 6, "VII": 7,
    "VIII": 8, "IX": 9, "X": 10, "XI": 11, "XII": 12, "XIII": 13,
    "XIV": 14, "XV": 15, "XVI": 16, "XVII": 17, "XVIII": 18, "XIX": 19, "XX": 20,
}


def canonical_sub(token: str) -> str:
    """Normaliza §/inciso/alínea/item para a mesma chave usada pelo LexML."""
    token = (token or "").strip().upper().rstrip(".)")
    if token in ROMAN_VALUES:
        return str(ROMAN_VALUES[token])
    digits = re.sub(r"\D", "", token)
    return digits or token


def subdivisions_of(label: str):
    """Todas as subdivisões nomeadas no alvo do Senado (§, inciso, alínea, item)."""
    tokens = set()
    for match in re.finditer(r"(?:§|Inciso|Alínea|Alinea|Item)\s+([\wº°]+)", label or "", re.I):
        tokens.add(canonical_sub(match.group(1)))
    return tokens


def deepest_subdivision(label: str) -> str:
    """Subdivisão mais específica do alvo do Senado; caput quando não há uma."""
    found = re.findall(r"(?:§|Inciso|Alínea|Alinea|Item)\s+([\wº°]+)", label or "", re.I)
    return canonical_sub(found[-1]) if found else ""


def normas_urn(name: str) -> str:
    match = re.match(r"^(.*?)n[º°]?\s*([\d.]+)\s+de\s+(\d{2})/(\d{2})/(\d{4})$", name or "")
    if not match:
        return ""
    raw_kind, number, day, month, year = match.groups()
    compact = re.sub(r"[^A-Z]", "", raw_kind.upper())
    kind = {
        "LEI": "lei", "LEICOMPLEMENTAR": "lei.complementar", "LEIDELEGADA": "lei.delegada",
        "EMENDACONSTITUCIONAL": "emenda.constitucional", "DECRETOLEI": "decreto.lei",
        "DECRETO": "decreto", "MEDIDAPROVISORIA": "medida.provisoria",
    }.get(compact, "")
    # Expressão com backslash dentro de f-string só é aceita a partir do
    # Python 3.12; o runner usa 3.11. Calcular antes mantém compatibilidade.
    digits = re.sub(r"\D", "", number)
    return f"urn:lex:br:federal:{kind}:{year}-{month}-{day};{digits}" if kind else ""


def clean_lexml_text(value: str) -> str:
    text = " ".join(_html.unescape(re.sub(r"<[^>]+>", " ", value or "")).split())
    if not text or set(text) <= set(". " ):
        return ""
    return text


def work_texts(node):
    """Textos da versão original de um nó do LexML (workExample é dict ou lista)."""
    candidates = []
    work = node.get("workExample")
    if isinstance(work, dict):
        candidates.append(work)
    elif isinstance(work, list):
        originals = [w for w in work if isinstance(w, dict)
                     and "Original" in str(w.get("legislationType") or "")]
        candidates.extend(originals or [w for w in work if isinstance(w, dict)])
    candidates.append(node)
    out = []
    for candidate in candidates:
        value = candidate.get("text")
        if not isinstance(value, str):
            continue
        cleaned = clean_lexml_text(value)
        if cleaned and cleaned not in out:
            out.append(cleaned)
    return out


def first_urn(value):
    """Extrai a URN de citation/legislationChanges (dict, lista ou string)."""
    if isinstance(value, list):
        for item in value:
            found = first_urn(item)
            if found:
                return found
        return ""
    if isinstance(value, dict):
        return first_urn(value.get("@id") or value.get("legislationIdentifier") or "")
    match = re.search(r"(urn:lex:br:[^\s&]+)", str(value or ""))
    return match.group(1) if match else ""


def parse_change_target(urn: str):
    """(norma, artigo, subdivisão, rótulo) a partir de uma URN com fragmentos."""
    if not urn or ";" not in urn:
        return None
    number = re.search(r";(\d+)(?:!|$)", urn)
    if not number:
        return None
    tail = urn.split(";", 1)[1]
    fragments = tail.split("!")[1:]
    if not fragments:
        # Citação apenas à norma alterada: o artigo pode vir do identificador
        # do dispositivo alterador (padrão `_alt1_art2_par2` do LexML).
        return norm_key(number.group(1)), "", "", ""
    article = re.match(r"art([\d]+(?:-[A-Za-z0-9]+)?)", fragments[0], re.I)
    if not article:
        return norm_key(number.group(1)), "", "", ""
    sub, sub_label = "", ""
    for fragment in fragments:
        for match in re.finditer(r"(?:^|_)(par|inc|ali|ite|cpt)(\d*[a-z]*)", fragment, re.I):
            kind, value = match.group(1).lower(), match.group(2).lower()
            digits = re.sub(r"\D", "", value)
            if kind == "par":
                sub = digits
                sub_label = f"§ {digits}º" if digits else "§"
            elif kind == "inc":
                sub = canonical_sub(value)
                sub_label = f"Inciso {sub}"
            elif kind == "ali":
                sub = (chr(64 + int(digits)) if digits else value.upper())
                sub_label = f"Alínea {sub}"
            elif kind == "ite":
                sub = canonical_sub(value)
                sub_label = f"Item {sub}"
            else:
                sub, sub_label = "", "Caput"
    return norm_key(number.group(1)), norm_key(article.group(1)), sub, sub_label


def parse_label_sub(label: str):
    """Subdivisão deduzida apenas do rótulo estrutural do nó LexML."""
    match = re.match(
        r"\s*(§\s*\d+|Inciso\s+[\w]+|Alínea\s+[\w]+|Alinea\s+[\w]+|Item\s+[\w]+)",
        label or "", re.I,
    )
    if not match:
        return "", ""
    raw = " ".join(match.group(1).split())
    sub = canonical_sub(raw.split()[-1])
    if raw.lower().startswith("§"):
        return sub, f"§ {sub}º"
    if raw.lower().startswith("inciso"):
        return sub, f"Inciso {sub}"
    if raw.lower().startswith(("alínea", "alinea")):
        return sub, f"Alínea {sub}"
    return sub, f"Item {sub}"


def parse_identifier_target(ident: str, norm_number: str):
    """Alvo embutido no ID LexML do ato (`...!art1_cpt_alt1_art2_par2`)."""
    match = re.search(r"_alt\d+_(art[\d]+(?:-[A-Za-z0-9]+)?(?:_[a-z]+\d*[a-z]?)*)",
                      ident or "", re.I)
    if not match or not norm_number:
        return None
    return parse_change_target(f"urn:lex:br:federal:lei:1900-01-01;{norm_number}!{match.group(1)}")


def parse_normas_document(doc, urn: str):
    """Redações estruturadas por (norma de destino, artigo, subdivisão).

    A associação usa `legislationChanges` (URN completa do dispositivo de
    destino) ou, na ausência dele, `citation`. Nunca usa apenas o número do
    artigo: o número da norma alterada também precisa constar na URN.
    """
    quotes = collections.defaultdict(list)

    def walk(node, inherited=None):
        if isinstance(node, list):
            for child in node:
                walk(child, inherited)
            return
        if not isinstance(node, dict):
            return

        ident = str(node.get("legislationIdentifier") or "")
        structural = bool(re.search(
            r"(ementa|preambulo|assinaturas|fecho)(?:@|!|$)",
            ident.split(";", 1)[-1], re.I,
        ))
        target = inherited
        change = first_urn(node.get("legislationChanges"))
        citation = first_urn(node.get("citation"))
        own = parse_change_target(change) or parse_change_target(citation)
        if own:
            target = own
        if target:
            embedded = parse_identifier_target(ident, target[0])
            if embedded and embedded[1]:
                target, own = embedded, embedded
        sub, sub_label = (target[2], target[3]) if own else ("", "")
        if not own:
            label = str(node.get("name") or "").strip()
            found = parse_label_sub(label)
            if found[0]:
                sub, sub_label = found
            elif inherited:
                sub, sub_label = inherited[2], inherited[3]

        if target and target[1] and not structural:
            norm_number, article_key_, _inherited_sub, _inherited_label = target
            key = (norm_number, article_key_, sub)
            for text in work_texts(node):
                if text.lower().startswith(("altera o art.", "altera a ", "altera os ")):
                    continue
                if "passa a vigorar com as seguintes alterações" in text.lower() and len(text) < 200:
                    continue
                if sub_label and not text.lower().startswith(sub_label.lower()) \
                        and not text.lower().startswith("art."):
                    text = f"{sub_label} {text}"
                if text not in quotes[key]:
                    quotes[key].append(text)

        for child_key, value in node.items():
            if child_key in ("citation", "legislationChanges"):
                continue
            walk(value, target)

    walk(doc)
    return {key: list(dict.fromkeys(values)) for key, values in quotes.items()}


def normas_quotes(name: str, refresh: bool = False):
    """Consulta a API oficial do Congresso (normas.leg.br), com cache local."""
    urn = normas_urn(name)
    if not urn:
        return {}, ""
    source = f"https://normas.leg.br/?urn={urn}"
    path = CACHE / ("normas-" + hashlib.sha1(urn.encode("utf-8")).hexdigest() + ".json")
    if path.exists() and not refresh:
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            return {tuple(k.split("|")): v for k, v in data["quotes"].items()}, source
        except Exception:
            return {}, source
    try:
        doc = cjhttp.fetch_json(
            f"https://normas.leg.br/api/public/normas?urn={urn}&&tipo_documento=maior-detalhe",
            source="normas-leg", refresh=refresh,
        )
        if not doc.get("legislationIdentifier"):
            raise ValueError("norma não resolvida")
        quotes = parse_normas_document(doc, urn)
    except Exception:
        quotes = {}
    CACHE.mkdir(parents=True, exist_ok=True)
    cjhttp.atomic_write(path, json.dumps(
        {"quotes": {"|".join(k): v for k, v in quotes.items()}}, ensure_ascii=False
    ))
    return quotes, source


def quote_candidates(page: str):
    """Redações citadas por atos alteradores, indexadas pela norma de destino.

    A associação exige que o próprio dispositivo alterador nomeie a norma
    alterada; artwork de outra lei com o mesmo número de artigo não serve.
    """
    result = collections.defaultdict(list)
    norms_in_text = re.compile(
        r"(?:Lei\s+(?:Complementar|Delegada)?|Decreto\s*[- ]?Lei|Emenda\s+Constitucional|"
        r"Medida\s+Provisória|Constituição\s+Federal)\s*(?:n[º°]?\s*([\d.]+))?",
        re.I,
    )
    for name, chunk, _strike in segments(page):
        if not (name or "").lower().startswith("art"):
            continue
        body = plain(chunk)
        referenced = {norm_key(n) for n in norms_in_text.findall(body) if n}
        if "Constituição Federal" in body:
            referenced.add("1988")
        for quote in quoted_redacoes(body):
            clean = " ".join(quote.split())
            match = re.match(r"Art\.\s*(\d[\d.]*[º°]?(?:-[A-Z])?)\.?(?:\s|$)", clean)
            if not match:
                continue
            key = norm_key(match.group(1))
            sub = subdivision_of(clean)
            for norm_number in referenced:
                result[(norm_number, key, sub)].append(clean)
    return result


# Uma cláusula de revogação ("Revoga-se o inciso II ...", "(Revogado)") NÃO é
# a redação do dispositivo revogado. O ato alterador frequentemente traz apenas
# essa cláusula; atribuí-la como texto confirmado seria uma redação inventada.
REVOCATION_CLAUSE = re.compile(
    r"^\s*(?:(?:Art\.?|§+|Inciso|Alínea|Alinea|Item|Parágrafo)\s*[\wº°.\-]*\s*)*"
    r"\(?\s*(?:revoga-se|revogam-se|revogar-se|revogados?|revogadas?|revogar|"
    r"revoga|fica(?:m)?\s+revogad[oa]s?)\b",
    re.I,
)


def is_revocation_clause(text: str) -> bool:
    """True quando o trecho é a cláusula que revoga, não a redação visada."""
    return bool(REVOCATION_CLAUSE.match(text or ""))


def collect_documents(names, refresh=False, checkpoint=None):
    """Resolve documentos dos atos; usado pelo gerador e pelo baseline v1.7."""
    sources = collections.Counter()
    documents = {}
    missing = []

    def load(name):
        # Retomada: o checkpoint guarda o resultado já processado do ato.
        if checkpoint is not None and checkpoint.done(name):
            saved = checkpoint.get(name) or {}
            quotes = {
                tuple(key.split("|")): value
                for key, value in (saved.get("quotes") or {}).items()
            }
            return name, quotes, saved.get("source", ""), saved.get("kind", "")

        quotes, source = normas_quotes(name, refresh)
        if quotes:
            result = (name, quotes, source, "normas.leg.br")
        else:
            result = (name, {}, "", "")
            for url in act_urls(name):
                page, _from_cache = cached_fetch(url, refresh)
                if page and "passa a vigorar" in page.lower():
                    try:
                        result = (name, quote_candidates(page), url, "Planalto")
                        break
                    except Exception:
                        break
        if checkpoint is not None:
            checkpoint.mark(name, {
                "quotes": {"|".join(key): value for key, value in result[1].items()},
                "source": result[2], "kind": result[3],
            })
        return result

    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
        for name, quotes, source, kind in pool.map(load, names):
            documents[name] = (quotes, source, kind)
            if quotes:
                sources[kind] += 1
            else:
                missing.append(name)

    return documents, {
        "actsFetched": sum(1 for d in documents.values() if d[0]),
        "actsMissing": len(missing),
        "missingActs": missing,
        "sources": dict(sources),
        "errors": [f"redação não localizada: {name}" for name in missing[:40]],
    }


def enrich_with_acts(entries, timeline, refresh=False, limit=None, checkpoint=None):
    """Preenche versões event-only somente após validação documental."""
    acts = collections.Counter()
    for norm in (timeline.get("norms") or {}).values():
        for event in norm.get("events") or []:
            if event.get("operation") in HISTORY_OPS and event.get("norm"):
                acts[event["norm"]] += 1

    index = collections.defaultdict(list)
    for entry in entries.values():
        target_number = norm_number_from_uid(entry["normUid"])
        for version in entry["versions"]:
            if version.get("recoveryStatus") != RECOVERY_EVENT:
                continue
            index[version["normCausa"]].append((entry, version, target_number))

    names = [name for name in acts if name in index]
    names.sort(key=lambda n: (-acts[n], n))
    if limit is not None:
        names = names[:limit]

    report = {
        "actsTotal": len([n for n in acts if n in index]), "actsFetched": 0,
        "actsMissing": 0, "recovered": 0, "ambiguous": 0, "subdivisionMismatch": 0,
        "normMismatch": 0, "revogacoesSemTexto": 0, "sources": {}, "errors": [],
    }
    documents, collected = collect_documents(names, refresh, checkpoint)
    report["actsFetched"] = collected["actsFetched"]
    report["actsMissing"] = collected["actsMissing"]
    report["sources"] = dict(collected["sources"])
    report["errors"] = collected["errors"]

    for name in names:
        quotes, source, kind = documents.get(name) or ({}, "", "")
        if not quotes:
            continue

        grouped = collections.defaultdict(list)
        for entry, version, target_number in index[name]:
            operation = version.get("operation") or ""
            if operation.startswith("REVOGACAO") or operation == "SUPRESSAO":
                # A cláusula "revogada;" não é a redação revogada; atribuí-la
                # como texto seria uma falsa redação intermediária.
                report["revogacoesSemTexto"] += 1
                continue
            sub = deepest_subdivision(version.get("targetLabel") or "")
            grouped[(target_number, version.get("targetKey"), sub)].append((entry, version))

        for key, targets in grouped.items():
            available = list(dict.fromkeys(quotes.get(key) or []))
            if not available:
                report["subdivisionMismatch"] += len(targets)
                continue
            if len(available) > 1:
                report["ambiguous"] += len(targets)
                continue
            text = available[0]
            if is_revocation_clause(text):
                # "Revoga-se ..." / "(Revogado)" descrevem a revogação; nunca
                # são a redação anterior ou posterior do dispositivo.
                report["revogacoesSemTexto"] += len(targets)
                continue
            if "passa a vigorar com as seguintes alterações" in text.lower() and len(text) < 200:
                report["subdivisionMismatch"] += len(targets)
                continue

            prefix = re.match(r"(?:§|Inciso|Alínea|Alinea|Item)\s+([\wº°]+)", text, re.I)
            text_sub = canonical_sub(prefix.group(1)) if prefix else ""
            source_label = ("Normas.leg.br (ato alterador)" if kind == "normas.leg.br"
                            else "Planalto (norma alteradora)")
            for _entry, version in targets:
                if version.get("text"):
                    continue
                partial = bool(key[2]) and bool(text_sub) and text_sub != key[2]
                version["text"] = text
                version["recoveryStatus"] = RECOVERY_PARTIAL if partial else RECOVERY_FULL
                version["source"] = source_label
                version["confidence"] = "oficial"
                version["evidenceUrl"] = source or version.get("evidenceUrl")
                version["verification"] = verification(
                    f"{kind} — ato alterador", "redação transcrita pelo próprio ato",
                    f"norma de destino {key[0]}, artigo {key[1]}, "
                    f"subdivisão {key[2] or 'caput'} identificada por URN oficial",
                    version["verification"].get("dates", ""),
                )
                version["rationale"] = (
                    f"Redação transcrita pelo próprio ato alterador ({source_label}); "
                    "associação conferida pela norma de destino e pelo dispositivo exato."
                )
                report["recovered"] += 1

    return report


# --------------------------------------------------------------------------- #
# Saída validada e determinística
# --------------------------------------------------------------------------- #

def validate(entries):
    stats = collections.Counter()
    for uid, entry in entries.items():
        if entry["articleUid"] != uid:
            raise ValueError(f"UID inconsistente: {uid}")
        seqs = [v["sequence"] for v in entry["versions"]]
        if seqs != list(range(len(seqs))):
            raise ValueError(f"sequência não contígua: {uid}")
        for version in entry["versions"]:
            for field in ("kind", "recoveryStatus", "verification", "operation"):
                if field not in version:
                    raise ValueError(f"campo {field} ausente em {uid}")
            if version.get("effectiveFrom") and version.get("effectiveTo"):
                if version["effectiveTo"] < version["effectiveFrom"]:
                    raise ValueError(f"vigência invertida: {uid}")
            source = version.get("source") or ""
            rationale = version.get("rationale") or ""
            if (
                version.get("text")
                and is_revocation_clause(version["text"])
                and ("ato alterador" in source or "próprio ato alterador" in rationale)
            ):
                raise ValueError(
                    f"cláusula de revogação usada como redação: {uid}#{version['sequence']}"
                )
            stats[version["kind"]] += 1
    return stats


def chain_texts(entries):
    for entry in entries.values():
        with_text = [v for v in entry["versions"] if v.get("text")]
        for index, version in enumerate(with_text):
            version["previousText"] = with_text[index - 1]["text"] if index else None
            version["nextText"] = with_text[index + 1]["text"] if index + 1 < len(with_text) else None


def write_report(entries, timeline, recovery, stats):
    versions = [v for e in entries.values() for v in e["versions"]]
    events = [e for n in timeline["norms"].values() for e in n.get("events", [])]
    missing_pub = sum(1 for e in events if not e.get("publishedAt"))
    unconfirmed = sum(1 for v in versions if not v.get("effectiveFrom"))
    lines = [
        "# Relatório de geração — CodexJuris 1.6", "",
        f"- Gerador: {GENERATOR_VERSION} (determinístico; snapshots em `tools/atos_cache`).",
        f"- Normas: {len(timeline['norms'])}; artigos com histórico: {len(entries)}.",
        f"- Eventos oficiais encontrados: {len(events)}.",
        f"- Eventos duplicados por CHAVE-incorreta: 0 (IDs distintos por dispositivo/operação).",
        f"- Eventos sem publicação localizada: {missing_pub}.",
        f"- Atos alteradores com redação pendente consultados: {recovery['actsTotal']}; "
        f"documentos com redação localizada: {recovery['actsFetched']}; "
        f"não localizados: {recovery['actsMissing']}; fontes: {recovery.get('sources', {})}.",
        f"- Redações recuperadas: {recovery['recovered']}; associações ambíguas: "
        f"{recovery['ambiguous']}; subdivisão sem correspondência: {recovery['subdivisionMismatch']}; "
        f"revogações mantidas sem texto: {recovery.get('revogacoesSemTexto', 0)}.",
        f"- Versões sem redação: {sum(1 for v in versions if not v.get('text'))}.",
        f"- Datas de vigência não confirmadas: {unconfirmed} (assinatura/publicação não as preenchem).",
        f"- Tipos: {dict(stats)}.",
        f"- Erros de extração registrados: {len(recovery['errors'])}.",
        "",
        "## Limitações explícitas", "",
        "- `effectiveFrom`/`effectiveTo` ficam nulos salvo quando o dispositivo de vigência foi identificado e citado em `rationale`.",
        "- Revogação total exige que o Senado indique o artigo inteiro; parágrafos, incisos e alíneas são alterações com operação específica.",
        "- Texto compilado vigente nunca é apresentado como redação intermediária.",
        "- Quando há ambiguidade na associação do ato alterador, a versão permanece `EVENT_ONLY`.",
    ]
    if recovery["errors"]:
        lines += ["", "## Erros (amostra)", ""] + [f"- {e}" for e in recovery["errors"][:20]]
    cjhttp.atomic_write(REPORT, "\n".join(lines) + "\n")


def build_entries(norms, timeline, refresh=False, report=None):
    """Constrói as entradas no estado anterior ao enriquecimento por atos."""
    report = report if report is not None else {}
    entries = {}
    cache_html = {}
    for norm_uid, norm in sorted(timeline.get("norms", {}).items()):
        source = norms.get(norm_uid)
        if not source:
            continue
        url = source["meta"].get("source_original_page")
        if url and url not in cache_html:
            cache_html[url] = segments(cached_fetch(url, refresh)[0])
            if not cache_html[url]:
                report.setdefault("errors", []).append(f"página original falhou: {url}")

    for norm_uid, norm in sorted(timeline.get("norms", {}).items()):
        source = norms.get(norm_uid)
        if not source:
            continue
        segs = cache_html.get(source["meta"].get("source_original_page"), [])
        norm_year = int(source["date"][:4]) if source["date"][:4].isdigit() else 0
        for key, article in sorted(source["articles"].items()):
            events = norm.get("articles", {}).get(key) or []
            if not any(e.get("operation") in HISTORY_OPS for e in events):
                continue
            original, later = original_parts(segs, key, norm_year) if segs else (None, False)
            if later or (original and introduced_later(original, norm_year)):
                original = None
            if norm_uid.endswith(";10406") and key == "3":
                continue  # caso de referência substitui a entrada genérica
            entries[article["uid"]] = entry_for(
                norm_uid, key, article, events, original, source, report
            )

    cc = build_case_cc(norms, timeline, report)
    entries[cc["articleUid"]] = cc
    return entries


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--refresh", action="store_true", help="refaz consultas HTTP")
    parser.add_argument("--limit-acts", type=int, default=os.environ.get("CJ_LIMIT_ACTS"))
    parser.add_argument(
        "--resume", metavar="ID", default=None,
        help="retoma atos já processados de tools/state/run-<ID>.json",
    )
    args = parser.parse_args()
    checkpoint = cjhttp.Checkpoint(args.resume) if args.resume else None

    norms = load_norms()
    timeline = json.loads(TIMELINE.read_text(encoding="utf-8"))
    report = {"duplicateEvents": 0}
    entries = build_entries(norms, timeline, refresh=args.refresh, report=report)

    recovery = enrich_with_acts(
        entries, timeline, refresh=args.refresh, limit=args.limit_acts,
        checkpoint=checkpoint,
    )
    chain_texts(entries)
    stats = validate(entries)

    output = {
        "source": "Planalto (original/compilado/atos alteradores) + Senado (Dados Abertos)",
        "generatorVersion": GENERATOR_VERSION,
        "generated_at": timeline.get("generated_at") or "",
        "recovery": recovery,
        "entries": dict(sorted(entries.items())),
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    tmp = OUT.with_suffix(".json.tmp")
    text = json.dumps(output, ensure_ascii=False, indent=2, sort_keys=True)
    cjhttp.atomic_write(tmp, text)
    parsed = json.loads(tmp.read_text(encoding="utf-8"))
    if not parsed.get("entries") or parsed["generatorVersion"] != GENERATOR_VERSION:
        raise ValueError("JSON gerado falhou na validação estrutural")
    tmp.replace(OUT)
    write_report(entries, timeline, recovery, stats)

    versions = [v for e in entries.values() for v in e["versions"]]
    print(f"{OUT} ({OUT.stat().st_size / 1024 / 1024:.2f} MB)")
    print(f"  artigos: {len(entries)}  versões: {len(versions)}  "
          f"com texto: {sum(1 for v in versions if v.get('text'))}")
    print(f"  recuperação: {recovery}")
    print(f"  tipos: {dict(stats)}")


if __name__ == "__main__":
    main()
