#!/usr/bin/env python3
"""Fase C — matching reforçado, sem promover redação alguma.

C1 usa `target_normalizer`; C3 usa declarações oficiais do Senado (`vides`);
C4 reclassifica as 564 subdivisões sem correspondência contra o texto compilado
atual; C5 gera dossiês de quarentena; C6 recalcula contadores com a mesma
metodologia da linha de base.

Este script é somente leitura dos assets: nunca altera `history.json`.
Uso: `python3 tools/matching_c.py`
"""

from __future__ import annotations

import collections
import json
import re
import sys
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import fetch_redacoes as fr  # noqa: E402
from connectors_senado import DocumentoCru, extrair_vides, tipos_declaracao  # noqa: E402
from target_normalizer import normalize_target  # noqa: E402

HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"
TIMELINE = ROOT / "app/src/main/assets/senado/timeline.json"
FIXTURE_NORMA = ROOT / "tools/tests/fixtures/senado_norma.json"
FIXTURE_TIPOS = ROOT / "tools/tests/fixtures/senado_tipos_vide.json"
SUMMARY = ROOT / "tools/state/matching_c_summary.json"
QUARANTINE_JSON = ROOT / "tools/state/quarentina_c.json"
QUARANTINE_MD = ROOT / "docs/QUARENTINA_C.md"
AMOSTRA = 30


def nome_key(value: str) -> str:
    """Chave de comparação de nome de norma, sem inventar equivalências."""
    clean = (value or "").replace("º", "").replace("°", "")
    text = unicodedata.normalize("NFKD", clean)
    text = "".join(ch for ch in text if not unicodedata.combining(ch)).lower()
    text = re.sub(r"[^a-z0-9]+", " ", text)
    text = text.replace(" n ", " ").replace("lei n", "lei")
    return re.sub(r"\s+", " ", text).strip()


def marcador_presente(texto: str, sub: str) -> bool:
    """Verifica se o marcador da subdivisão aparece no texto compilado atual."""
    if not sub or not texto:
        return False
    if sub == "caput":
        return True
    patterns = [
        # Texto compilado usa ordinador (§ 3º); o marcador extraído é só "3".
        rf"§\s*{re.escape(sub)}\s*(?:º|°)?\b",
        rf"\b{re.escape(sub)}[.)]\s",
        rf"\b{re.escape(sub)}\s+[A-ZÀ-Ý]",
    ]
    return any(re.search(p, texto, re.I) for p in patterns)


def carregar_catalogo(timeline: dict) -> dict[str, dict]:
    catalog: dict[str, dict] = {}
    for uid, norm in (timeline.get("norms") or {}).items():
        catalog[uid] = {
            "nome": norm.get("norma") or "",
            "numero": fr.norm_number_from_uid(uid),
            # `articles` é um mapa {numero_do_artigo: [eventos]}, não uma lista.
            "artigos": {str(chave) for chave in (norm.get("articles") or {}).keys()},
            "vides": norm.get("vides") or [],
        }
    return catalog


def indice_declaracoes(timeline: dict) -> dict[str, list[dict]]:
    """Aresta formal: norma posterior -> (norma alterada, dispositivo, evidência)."""
    index: dict[str, list[dict]] = collections.defaultdict(list)
    for uid, norm in (timeline.get("norms") or {}).items():
        for vide in norm.get("vides") or []:
            nome = (vide.get("norm") or "").strip()
            if not nome:
                continue
            index[nome_key(nome)].append({
                "normaAlterada": uid,
                "dispositivo": vide.get("targetLabel") or "",
                "comentario": vide.get("note") or "",
                "evidencia": vide.get("url") or "",
                "origem": "senado-timeline-vides",
            })
    fixture = json.loads(FIXTURE_NORMA.read_text(encoding="utf-8"))
    doc = DocumentoCru(
        referencia="fixture-senado-norma", bytes=json.dumps(fixture).encode("utf-8"),
        mime_type="application/json", url="", fetched_at="", status="OK",
    )
    for edge in extrair_vides(doc):
        nome = edge["normaPosterior"]
        if not nome:
            continue
        for item in edge["itens"] or [{}]:
            index[nome_key(nome)].append({
                "normaAlterada": "urn:lex:br:federal:lei:2002-01-10;10406",
                "dispositivo": item.get("dispositivo") or "",
                "comentario": item.get("comentario") or edge["comentario"],
                "evidencia": edge["urlPubOficial"],
                "origem": "senado-legislacao-detail-fixture",
            })
    return index


def amostrar_event_only(history: dict) -> list[dict]:
    itens = []
    for entry in history["entries"].values():
        for version in entry["versions"]:
            if version.get("recoveryStatus") == fr.RECOVERY_EVENT and version.get("normCausa"):
                itens.append((version.get("eventId") or "", entry, version))
    itens.sort(key=lambda item: item[0])
    return [{"eventId": eid, "entry": entry, "version": version}
            for eid, entry, version in itens[:AMOSTRA]]


def avaliar_amostra(history: dict, catalog: dict, declaracoes: dict) -> tuple[list[dict], dict]:
    dossies = []
    reducoes = []
    for item in amostrar_event_only(history):
        entry, version = item["entry"], item["version"]
        nome = nome_key(version["normCausa"])
        edges = declaracoes.get(nome) or []
        permitidos = {e["normaAlterada"] for e in edges if e["normaAlterada"] in catalog}
        artigo = str(version.get("targetKey") or "")
        com_artigo = {
            uid for uid in permitidos if not artigo or artigo in catalog[uid]["artigos"]
        }
        base = len(catalog)
        reducao = (base - len(com_artigo)) / base if base else None
        if entry["normUid"] in com_artigo:
            situacao = "coberto_por_declaracao_oficial"
        elif not com_artigo:
            situacao = "sem_declaracao_oficial"
        else:
            situacao = "alvo_fora_da_declaracao"
        reducoes.append(reducao if reducao is not None else 0.0)
        dossies.append({
            "eventId": version.get("eventId"),
            "ato": version.get("normCausa"),
            "alvoAtual": entry["normUid"],
            "targetKey": version.get("targetKey"),
            "targetLabel": version.get("targetLabel"),
            "candidatosOficiais": sorted(com_artigo),
            "evidencias": sorted({e["evidencia"] for e in edges if e["evidencia"]})[:4],
            "situacao": situacao,
        })
    media = sum(reducoes) / len(reducoes) if reducoes else 0.0
    return dossies, {"amostra": len(dossies), "reducaoMediaCandidatos": round(media, 4)}


def reclassificar_mismatches(history: dict) -> tuple[list[dict], dict]:
    timeline = json.loads(TIMELINE.read_text(encoding="utf-8"))
    entries_base = fr.build_entries(fr.load_norms(), timeline)
    index = collections.defaultdict(list)
    for entry in entries_base.values():
        numero = fr.norm_number_from_uid(entry["normUid"])
        for version in entry["versions"]:
            if version.get("recoveryStatus") == fr.RECOVERY_EVENT:
                index[version["normCausa"]].append((entry, version, numero))
    nomes = sorted(name for name in index if name)
    documents, _ = fr.collect_documents(nomes)

    resultados = []
    for name, (quotes, _source, _kind) in documents.items():
        if not quotes:
            continue
        for entry, version, numero in index[name]:
            operation = version.get("operation") or ""
            if operation.startswith("REVOGACAO") or operation == "SUPRESSAO":
                continue
            sub = fr.deepest_subdivision(version.get("targetLabel") or "")
            key = (numero, version.get("targetKey"), sub)
            if (quotes.get(key) or []):
                continue
            final = (history["entries"].get(entry.get("articleUid")) or {}).get("current") or {}
            texto = final.get("text") or ""
            chave = normalize_target(version.get("targetLabel") or "")
            artigo_normalizado = chave.split("|", 1)[0].removeprefix("A:") if chave else ""
            artigo_oficial = str(version.get("targetKey") or "")
            if artigo_normalizado and artigo_normalizado != artigo_oficial:
                classe = "quarentena_divergencia_artigo"
                razao = f"rotulo indica artigo {artigo_normalizado}; evento registra {artigo_oficial}"
            elif marcador_presente(texto, sub):
                classe = "reenquadrado_marcador_presente"
                razao = f"marcador da subdivisao '{sub or 'caput'}' presente no texto compilado atual"
            else:
                classe = "permanece_sem_correspondencia"
                razao = (f"marcador '{sub or 'caput'}' ausente no texto compilado atual; "
                         "texto atual nao prova inexistencia historica")
            resultados.append({
                "eventId": version.get("eventId"),
                "ato": version.get("normCausa"),
                "normUid": entry.get("normUid"),
                "articleUid": entry.get("articleUid"),
                "targetKey": artigo_oficial,
                "targetLabel": version.get("targetLabel"),
                "targetKeyCanonica": chave,
                "subdivisao": sub or "caput",
                "operacao": operation,
                "classe": classe,
                "razao": razao,
                "evidencia": version.get("evidenceUrl") or "",
            })
    contagem = collections.Counter(r["classe"] for r in resultados)
    return resultados, {
        "total": len(resultados),
        "reenquadrados": contagem["reenquadrado_marcador_presente"],
        "permanecem": contagem["permanece_sem_correspondencia"],
        "divergenciaArtigo": contagem["quarentena_divergencia_artigo"],
    }


def contar_rotulos(history: dict, timeline: dict) -> dict:
    rotulos = set()
    for entry in history["entries"].values():
        for version in entry["versions"]:
            if version.get("targetLabel"):
                rotulos.add(version["targetLabel"])
    for norm in (timeline.get("norms") or {}).values():
        for event in norm.get("events") or []:
            if event.get("targetLabel"):
                rotulos.add(event["targetLabel"])
    grupos = collections.defaultdict(list)
    for rotulo in sorted(rotulos):
        grupos[normalize_target(rotulo)].append(rotulo)
    colisoes = dict(sorted(
        (chave, sorted(valores)) for chave, valores in grupos.items() if len(valores) > 1
    ))
    return {
        "rotulosDistintos": len(rotulos),
        "semChave": sum(1 for r in rotulos if normalize_target(r) is None),
        "idempotentes": sum(1 for r in rotulos if normalize_target(r)
                            and normalize_target(normalize_target(r)) == normalize_target(r)),
        "chavesColididas": len(colisoes),
        "exemplosColisao": dict(list(colisoes.items())[:5]),
    }


def render_quarentina(dossies: list[dict]) -> str:
    linhas = [
        "# Fila de revisão — Fase C (v1.7)", "",
        "- Gerado por `python3 tools/matching_c.py`; **somente leitura** dos assets.",
        "- Nenhum item desta fila é redação confirmada: o `recoveryStatus` permanece `EVENT_ONLY`.",
        f"- Dossiês completos: `tools/state/quarentina_c.json` ({len(dossies)} itens).",
        "", "| Evento | Ato | Alvo | Rótulo | Situação / classe | Evidência |",
        "|---|---|---|---|---|---|",
    ]
    for item in dossies[:120]:
        situacao = item.get("situacao") or item.get("classe") or ""
        razao = item.get("razao") or ""
        celula = f"{situacao}" + (f" — {razao}" if razao else "")
        evidencia = item.get("evidencia") or (item.get("evidencias") or [""])[0]
        linhas.append(
            f"| `{item.get('eventId') or ''}` | {item.get('ato') or ''} | "
            f"{item.get('targetKey') or ''} | {item.get('targetLabel') or ''} | "
            f"{celula} | {evidencia} |"
        )
    if len(dossies) > 120:
        linhas += ["", f"(mais {len(dossies) - 120} dossiês no JSON; a amostra acima é determinística)"]
    linhas += [
        "", "## Regras da fila", "",
        "- `sem_declaracao_oficial`: nenhuma `vide` do Senado registra o ato como alterador; "
        "candidatos são descartados, não confirmados.",
        "- `alvo_fora_da_declaracao`: a declaração oficial existe, mas aponta outra norma; "
        "a associação atual não é confirmada.",
        "- `permanece_sem_correspondencia`: a subdivisão não foi encontrada no texto compilado "
        "atual; isso não prova que ela nunca existiu.",
        "- `quarentena_divergencia_artigo`: o rótulo e `targetKey` divergem; revisão humana obrigatória.",
        "",
    ]
    return "\n".join(linhas)


def main() -> None:
    history = json.loads(HISTORY.read_text(encoding="utf-8"))
    timeline = json.loads(TIMELINE.read_text(encoding="utf-8"))
    catalogo = carregar_catalogo(timeline)
    declaracoes = indice_declaracoes(timeline)

    rotulos = contar_rotulos(history, timeline)
    amostra, metrica_amostra = avaliar_amostra(history, catalogo, declaracoes)
    mismatches, metrica_mismatches = reclassificar_mismatches(history)

    tipos = tipos_declaracao(DocumentoCru(
        referencia="tiposVide", bytes=FIXTURE_TIPOS.read_bytes(), mime_type="application/json",
        url="", fetched_at="", status="OK",
    ))
    quarentena = []
    for item in amostra:
        if item["situacao"] != "coberto_por_declaracao_oficial":
            quarentena.append({
                "origem": "C3", **item,
                "razao": "assinatura pendente: declaracao oficial ausente ou divergente",
            })
    for item in mismatches:
        if item["classe"].startswith("quarentena") or item["classe"] == "permanece_sem_correspondencia":
            quarentena.append({"origem": "C4", **item})

    status = collections.Counter(
        v.get("recoveryStatus") for e in history["entries"].values() for v in e["versions"]
    )
    resumo = {
        "executadoEm": "2026-11-27",
        "modo": "offline (assets e fixtures locais; nenhuma promocao de redacao)",
        "C1": rotulos,
        "C2": {
            "lexmlOai": "LACUNA_EXPLICITA",
            "motivo": "Parte 4 oficial descreve OAI-PMH, mas nao publica URL base viva",
            "substitutoTemporario": "declaracoes oficiais do Senado (tiposVide/vides)",
            "tiposDeclaracaoCatalogados": len(tipos),
        },
        "C3": metrica_amostra,
        "C4": metrica_mismatches,
        "C5": {"dossies": len(quarentena)},
        "C6": {
            "status": dict(status),
            "recovery": history.get("recovery") or {},
            "alteracoesEmHistory": 0,
        },
        "aprovado": rotulos["semChave"] == 0 and rotulos["idempotentes"] == rotulos["rotulosDistintos"]
        and metrica_mismatches["total"] == 564,
    }
    SUMMARY.parent.mkdir(parents=True, exist_ok=True)
    SUMMARY.write_text(json.dumps(resumo, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    QUARANTINE_JSON.write_text(
        json.dumps(quarentena, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8"
    )
    QUARANTINE_MD.write_text(render_quarentina(quarentena), encoding="utf-8")
    print(json.dumps({
        "aprovado": resumo["aprovado"], "rotulos": rotulos["rotulosDistintos"],
        "amostraC3": metrica_amostra, "mismatchesC4": metrica_mismatches,
        "quarentena": len(quarentena), "resumo": str(SUMMARY),
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
