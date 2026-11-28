#!/usr/bin/env python3
"""G4: validação local usada pelo runner agendado.

Executa suíte offline, auditoria, verificações C/D, E e F1 e validação do
manifest. Nunca faz push, tag, merge ou release: a publicação é feita pelo
workflow `.github/workflows/atualizar-dados.yml` somente após este gate.
Uso: python3 tools/ci_dados.py
"""

from __future__ import annotations

import json
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SAIDA = ROOT / "tools/state/ci_dados.json"
COMANDOS = [
    ("testes", [sys.executable, "-m", "unittest", "discover", "-s", "tools/tests",
                "-p", "test_*.py"]),
    ("auditoria", [sys.executable, "tools/audit_sqlite.py"]),
    ("verificacao_cd", [sys.executable, "tools/verify_phase_cd.py"]),
    ("verificacao_e", [sys.executable, "tools/verify_phase_e.py"]),
    ("verificacao_f1", [sys.executable, "tools/verify_phase_f1.py"]),
    ("manifest", [sys.executable, "tools/build_manifest.py", "--check"]),
]


def main() -> int:
    etapas = []
    for nome, comando in COMANDOS:
        try:
            processo = subprocess.run(
                comando, cwd=ROOT, capture_output=True, text=True, check=False)
            linhas = (processo.stderr or processo.stdout).strip().splitlines()
            falhas = [linha for linha in linhas
                      if linha.startswith(("FAIL:", "ERROR:", "AssertionError:"))]
            etapas.append({
                "etapa": nome,
                "ok": processo.returncode == 0,
                "exit": processo.returncode,
                # Inclui o nome do teste que falhou: sem isso o runner só
                # mostrava "FAILED (failures=1)" e exigia outro deploy para
                # descobrir qual verificação abortou a publicação.
                "resumo": (falhas + linhas[-1:])[:8] or ["sem saída"],
            })
        except OSError as erro:
            etapas.append({"etapa": nome, "ok": False, "resumo": str(erro)})
    aprovado = all(e["ok"] for e in etapas)
    resultado = {
        "executado_em": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "aprovado": aprovado,
        "etapas": etapas,
        "publicado": False,
        "motivo": "publicação remota depende de push/Pages autorizados; nenhum push executado neste loop",
    }
    SAIDA.parent.mkdir(parents=True, exist_ok=True)
    SAIDA.write_text(json.dumps(resultado, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(resultado, ensure_ascii=False, indent=2))
    return 0 if aprovado else 1


if __name__ == "__main__":
    raise SystemExit(main())
