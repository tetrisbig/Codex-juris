#!/usr/bin/env python3
"""Comparação FTS4 x FTS5 para o índice local do CodexJuris.

Executa com o SQLite do Python (onde FTS5 existe) apenas para medir desempenho.
A decisão de produção também considera compatibilidade: o SQLite embutido no
Android não garante FTS5 (erro `no such module: FTS5` em dispositivos reais),
enquanto FTS4 + unicode61 existe desde a API 21.

Uso:
    python3 tools/bench_fts.py
"""
from __future__ import annotations

import json
import os
import re
import sqlite3
import statistics
import tempfile
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LAWS = ROOT / "app" / "src" / "main" / "assets" / "laws"

QUERIES = [
    "consumidor*",
    "15 487 2026*",
    "criminos*",
    "priva* liberdade",
    "defesa consumidor",
]
TARGET_DOCS = 20_000


def corpus() -> list[tuple[str, str]]:
    """Extrai artigos reais dos Markdown do projeto (sem inventar texto)."""
    docs: list[tuple[str, str]] = []
    current: list[str] = []
    label = ""
    for path in sorted(LAWS.glob("*.md")):
        text = path.read_text(encoding="utf-8")
        for line in text.splitlines():
            m = re.match(r"^#{4,6}\s*(Art\.\s*[^\n]+)", line)
            b = re.match(r"^\*\*\s*(Art\.[^*]*)\*\*\s*(.*)$", line)
            if m or b:
                if current:
                    docs.append((label, " ".join(current)))
                    current = []
                label = (m.group(1) if m else b.group(1)).strip()
                rest = "" if m else b.group(2)
                if rest:
                    current.append(rest)
            elif current:
                current.append(line.strip())
        if current:
            docs.append((label, " ".join(current)))
            current = []
    return docs


def build(conn: sqlite3.Connection, engine: str, docs: list[tuple[str, str]]) -> float:
    conn.execute(
        f"CREATE VIRTUAL TABLE idx USING {engine}(label, body, tokenize=unicode61)"
    )
    start = time.perf_counter()
    conn.executemany(
        "INSERT INTO idx(label, body) VALUES (?, ?)", docs[:TARGET_DOCS]
    )
    conn.commit()
    return time.perf_counter() - start


def measure(conn: sqlite3.Connection, repeats: int = 7) -> dict:
    samples: dict[str, list[float]] = {q: [] for q in QUERIES}
    for _ in range(repeats):
        for q in QUERIES:
            t0 = time.perf_counter()
            rows = conn.execute(
                "SELECT rowid FROM idx WHERE idx MATCH ? LIMIT 50", (q,)
            ).fetchall()
            samples[q].append((time.perf_counter() - t0) * 1000)
            if not rows:
                raise RuntimeError(f"consulta sem resultado no bench: {q}")
    return {
        q: {
            "mediana_ms": round(statistics.median(v), 3),
            "max_ms": round(max(v), 3),
        }
        for q, v in samples.items()
    }


def main() -> None:
    docs = corpus()
    if not docs:
        raise SystemExit("corpus vazio")
    repeticoes = (TARGET_DOCS // len(docs)) + 1
    corpus_grande = (docs * repeticoes)[:TARGET_DOCS]

    result: dict = {
        "corpus_artigos_reais": len(docs),
        "documentos_indexados": len(corpus_grande),
        "sqlite_version": sqlite3.sqlite_version,
        "fts5_disponivel_no_python": False,
        "motores": {},
    }

    with tempfile.TemporaryDirectory(prefix="cj-bench-") as tmp:
        sizes: dict[str, dict] = {}
        for engine in ("fts4", "fts5"):
            path = os.path.join(tmp, engine + ".db")
            conn = sqlite3.connect(path)
            try:
                insert_s = build(conn, engine, corpus_grande)
            except sqlite3.Error as exc:
                result["motores"][engine] = {"erro": str(exc)}
                conn.close()
                continue
            if engine == "fts5":
                result["fts5_disponivel_no_python"] = True
            conn.execute("ANALYZE")
            tempos = measure(conn)
            conn.close()
            sizes[engine] = os.path.getsize(path)
            total = round(sum(v["mediana_ms"] for v in tempos.values()), 3)
            result["motores"][engine] = {
                "insercao_s": round(insert_s, 3),
                "tamanho_db_bytes": sizes[engine],
                "soma_medianas_ms": total,
                "por_consulta": tempos,
            }

    f4 = result["motores"].get("fts4", {})
    f5 = result["motores"].get("fts5", {})
    if "soma_medianas_ms" in f4 and "soma_medianas_ms" in f5:
        result["comparacao"] = {
            "fts5_variacao_tempo_pct": round(
                100 * (f4["soma_medianas_ms"] - f5["soma_medianas_ms"])
                / f4["soma_medianas_ms"],
                1,
            ),
            "interpretacao": "valor negativo = FTS5 mais lento nesta amostra",
            "fts5_tamanho_pct": round(
                100 * (f5["tamanho_db_bytes"] - f4["tamanho_db_bytes"])
                / f4["tamanho_db_bytes"],
                1,
            ),
        }

    # Compatibilidade é o critério dominante no Android.
    result["decisao"] = {
        "motor": "FTS4",
        "tokenizador": "unicode61",
        "justificativa": (
            "FTS5 nao e suportado pelo SQLite embutido no Android em todos os "
            "dispositivos (no such module: FTS5); FTS4 com unicode61 existe desde "
            "a API 21 e o minSdk do projeto e 26. Relacoes estruturadas nao ficam "
            "no indice de texto: saem para tabelas relacionais indexadas."
        ),
        "observacao": (
            "Numeros de desempenho acima vem do SQLite do Python e servem apenas "
            "para comparar os motores; nao substituem medicao em dispositivo."
        ),
    }
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
