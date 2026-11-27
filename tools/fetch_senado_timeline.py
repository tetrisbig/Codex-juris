#!/usr/bin/env python3
"""Gera a linha do tempo legislativa a partir dos Dados Abertos do Senado.

v1.6: cada dispositivo afetado é preservado com sua subdivisão exata
(`nomeDispositivo` do campo `disps`), cada operação recebe identificador estável
e as datas de assinatura e publicação são campos distintos. A deduplicação não
elimina operações diferentes realizadas pelo mesmo ato na mesma data.

O app roda 100% offline. Este script roda em tempo de build e usa um snapshot
local em `tools/senado_cache/` quando presente; `--refresh` atualiza o snapshot.
Com o mesmo snapshot e a mesma versão do gerador, o JSON é idêntico.
"""

import argparse
import hashlib
import json
import re
import time
import urllib.parse
import urllib.request
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LAWS = ROOT / "app/src/main/assets/laws"
CACHE = ROOT / "tools/senado_cache"
OUT = ROOT / "app/src/main/assets/senado/timeline.json"
API = "https://legis.senado.leg.br/dadosabertos/legislacao"
GENERATOR_VERSION = "1.6"

ARTICLE = re.compile(r"^Art\.?\s*([0-9][0-9.]*)\s*[º°]?\s*(?:-\s*([A-Z]))?", re.I)
DECLARATION = re.compile(r"\s*\((?:Declaração|Declaracao)[^)]*\)\s*$", re.I)

NOTE_MAP = {
    "Declaração de Alteração Permanente": "Alteração permanente",
    "Declaração de Alteração Provisória": "Alteração provisória",
    "Declaração de Regulamentação Permanente de Norma": "Regulamentação",
    "Declaração de Regulamentação Provisória de Norma": "Regulamentação provisória",
    "Declaração de Legislação Correlata": "Legislação correlata",
    "Declaração de Constitucionalidade": "Constitucionalidade",
    "Declaração de Interpretação conforme a Constituição": "Interpretação conforme",
}

# Fallback apenas para as normas já embarcadas que não declaram o tipo no
# frontmatter. Normas novas devem informar senado_tipo/senado_numero/senado_ano.
LEGACY = {
    "codigo-civil-lei-10406-2002.md": ("LEI", "10406", "2002"),
    "codigo-de-defesa-do-consumidor-lei-8078-1990.md": ("LEI", "8078", "1990"),
    "codigo-de-processo-civil-lei-13105-2015.md": ("LEI", "13105", "2015"),
    "codigo-penal-del-2848-1940.md": ("DEL", "2848", "1940"),
    "codigo-tributario-nacional-lei-5172-1966.md": ("LEI", "5172", "1966"),
    "consolidacao-das-leis-do-trabalho-clt-del-5452-1943.md": ("DEL", "5452", "1943"),
    "constituicao-1988.md": ("CON", None, "1988"),
    "estatuto-da-crianca-e-do-adolescente-lei-8069-1990.md": ("LEI", "8069", "1990"),
}


def fetch_json(url: str):
    req = urllib.request.Request(
        url,
        headers={
            "Accept": "application/json",
            "User-Agent": "CodexJuris-build/1.6 (+offline vade mecum)",
        },
    )
    with urllib.request.urlopen(req, timeout=90) as response:
        return json.loads(response.read().decode("utf-8"))


def as_list(value):
    if value is None:
        return []
    return value if isinstance(value, list) else [value]


def frontmatter(path: Path) -> dict:
    raw = path.read_text(encoding="utf-8")
    meta = {}
    if raw.startswith("---"):
        end = raw.find("\n---", 3)
        if end > 0:
            for line in raw[3:end].splitlines():
                pos = line.find(":")
                if pos <= 0:
                    continue
                key, value = line[:pos].strip(), line[pos + 1 :].strip()
                if len(value) >= 2 and value[0] == value[-1] == '"':
                    value = value[1:-1]
                meta[key] = value
    return meta


def manifest():
    """Manifesto dinâmico: qualquer norma com identificador LexML e metadados
    do Senado informados no frontmatter entra no gerador (não há limite de 8)."""
    result = []
    for path in sorted(LAWS.glob("*.md")):
        meta = frontmatter(path)
        uid = meta.get("identifier")
        if not uid:
            continue
        senado = (
            meta.get("senado_tipo"),
            meta.get("senado_numero") or None,
            meta.get("senado_ano"),
        )
        if not all(senado):
            senado = LEGACY.get(path.name)
        if not senado:
            continue
        result.append((path, uid, senado, meta))
    return result


def cache_path(tipo: str, numero, ano: str) -> Path:
    key = f"{tipo}-{numero or '0'}-{ano}"
    return CACHE / f"{key}.json"


def document_detail(tipo, numero, ano, refresh=False):
    path = cache_path(tipo, numero, ano)
    if path.exists() and not refresh:
        return json.loads(path.read_text(encoding="utf-8"))
    query = {"tipo": tipo, "ano": ano}
    if numero:
        query["numero"] = numero
    listing = fetch_json(f"{API}/lista.json?{urllib.parse.urlencode(query)}")
    documents = as_list((listing.get("ListaDocumento") or {}).get("documentos", {}).get("documento"))
    if not documents:
        raise RuntimeError(f"Senado não encontrou {tipo} {numero}/{ano}")
    doc_id = documents[0]["id"]
    detail = fetch_json(f"{API}/{doc_id}")
    CACHE.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(detail, ensure_ascii=False, indent=1), encoding="utf-8")
    return detail


def iso_date(value: str) -> str:
    if not value:
        return ""
    for fmt in ("%d/%m/%Y", "%Y-%m-%d"):
        try:
            return datetime.strptime(value.strip(), fmt).strftime("%Y-%m-%d")
        except ValueError:
            pass
    return ""


def date_from_url(url: str) -> str:
    match = re.search(r"[?&]data=(\d{2})%2[Ff](\d{2})%2[Ff](\d{4})", url or "")
    if not match:
        match = re.search(r"[?&]data=(\d{2})/(\d{2})/(\d{4})", url or "")
    if not match:
        return ""
    return f"{match.group(3)}-{match.group(2)}-{match.group(1)}"


def clean_note(text: str) -> str:
    note = DECLARATION.sub("", (text or "").strip())
    return NOTE_MAP.get(note, note)[:120]


def relevant(note: str) -> bool:
    text = (note or "").lower()
    return "correlat" not in text and "vetad" not in text


def article_key(name: str) -> str:
    match = ARTICLE.match((name or "").strip())
    if not match:
        return ""
    digits = match.group(1).replace(".", "")
    return f"{digits}-{match.group(2).upper()}" if match.group(2) else digits


def target_label(name: str) -> str:
    """Nome exato do dispositivo no Senado, sem o colchete da norma de origem."""
    text = (name or "").split("[", 1)[0].strip()
    return re.sub(r"\s+", " ", text)


def operation(note: str, label: str) -> str:
    text = (note or "").lower()
    specific = re.findall(r"(alínea|alinea|item|inciso|parágrafo|paragraph|§|caput)", label.lower())
    if "revoga" in text:
        if "parte do texto" in text:
            # O próprio Senado declara revogação parcial, ainda que o rótulo
            # não identifique a subdivisão.
            for token, op in (
                ("alínea", "REVOGACAO_ALINEA"), ("alinea", "REVOGACAO_ALINEA"),
                ("item", "REVOGACAO_ITEM"), ("inciso", "REVOGACAO_INCISO"),
                ("parágrafo", "REVOGACAO_PARAGRAFO"), ("paragraph", "REVOGACAO_PARAGRAFO"),
                ("§", "REVOGACAO_PARAGRAFO"),
            ):
                if token in label.lower():
                    return op
            return "REVOGACAO_PARCIAL"
        if not specific:
            return "REVOGACAO_TOTAL"
        # Prioridade da unidade mais específica, independentemente da ordem em
        # que aparece no rótulo ("Art. 12, § 4, Inciso 2, Alínea a").
        for token, op in (
            ("alínea", "REVOGACAO_ALINEA"), ("alinea", "REVOGACAO_ALINEA"),
            ("item", "REVOGACAO_ITEM"), ("inciso", "REVOGACAO_INCISO"),
            ("parágrafo", "REVOGACAO_PARAGRAFO"), ("paragraph", "REVOGACAO_PARAGRAFO"),
            ("§", "REVOGACAO_PARAGRAFO"),
        ):
            if token in label.lower():
                return op
        return "REVOGACAO_PARCIAL"
    if "supress" in text or "suprim" in text:
        return "SUPRESSAO"
    if "renumer" in text:
        return "RENUMERACAO"
    if "inclu" in text or "acrésc" in text or "acresc" in text:
        return "INCLUSAO"
    if "reda" in text or "altera" in text or "modific" in text or "substitu" in text or "revis" in text:
        # Alteração sem texto integral disponível continua sendo uma alteração;
        # a situação da redação é controlada no history.json.
        return "REDACAO"
    return "OUTRO"


def stable_id(norm_uid, key, label, norm, op, date, ref):
    raw = "|".join([norm_uid, key, label, norm, op, date, ref])
    return hashlib.sha1(raw.encode("utf-8")).hexdigest()[:16]


def make_event(norm_uid, key, label, norm, note, signed, published, url, ref):
    note = clean_note(note)
    if not norm or not relevant(note):
        return None
    op = operation(note, label)
    return {
        "id": stable_id(norm_uid, key, label, norm, op, signed, ref or url),
        "date": signed,
        "signedAt": signed or None,
        "publishedAt": published or date_from_url(url) or None,
        "norm": norm,
        "note": note,
        "operation": op,
        "targetKey": key,
        "targetLabel": label,
        "url": url or "",
    }


def build_norm(path, uid, senado, meta, refresh=False):
    tipo, numero, ano = senado
    detail = document_detail(tipo, numero, ano, refresh)
    docs = as_list((detail.get("DetalheDocumento") or {}).get("documentos", {}).get("documento"))
    if not docs:
        raise RuntimeError(f"Documento vazio para {tipo} {numero}/{ano}")
    doc = docs[0]
    ident = doc.get("identificacao") or {}

    vides = as_list((doc.get("vides") or {}).get("vide"))
    vides_by_code = {}
    for vide in vides:
        code = vide.get("codnormaposterior") or ""
        if not code:
            continue
        vides_by_code[code] = vide

    events = {}
    vides_out = []

    def add(event):
        if not event:
            return
        events[event["id"]] = event

    def from_vide(vide, device, comment):
        norm = (vide.get("nomeNormaPosterior") or "").strip()
        signed = iso_date(vide.get("datAssinatura") or "")
        if not signed:
            found = re.search(r"(\d{2})/(\d{2})/(\d{4})", norm)
            if found:
                signed = f"{found.group(3)}-{found.group(2)}-{found.group(1)}"
        return make_event(
            uid, article_key(device), target_label(device), norm, comment, signed,
            iso_date(vide.get("datapub") or ""), vide.get("urlPubOficial") or "",
            vide.get("codnormaposterior") or "",
        )

    for vide in vides:
        event = from_vide(vide, "", vide.get("comentario") or "")
        if event:
            vides_out.append(event)

    # Dispositivos atingidos: nomeDispositivo traz a subdivisão exata.
    for disp in as_list((doc.get("disps") or {}).get("disp")):
        device = disp.get("nomeDispositivo") or ""
        key = article_key(device)
        if not key:
            continue
        label = target_label(device)
        for ref in as_list((disp.get("refs") or {}).get("ref")):
            vide = vides_by_code.get(ref.get("codNormaPosterior") or "", {})
            add(from_vide(vide, device, ref.get("comentario") or ""))

    # Itens das normas posteriores complementam os dispositivos indexados.
    for vide in vides:
        for item in as_list((vide.get("itens") or {}).get("item")):
            device = item.get("dispositivo") or ""
            if not article_key(device):
                continue
            add(from_vide(vide, device, item.get("comentario") or vide.get("comentario") or ""))

    ordered = sorted(
        events.values(),
        key=lambda e: (e.get("date") or "0000-00-00", e.get("norm") or "",
                       e.get("targetLabel") or "", e.get("operation") or "", e["id"]),
        reverse=True,
    )
    by_article = {}
    for event in ordered:
        by_article.setdefault(event["targetKey"], []).append(event)

    dates = [d.get("dataAtualizacao", "")[:10] for d in docs]
    return uid, {
        "senado_id": str(docs[0].get("id") or ""),
        "norma": ident.get("norma") or (meta.get("title") or path.stem),
        "url": ident.get("urlDocumento") or "",
        "vides": sorted(vides_out, key=lambda e: (e.get("date") or "", e["id"]), reverse=True),
        "articles": by_article,
        "events": ordered,
    }, [d for d in dates if d]


def validate(result):
    seen = set()
    for uid, norm in result["norms"].items():
        for event in norm.get("events", []):
            if event["id"] in seen:
                raise ValueError(f"evento duplicado: {event['id']}")
            seen.add(event["id"])
            for field in ("targetKey", "operation", "norm"):
                if not event.get(field):
                    raise ValueError(f"evento {event['id']} sem {field}")
        for key, events in norm.get("articles", {}).items():
            for event in events:
                if event["targetKey"] != key or event["id"] not in seen:
                    raise ValueError(f"evento de artigo inconsistente: {key}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--refresh", action="store_true", help="atualiza o snapshot local")
    args = parser.parse_args()

    result = {
        "source": "Senado Federal — Dados Abertos Legislativos",
        "source_url": API,
        "generator_version": GENERATOR_VERSION,
        "norms": {},
    }
    all_dates = []
    for path, uid, senado, meta in manifest():
        uid, norm, dates = build_norm(path, uid, senado, meta, args.refresh)
        result["norms"][uid] = norm
        all_dates.extend(dates)
        print(
            f"{path.name:56} eventos={len(norm['events']):5} "
            f"artigos={len(norm['articles']):4} vides={len(norm['vides']):4}"
        )
        if not args.refresh:
            time.sleep(0.2)

    result["generated_at"] = max(all_dates) if all_dates else ""
    validate(result)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(result, ensure_ascii=False, separators=(",", ":"), sort_keys=True)
    OUT.write_text(text, encoding="utf-8")
    print(f"\n{OUT} ({OUT.stat().st_size / 1024:.1f} KB), {len(result['norms'])} normas")


if __name__ == "__main__":
    main()
