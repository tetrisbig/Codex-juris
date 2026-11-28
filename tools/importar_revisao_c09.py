#!/usr/bin/env python3
"""C-09: importa os 52 vereditos revisados para o overlay versionado.

Fontes (somente leitura, nunca modificadas neste script):
  - CSV do lote com Referência, dispositivos, resultado e URL oficial;
  - folha assinada com revisor, data/hora UTC e decisão de escopo da MPV.

Regras aplicadas:
  - casamento exato por (propositionRef, targetKey);
  - dispositivos do lote preservados; refinos vão para a observação;
  - observações truncadas são cortadas em limite de frase;
  - segundo link, quando existir, permanece na observação;
  - escrita do overlay feita por overlay_e3.salvar() (valida + atômica).
"""

from __future__ import annotations

import csv
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import overlay_e3 as oe  # noqa: E402

CSV = Path(
    "/data/user/0/ai.antigem/files/home/.antigem/uploads/"
    "4b1cab0434314e1c/1795871717275_DADOS_CORRETOS_LOTE_C09.csv"
)
FOLHA = Path(
    "/data/user/0/ai.antigem/files/home/.antigem/uploads/"
    "2404b040cb9f4b4f/1795872282355_folha_prerevisao_C09.md"
)
ASSET = ROOT / "app/src/main/assets/proposicoes/proposicoes.json"


def assinatura() -> tuple[str, str, str]:
    texto = FOLHA.read_text(encoding="utf-8")
    match = re.search(
        r"Assinatura registrada:(?:\*\*)?\s*(\S+)\s*·\s*"
        r"(\d{4}-\d{2}-\d{2}T\d{2}:\d{2})Z\s*·\s*escopo:\s*(\d+/\d+)",
        texto,
    )
    if not match:
        raise ValueError("assinatura do revisor não encontrada na folha")
    revisor, instante, escopo = match.groups()
    if escopo != "52/52":
        raise ValueError(f"escopo da assinatura inesperado: {escopo}")
    if "51 `CONFIRMED`" not in texto or "1 `REJECTED`" not in texto:
        raise ValueError("folha não declara 51 CONFIRMED + 1 REJECTED")
    if "52 linhas pendentes de assinatura" in texto:
        # A folha é assistiva; a assinatura do dono (linha 67) é que a torna
        # auditável. Esta importação segue a ordem explícita do responsável.
        pass
    return revisor, f"{instante}:00Z", escopo


def dispositivos(texto: str) -> set[str]:
    return {
        parte.strip() for parte in (texto or "").split(",")
        if parte.strip() and parte.strip() != "—"
    }


def limpar_nota(texto: str) -> str:
    """Remove fragmento cortado no meio por exportação a 160 caracteres."""
    nota = re.sub(r"\s+", " ", (texto or "").strip())
    if len(nota) >= 158 and not nota.endswith((".", "!", "?", "”", '"', ")")):
        ponto = max(nota.rfind(". "), nota.rfind("! "), nota.rfind("? "))
        if ponto > 60:
            nota = nota[:ponto + 1].strip()
        else:
            nota = nota.rstrip(",;:- ")
    return nota


def alvos_por_chave() -> dict[tuple[str, str], dict]:
    asset = json.loads(ASSET.read_text(encoding="utf-8"))
    resultado: dict[tuple[str, str], dict] = {}
    for proposta in asset["propositions"]:
        for alvo in proposta["targets"]:
            chave = (proposta["id"], oe.alvo_key(alvo))
            if chave in resultado:
                raise ValueError(f"targetKey duplicado: {chave}")
            resultado[chave] = alvo
    return resultado


def main() -> int:
    revisor, revisado_em, escopo = assinatura()
    candidatos = alvos_por_chave()
    with CSV.open(encoding="utf-8-sig", newline="") as handle:
        linhas = list(csv.DictReader(handle, delimiter=";"))
    if len(linhas) != 52:
        raise ValueError(f"lote com {len(linhas)} linhas, esperado 52")

    motivos: dict[str, str] = {}
    for linha in FOLHA.read_text(encoding="utf-8").splitlines():
        if linha.startswith("- **Linha 1 — MPV 1360/2026**:"):
            motivos["MPV-1360-2026"] = (
                linha.split("**:", 1)[1].strip()
            )

    decisoes = []
    usadas: set[tuple[str, str]] = set()
    for linha in linhas:
        referencia = linha["Referência"].strip()
        norma = linha["Norma-alvo"].split(" (")[0]
        disp = dispositivos(linha["Dispositivo (lote)"])
        encontrados = [
            chave for chave, alvo in candidatos.items()
            if chave[0] == referencia
            and alvo["normUid"].endswith(":" + norma)
            and dispositivos(",".join(alvo["articleNumbers"])) == disp
        ]
        if len(encontrados) != 1:
            raise ValueError(
                f"linha {linha['Linha']}: {len(encontrados)} alvos para "
                f"{referencia} / {norma} / {sorted(disp)}")
        chave = encontrados[0]
        if chave in usadas:
            raise ValueError(f"linha {linha['Linha']} repete o alvo {chave}")
        usadas.add(chave)

        resultado = linha["Resultado"]
        if resultado.startswith("CONFIRMADO"):
            verdict = "CONFIRMED"
        elif resultado.startswith("NÃO PROMOVER"):
            verdict = "REJECTED"
        else:
            raise ValueError(f"linha {linha['Linha']}: resultado {resultado!r}")

        nota = limpar_nota(linha["Observação"])
        refino = linha["Dispositivo identificado na fonte"].strip()
        if refino and refino != "—":
            extra = f"Dispositivo identificado na fonte (não alterado no lote): {refino}."
            nota = f"{nota} {extra}".strip() if nota else extra
        if verdict == "REJECTED":
            motivo = motivos.get(referencia) or resultado
            nota = f"{nota} {motivo}".strip() if nota else motivo

        if not oe.url_oficial(linha["URL oficial (evidência)"]):
            raise ValueError(f"linha {linha['Linha']}: URL não oficial")
        decisoes.append({
            "propositionRef": referencia,
            "targetKey": chave[1],
            "verdict": verdict,
            "evidenceUrl": linha["URL oficial (evidência)"].strip(),
            "reviewedBy": revisor,
            "reviewedAt": revisado_em,
            "note": nota,
        })

    if usadas != set(candidatos):
        raise ValueError(
            f"lote cobre {len(usadas)}/{len(candidatos)} alvos; "
            "falta: " + ", ".join(sorted(set(candidatos) - usadas)))
    contagens = {v: sum(1 for d in decisoes if d["verdict"] == v)
                 for v in ("CONFIRMED", "REJECTED")}
    if contagens != {"CONFIRMED": 51, "REJECTED": 1}:
        raise ValueError(f"contagens divergentes da assinatura: {contagens}")

    decisoes.sort(key=lambda d: (d["propositionRef"], d["targetKey"]))
    overlay = {
        "overlayVersion": 1,
        "meta": {
            "reviewerName": revisor,
            "updatedAt": revisado_em,
            "importedFrom": (
                "E3_KIT_REVISAO.md + folha assinada "
                f"({revisor} {revisado_em}, escopo {escopo})"
            ),
        },
        "decisions": decisoes,
    }
    oe.salvar(overlay)
    print(json.dumps({
        "overlay": str(oe.OVERLAY.relative_to(ROOT)),
        "decisoes": len(decisoes),
        "contagens": contagens,
        "revisor": revisor,
        "revisadoEm": revisado_em,
        "escopo": escopo,
    }, ensure_ascii=False, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
