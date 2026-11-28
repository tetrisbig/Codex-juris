#!/usr/bin/env python3
"""Verificação da Fase B — contagens reais, sem promoção de redação.

Uso::

    python3 tools/verify_phase_b.py

Requer os snapshots locais em ``tools/atos_cache`` para recalcular os 469 atos
da linha de base (o mesmo conjunto de ``tools/baseline_v17.py``).
"""

from __future__ import annotations

import collections
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import baseline_v17  # noqa: E402

HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"
ESPERADO_V16 = {"CONFIRMED_FULL": 3670, "CONFIRMED_PARTIAL": 34, "EVENT_ONLY": 2652}


def main() -> int:
    history = json.loads(HISTORY.read_text(encoding="utf-8"))
    versoes = [v for e in history["entries"].values() for v in e["versions"]]
    pendentes = [v for v in versoes if v.get("recoveryStatus") == "EVENT_ONLY"]
    sem_decisao = [v for v in pendentes if not v.get("recoveryDecision")]
    statuses = collections.Counter(v["recoveryStatus"] for v in versoes)

    baseline = baseline_v17.compute()
    atos = baseline["missingActs"]
    decisoes_por_ato = collections.defaultdict(set)
    for entry in history["entries"].values():
        for version in entry["versions"]:
            if version.get("recoveryDecision"):
                decisoes_por_ato[version.get("normCausa")].add(
                    version["recoveryDecision"]["status"]
                )
    atos_sem_decisao = [ato for ato in atos if ato not in decisoes_por_ato]

    sem_url_sem_motivo = [
        v for v in pendentes
        if not v.get("evidenceUrl")
        and v["recoveryDecision"]["status"] != "SEM_URL_REGISTRADA"
    ]
    texto_sem_evidencia = [
        v for v in versoes
        if v.get("text") and v.get("recoveryStatus") != "CONFIRMED_FULL"
        and not v.get("evidenceUrl")
    ]
    fase_b = history["recovery"].get("phases", {}).get("B", {})
    tentativas = sum(len(e.get("recoveryAttempts", [])) for e in history["entries"].values())

    checks = {
        "statuses_inalterados": dict(statuses) == ESPERADO_V16,
        "todas_versoes_pendentes_com_decisao": len(sem_decisao) == 0,
        "todos_469_atos_da_linha_de_base_com_decisao": (
            len(atos) == 469 and len(atos_sem_decisao) == 0
        ),
        "sem_url_com_motivo_catalogado": len(sem_url_sem_motivo) == 0,
        "nenhuma_promocao_sem_evidencia": len(texto_sem_evidencia) == 0,
        "recuperados_coerente": (
            fase_b.get("recuperados", -1) == 0
            if not fase_b.get("inlabsDisponivel") else True
        ),
        "tentativas_sem_registro": tentativas == fase_b.get("tentativasRegistradas", -1),
        "modo": "offline (snapshots locais; nenhuma rede nesta verificação)",
    }
    checks["aprovado"] = all(
        valor for chave, valor in checks.items()
        if isinstance(valor, bool)
    )
    print(json.dumps({
        "checks": checks,
        "contagens": {
            "versoes": len(versoes),
            "pendentes": len(pendentes),
            "atos_linha_de_base": len(atos),
            "atos_com_decisao": len(atos) - len(atos_sem_decisao),
            "tentativas": tentativas,
            "statuses": dict(statuses),
        },
    }, ensure_ascii=False, indent=2, sort_keys=True))
    return 0 if checks["aprovado"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
