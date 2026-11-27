#!/usr/bin/env python3
"""Mede a linha de base da v1.7 a partir dos assets da v1.6.

Nenhum número é estimado: todos vêm de `history.json`, `timeline.json` e dos
mesmos coletores determinísticos usados por `fetch_redacoes.py`. A saída é
`docs/BASELINE_V17.md`. Uso: python3 tools/baseline_v17.py
"""

from __future__ import annotations

import collections
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import fetch_redacoes as fr  # noqa: E402

HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"
TIMELINE = ROOT / "app/src/main/assets/senado/timeline.json"
OUT = ROOT / "docs/BASELINE_V17.md"
ACT_DATE = re.compile(r"n[º°]?\s*[\d.]+\s+de\s+(\d{2})/(\d{2})/(\d{4})")


def act_year(name: str) -> int | None:
    match = ACT_DATE.search(name or "")
    return int(match.group(3)) if match else None


def compute() -> dict:
    history = json.loads(HISTORY.read_text(encoding="utf-8"))
    timeline = json.loads(TIMELINE.read_text(encoding="utf-8"))
    # A linha de base é o estado ANTES do enriquecimento da v1.6. Usar o JSON
    # final deixaria de fora atos cujas versões já receberam texto.
    entries = fr.build_entries(fr.load_norms(), timeline)
    final_entries = history["entries"]

    acts = collections.Counter()
    for norm in (timeline.get("norms") or {}).values():
        for event in norm.get("events") or []:
            if event.get("operation") in fr.HISTORY_OPS and event.get("norm"):
                acts[event["norm"]] += 1

    index = collections.defaultdict(list)
    for entry in entries.values():
        target_number = fr.norm_number_from_uid(entry["normUid"])
        for version in entry["versions"]:
            if version.get("recoveryStatus") == fr.RECOVERY_EVENT:
                index[version["normCausa"]].append((entry, version, target_number))

    revocations = collections.Counter()
    for entry in final_entries.values():
        for version in entry["versions"]:
            operation = version.get("operation") or ""
            if operation.startswith("REVOGACAO") and not version.get("text"):
                revocations[entry["normUid"]] += 1

    names = [name for name in acts if name in index]
    names.sort(key=lambda n: (-acts[n], n))
    documents, collected = fr.collect_documents(names)

    missing_recent = []
    missing_old = []
    for name in collected["missingActs"]:
        year = act_year(name)
        (missing_recent if year is not None and year >= 2020 else missing_old).append(name)

    mismatch_op = collections.Counter()
    mismatch_sub = collections.Counter()
    for name, (quotes, _source, _kind) in documents.items():
        if not quotes:
            continue
        for _entry, version, target_number in index[name]:
            operation = version.get("operation") or ""
            if operation.startswith("REVOGACAO") or operation == "SUPRESSAO":
                continue
            sub = fr.deepest_subdivision(version.get("targetLabel") or "")
            key = (target_number, version.get("targetKey"), sub)
            if not (quotes.get(key) or []):
                mismatch_op[operation] += 1
                mismatch_sub[sub or "caput"] += 1

    return {
        # Data-base fixa do plano v1.7: a medição não muda a cada execução.
        "generated_at": "2026-11-27T00:00:00+00:00",
        "actsTotal": len(names),
        "actsFetched": collected["actsFetched"],
        "actsMissing": collected["actsMissing"],
        "missingRecent": len(missing_recent),
        "missingOld": len(missing_old),
        "missingRecentList": missing_recent,
        "missingActs": collected["missingActs"],
        "revocationsWithoutText": sum(revocations.values()),
        "revocationsReport": history["recovery"].get("revogacoesSemTexto", 0),
        "revocationsByNorm": dict(revocations.most_common()),
        "mismatchTotal": sum(mismatch_op.values()),
        "mismatchByOperation": dict(mismatch_op.most_common()),
        "mismatchBySubdivision": dict(mismatch_sub.most_common()),
        "recovery": history["recovery"],
    }


def render(data: dict) -> str:
    lines = [
        "# Linha de base v1.7 — medidas sobre os assets da v1.6", "",
        f"- Medido em: `{data['generated_at']}`.",
        "- Reprodução: `python3 tools/baseline_v17.py` (somente leitura dos assets; "
        "usa os snapshots locais em `tools/atos_cache`).",
        "- Metodologia: mesmas funções de `fetch_redacoes.py` "
        "(`collect_documents`, `deepest_subdivision`), sem promover versão alguma.",
        "", "## Atos alteradores sem documento", "",
        f"- Total de atos com versão `EVENT_ONLY`: **{data['actsTotal']}**.",
        f"- Documento localizado: **{data['actsFetched']}**.",
        f"- Sem documento: **{data['actsMissing']}**.",
        f"- Desse total, com data do ato **>= 2020-01-01**: **{data['missingRecent']}** "
        "(janela potencial do INLABS).",
        f"- Anteriores a 2020: **{data['missingOld']}** (dependem das coleções históricas).",
        "", "### Atos sem documento na janela recente", "",
    ]
    lines += [f"- {name}" for name in data["missingRecentList"]] or ["- (nenhum)"]
    lines += [
        "", "## Revogações sem texto", "",
        f"- Versões de revogação sem texto no JSON final: **{data['revocationsWithoutText']}**.",
        f"- Contador `recovery.revogacoesSemTexto` do gerador: **{data['revocationsReport']}** "
        "(conta apenas atos com documento localizado; as duas medidas não são intercambiáveis).", "",
        "| Norma (UID) | Versões |", "|---|---:|",
    ]
    for uid, count in data["revocationsByNorm"].items():
        lines.append(f"| {uid} | {count} |")
    lines += [
        "", "## Subdivisões sem correspondência", "",
        f"- Total recalculado: **{data['mismatchTotal']}**.", "",
        "| Operação | Casos |", "|---|---:|",
    ]
    for op, count in data["mismatchByOperation"].items():
        lines.append(f"| {op} | {count} |")
    lines += ["", "| Subdivisão | Casos |", "|---|---:|"]
    for sub, count in data["mismatchBySubdivision"].items():
        lines.append(f"| {sub} | {count} |")
    lines += [
        "", "## Verificação das referências canônicas (27/11/2026)", "",
        "- OpenAPI do Senado `4.1.3.120`, obtido pelo `configUrl` publicado na própria "
        "Swagger UI (`/dadosabertos/v3/api-docs/swagger-config` → `/dadosabertos/v3/api-docs`):",
        "  - `GET /dadosabertos/legislacao/lista`, `/urn`, `/{codigo}`, "
        "`/{tipo}/{numdata}/{anoseq}`, `/tiposVide` — **ativos**.",
        "  - `GET /dadosabertos/materia/atualizadas` e "
        "`/dadosabertos/materia/atualizacoes/{codigo}` — **(DEPRECATED)**. "
        "A própria especificação indica como substitutos "
        "`/dadosabertos/processo` e `/dadosabertos/processo/{id}`.",
        "  - Na rota sucessora `GET /dadosabertos/processo` os parâmetros "
        "`numdias` (máximo 30) e `alteracao` (com `numdias`) existem e cobrem o "
        "caso de uso 'matérias atualizadas nos últimos dias'. "
        "Há também `dataInicioApresentacao`/`dataFimApresentacao`, "
        "`tipoNorma`/`numeroNorma`/`anoNorma` e `termo`.",
        "  - Limite declarado na especificação: acima de **10 requisições/segundo** "
        "o serviço pode responder HTTP 429; evitar horários exatos e picos.",
        "- Repositório oficial INLABS (Imprensa Nacional): edições completas em PDF e XML, "
        "livres desde 01/01/2020; disponíveis na ferramenta por uma **janela móvel de ~4 meses**. "
        "Períodos anteriores exigem as coleções de Dados Abertos da Imprensa Nacional.",
        "- Projeto LexML: documentação confirma a 'Parte 4 – Coleta de Metadados'. "
        "A URL exata do serviço OAI-PMH ainda não foi confirmada nesta medição e "
        "fica como pendência da Fase C (não inventar endpoint).",
        "", "## Pendências que não dependem de código", "",
        "1. Fase F: decisão do dono do projeto sobre jurisprudência (ADR-001).",
        "2. Fase C: confirmar na documentação do LexML a URL do OAI-PMH antes de implementar.",
        "3. Fase B: confirmar se as coleções históricas do DOU cobrem os atos anteriores a 2020.",
        "",
    ]
    return "\n".join(lines)


def main() -> None:
    data = compute()
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(render(data), encoding="utf-8")
    print(
        f"{OUT}: atos sem documento {data['actsMissing']} "
        f"(>=2020: {data['missingRecent']}, <2020: {data['missingOld']}); "
        f"revogações sem texto {data['revocationsWithoutText']}; "
        f"mismatches {data['mismatchTotal']}"
    )


if __name__ == "__main__":
    main()
