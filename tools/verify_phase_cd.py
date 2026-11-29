#!/usr/bin/env python3
"""Verificação das Fases C e D — contagens reais, sem promoção de redação.

Uso::

    python3 tools/verify_phase_cd.py
"""

from __future__ import annotations

import collections
import hashlib
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"
DB_SOURCE = ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt"
LEGAL_SCHEMA_SOURCE = ROOT / "app/src/main/java/com/codex/juris/data/LegalSchema.kt"
ESPERADO_V16 = {"CONFIRMED_FULL": 3670, "CONFIRMED_PARTIAL": 34, "EVENT_ONLY": 2652}
COMMIT_FASE_B = "6c16a61"


def projecao(history: dict) -> str:
    """Campos que a Fase C/D não tem permissão para alterar."""
    dados = [
        {
            "articleUid": uid,
            "versions": [
                {
                    "sequence": v.get("sequence"), "kind": v.get("kind"),
                    "text": v.get("text"), "normCausa": v.get("normCausa"),
                    "recoveryStatus": v.get("recoveryStatus"),
                    "recoveryDecision": v.get("recoveryDecision"),
                    "source": v.get("source"), "confidence": v.get("confidence"),
                    "verification": v.get("verification"), "evidenceUrl": v.get("evidenceUrl"),
                }
                for v in entry["versions"]
            ],
        }
        for uid, entry in history["entries"].items()
    ]
    return hashlib.sha256(
        json.dumps(dados, ensure_ascii=False, sort_keys=True).encode("utf-8")
    ).hexdigest()


def main() -> int:
    history = json.loads(HISTORY.read_text(encoding="utf-8"))
    versoes = [v for e in history["entries"].values() for v in e["versions"]]
    statuses = collections.Counter(v.get("recoveryStatus") for v in versoes)
    matching = json.loads((ROOT / "tools/state/matching_c_summary.json").read_text(encoding="utf-8"))
    vigencia = json.loads((ROOT / "tools/state/vigencia_d_summary.json").read_text(encoding="utf-8"))
    db = DB_SOURCE.read_text(encoding="utf-8")
    esquema_v8 = LEGAL_SCHEMA_SOURCE.read_text(encoding="utf-8")

    anterior = json.loads(subprocess.check_output(
        ["git", "show", f"{COMMIT_FASE_B}:app/src/main/assets/lawversions/history.json"],
        cwd=ROOT, text=True,
    ))
    auditoria = json.loads(subprocess.check_output(
        [sys.executable, str(ROOT / "tools/audit_sqlite.py")], cwd=ROOT, text=True,
    ))

    bases = vigencia["D4"].get("effectiveBasis") or {}
    calculadas = [v for v in versoes if (v.get("effectiveBasis") or "").startswith("CALCULATED_")]
    desconhecidas = [v for v in versoes if v.get("effectiveBasis") == "UNKNOWN"]
    com_data = [v for v in versoes if v.get("effectiveFrom")]
    sem_rationale = [v for v in versoes if v.get("effectiveFrom") and not (v.get("rationale") or "").strip()]
    unknown_com_data = [v for v in desconhecidas if v.get("effectiveFrom")]

    checks = {
        "C1_sem_chave": matching["C1"]["semChave"] == 0,
        "C1_idempotente": matching["C1"]["idempotentes"] == matching["C1"]["rotulosDistintos"],
        "C2_lacuna_lexml_explicita": matching["C2"]["lexmlOai"] == "LACUNA_EXPLICITA",
        "C3_amostra_30": matching["C3"]["amostra"] == 30,
        "C4_564_reclassificados": (
            matching["C4"]["total"] == 564
            and matching["C4"]["reenquadrados"] + matching["C4"]["permanecem"]
            + matching["C4"]["divergenciaArtigo"] == 564
        ),
        "C5_quarentena_sem_promocao": matching["C5"]["dossies"] > 0
        and matching["C6"]["alteracoesEmHistory"] == 0,
        "C6_status_inalterados": dict(statuses) == ESPERADO_V16,
        "campos_juridicos_preservados": projecao(history) == projecao(anterior),
        "D1_corpus_40_e_precisao": (
            vigencia["D1"]["clausulas"] >= 40 and vigencia["D1"]["controle"]["precisao"] >= 0.95
        ),
        "D1_recall": vigencia["D1"]["recall"] >= 0.95,
        "D2_toda_data_com_rationale": len(sem_rationale) == 0,
        "D2_calcular_sem_confundir_confirmado": len(unknown_com_data) == 0,
        "D4_basis_em_todas_as_versoes": len(versoes) == sum(bases.values()),
        "D4_ganho_de_datas": len(com_data) > 1,
        "migracao_add_column_only_v4": (
            "const val DB_VERSION = LegalSchema.VERSION" in db
            and "const val VERSION = 8" in esquema_v8
            and "DROP " not in db.upper()
            and "effective_basis" in db and "CREATE_ARTICLE_HISTORY_V4" in db
            and "V5_STATEMENTS" in db
            and "alterPropositionTargetStatements" in db
        ),
        "auditoria_gate": auditoria["gate_publicacao"],
        "auditoria_integridade": auditoria["integrity_check"] == "ok"
        and auditoria["foreign_key_check"] == [],
        "auditoria_basis": auditoria["effective_basis_ausente"] == 0
        and auditoria["vigencia_calculada_sem_rationale"] == 0,
    }
    checks["aprovado"] = all(valor for valor in checks.values() if isinstance(valor, bool))
    print(json.dumps({
        "checks": checks,
        "contagens": {
            "versoes": len(versoes), "statuses": dict(statuses),
            "datasDeVigencia": len(com_data), "calculadas": len(calculadas),
            "unknown": len(desconhecidas), "porBasis": bases,
            "clausulasD1": vigencia["D1"]["clausulas"],
            "precisaoD1": vigencia["D1"]["controle"]["precisao"],
            "recallD1": vigencia["D1"]["recall"],
        },
    }, ensure_ascii=False, indent=2, sort_keys=True))
    return 0 if checks["aprovado"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
