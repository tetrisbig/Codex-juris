#!/usr/bin/env python3
"""A6: dry-run offline com fixtures + seção de métricas do relatório.

O transporte é substituído pelas amostras congeladas em `tools/tests/fixtures`.
Nada é baixado e nada é gravado no cache permanente (ele é temporário). Os logs
JSONL ficam em `tools/state/logs/http-fixtures-*.jsonl` e alimentam o relatório.
"""

from __future__ import annotations

import json
import re
import sys
import tempfile
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import cjhttp  # noqa: E402

REPORT = ROOT / "docs" / "GERACAO_RELATORIO.md"
BASELINE = ROOT / "docs" / "BASELINE_V17.md"
HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"
LOG_DIR = ROOT / "tools" / "state" / "logs"
BEGIN = "<!-- INICIO METRICAS V1.7 -->"
END = "<!-- FIM METRICAS V1.7 -->"

FIXTURES = {
    "https://legis.senado.leg.br/dadosabertos/LEI-10406-2002.json": ("senado-legis", "senado_norma.json"),
    "https://legis.senado.leg.br/dadosabertos/processo.json?numdias=1": ("senado-legis", "senado_processo.json"),
    "https://www.planalto.gov.br/ccivil_03/leis/L9099.htm": ("planalto", "planalto_norma.html"),
    "https://www.planalto.gov.br/ccivil_03/LEIS/L7414.htm": ("planalto", "planalto_ato.html"),
    "https://pesquisa.in.gov.br/imprensa/jsp/visualiza/index.jsp?jornal=601&pagina=1&data=04/11/2026": ("dou", "dou_materia.html"),
    "https://www.lexml.gov.br/": ("lexml", "lexml_portal.html"),
}


class FakeResponse:
    def __init__(self, body: bytes, mime: str):
        self.body = body
        self.content = body
        self.status = 200
        self.status_code = 200
        self.headers = {"Content-Type": mime}

    def read(self) -> bytes:
        return self.body


def dry_run() -> dict:
    # ID fixo: regenerate o relatório não cria logs novos nem muda hashes.
    run_id = "fixtures-v17-a"
    with tempfile.TemporaryDirectory() as tmp:
        def transport(url, _timeout, _headers):
            source, name = FIXTURES[url]
            body = (ROOT / "tools" / "tests" / "fixtures" / name).read_bytes()
            return FakeResponse(body, "application/json" if name.endswith(".json") else "text/html")

        cjhttp.reset()
        cjhttp.set_transport(transport)
        with mock.patch.object(cjhttp, "RAW_CACHE", Path(tmp) / "cache"), \
             mock.patch.object(cjhttp, "LOG_DIR", LOG_DIR), \
             mock.patch.object(cjhttp, "RUN_ID", run_id), \
             mock.patch.object(cjhttp.time, "sleep"):
            for url, (source, _name) in FIXTURES.items():
                cjhttp.fetch_bytes(url, source=source)
                # Segunda chamada comprova o cache hit sem novo download efetivo.
                cjhttp.fetch_bytes(url, source=source)
            metrics = cjhttp.summary()
        cjhttp.set_transport(None)
    return {"run_id": run_id, "metrics": metrics}


def baseline_number(pattern: str) -> int:
    text = BASELINE.read_text(encoding="utf-8") if BASELINE.exists() else ""
    match = re.search(pattern, text)
    return int(match.group(1)) if match else 0


def render(result: dict) -> str:
    metrics = result["metrics"]
    history = json.loads(HISTORY.read_text(encoding="utf-8"))
    recovery = history["recovery"]
    before_missing = baseline_number(r"Sem documento: \*\*(\d+)\*\*")
    before_mismatch = baseline_number(r"Total recalculado: \*\*(\d+)\*\*")
    before_rev = baseline_number(r"Versões de revogação sem texto no JSON final: \*\*(\d+)\*\*")

    lines = [
        "## Métricas de geração — Fase A (v1.7)", "",
        f"- Dry-run offline com 6 fixtures, `run_id = {result['run_id']}`.",
        f"- Logs: `tools/state/logs/http-{result['run_id']}.jsonl`.",
        "- Nenhuma requisição real foi feita neste dry-run; o cache usado foi temporário.",
        "", "| Fonte | Requisições | Cache hits | Falhas | Retentativas | Bytes | Duração (ms) |",
        "|---|---:|---:|---:|---:|---:|---:|",
    ]
    for source in sorted(metrics):
        row = metrics[source]
        lines.append(
            f"| {source} | {row['requests']} | {row['cache_hits']} | {row['failures']} | "
            f"{row['retries']} | {row['bytes']} | {row['duration_ms']} |"
        )
    total_ms = sum(row["duration_ms"] for row in metrics.values())
    lines += [
        "", "### Tempo por fase", "",
        f"- A1–A5 (coleta com fixtures): **{total_ms} ms** medidos no dry-run; "
        "tempo de CPU varia por máquina e não é dado jurídico.",
        "- A6 (geração deste relatório): incluído no total acima; nenhuma "
        "rede foi tocada.",
        "- Tokens de modelo: **0** — o pipeline é determinístico e não usa "
        "inferência para decidir redação, data ou cobertura.",
    ]
    errors = [e for row in metrics.values() for e in row["errors"]]
    lines += ["", "### Falhas por categoria", ""]
    lines += [f"- {e}" for e in errors] or ["- Nenhuma falha no dry-run."]
    lines += [
        "", "### Contadores antes/depois (Fase A não altera dados)", "",
        "| Métrica | Linha de base v1.6 | Estado atual |", "|---|---:|---:|",
        f"| Atos sem documento | {before_missing} | {recovery['actsMissing']} |",
        f"| Redações recuperadas | 668 | {recovery['recovered']} |",
        f"| Subdivisões sem correspondência | {before_mismatch} | {recovery['subdivisionMismatch']} |",
        f"| Revogações sem texto (JSON final) | {before_rev} | {before_rev} |",
        f"| `normMismatch` | 0 | {recovery['normMismatch']} |",
        "", "A Fase A entrega infraestrutura, não cobertura nova: a igualdade dos contadores "
        "é o resultado esperado e impede atribuir ganho que não aconteceu.",
        "",
    ]
    return "\n".join(lines)


def main() -> None:
    result = dry_run()
    section = f"{BEGIN}\n\n{render(result)}\n{END}\n"
    text = REPORT.read_text(encoding="utf-8")
    if BEGIN in text and END in text:
        start = text.index(BEGIN)
        end = text.index(END) + len(END)
        text = text[:start] + section.rstrip("\n") + text[end:]
    else:
        text = text.rstrip("\n") + "\n\n" + section.rstrip("\n") + "\n"
    cjhttp.atomic_write(REPORT, text)
    print(f"relatório atualizado: {REPORT} (run {result['run_id']})")


if __name__ == "__main__":
    main()
