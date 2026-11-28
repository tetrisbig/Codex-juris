#!/usr/bin/env python3
"""Prepara `dist/` para ser servido como site estático (GitHub Pages).

Este módulo não faz rede, push, tag ou release. Ele apenas materializa os assets
já aprovados pelo gate em `dist/assets/`, grava um índice das últimas versões e
revalida todos os hashes antes de permitir a publicação pelo CI.

Os URLs do manifest continuam relativos (`assets/<arquivo>`); o host é uma
decisão do dono registrada em `docs/APENDICE_C_DECISOES.md` e embutida no app
em `Prefs.UPDATE_BASE_URL_PADRAO`. Nenhum endpoint é inventado aqui.

Uso::

    python3 tools/publicar_pages.py            # prepara dist/
    python3 tools/publicar_pages.py --check    # valida sem gravar
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))
import build_manifest as bm  # noqa: E402

ASSETS = ROOT / "app/src/main/assets"
DIST = ROOT / "dist"
MANIFEST = DIST / "update-manifest.json"
VERSOES = DIST / "versoes"
INDICE = VERSOES / "indice.json"


def _copia_atomica(origem: Path, destino: Path) -> None:
    destino.parent.mkdir(parents=True, exist_ok=True)
    temporario = destino.with_name(f".tmp-{destino.name}")
    shutil.copyfile(origem, temporario)
    temporario.replace(destino)


def _carregar() -> tuple[dict, dict]:
    for caminho in (MANIFEST, ASSETS / "buildinfo.json"):
        if not caminho.is_file():
            raise ValueError(f"artefato ausente: {caminho.relative_to(ROOT)}")
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    buildinfo = json.loads((ASSETS / "buildinfo.json").read_text(encoding="utf-8"))
    valido = bm.validar(buildinfo, manifest, ASSETS)
    checksums = bm.validar_checksums(ASSETS)
    erros = valido["erros"] + checksums["erros"]
    if erros:
        raise ValueError("; ".join(erros))
    if manifest.get("files") != {
        nome: {**dados, "url": f"assets/{nome}"}
        for nome, dados in sorted(buildinfo["files"].items())
    }:
        raise ValueError("manifest e buildinfo divergentes")
    versao = manifest["data_version"]
    bm.versao_ordenada(versao)
    return manifest, buildinfo


def _configurar(raiz: Path) -> None:
    """Aponta os módulos para a raiz informada (isolamento de testes)."""
    global ASSETS, DIST, MANIFEST, VERSOES, INDICE
    ASSETS = raiz / "app/src/main/assets"
    DIST = raiz / "dist"
    MANIFEST = DIST / "update-manifest.json"
    VERSOES = DIST / "versoes"
    INDICE = VERSOES / "indice.json"
    bm.ASSETS = ASSETS
    bm.BUILDINFO = ASSETS / "buildinfo.json"
    bm.DIST = DIST
    bm.UPDATE_MANIFEST = MANIFEST
    bm.CHECKSUMS = DIST / "CHECKSUMS-v1.7.txt"


def preparar(raiz: Path = ROOT, manter: int = 12) -> dict:
    """Materializa dist/assets e o índice de versões, sem tocar na rede."""
    _configurar(raiz)
    manifest, buildinfo = _carregar()
    versao = manifest["data_version"]

    # Cada arquivo é relido e revalidado no momento da cópia.
    temporario = DIST / ".tmp-assets"
    if temporario.exists():
        shutil.rmtree(temporario)
    temporario.mkdir(parents=True)
    for nome, dados in sorted(manifest["files"].items()):
        origem = ASSETS / nome
        if not origem.is_file():
            raise ValueError(f"arquivo do manifest ausente: {nome}")
        if bm.sha256(origem) != dados["sha256"] or origem.stat().st_size != dados["size"]:
            raise ValueError(f"hash/tamanho divergente: {nome}")
        _copia_atomica(origem, temporario / nome)
    destino = DIST / "assets"
    if destino.exists():
        shutil.rmtree(destino)
    temporario.replace(destino)

    # Retenção: metadados das últimas versões. Os assets atendem a versão
    # corrente; versões antigas servem de trilha de auditoria e o rollback do
    # app continua usando os assets embutidos no APK.
    VERSOES.mkdir(parents=True, exist_ok=True)
    entrada = VERSOES / versao
    entrada.mkdir(parents=True, exist_ok=True)
    _copia_atomica(MANIFEST, entrada / "update-manifest.json")
    _copia_atomica(ASSETS / "buildinfo.json", entrada / "buildinfo.json")
    antigas = [
        p.name for p in VERSOES.iterdir()
        if p.is_dir() and bm.RE_STAMPO.match(p.name)
    ]
    mantidas = sorted(antigas, key=bm.versao_ordenada, reverse=True)[:manter]
    for nome in antigas:
        if nome not in mantidas:
            shutil.rmtree(VERSOES / nome)
    indice = {
        "politica": "metadados das últimas versões; assets atuais em dist/assets",
        "retencao": manter,
        "versoes": mantidas,
        "atual": versao,
    }
    with INDICE.open("w", encoding="utf-8") as arquivo:
        json.dump(indice, arquivo, ensure_ascii=False, indent=2, sort_keys=True)
        arquivo.write("\n")

    return {
        "preparado": True,
        "data_version": versao,
        "arquivos": len(manifest["files"]),
        "versoes_retidas": len(mantidas),
        "url_base_declarada": "decisão do dono; ver Prefs.UPDATE_BASE_URL_PADRAO",
    }


def verificar(raiz: Path = ROOT) -> dict:
    _configurar(raiz)
    manifest, buildinfo = _carregar()
    return {
        "valido": True,
        "data_version": manifest["data_version"],
        "arquivos": len(manifest["files"]),
        "buildinfo": buildinfo["data_version"] == manifest["data_version"],
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="valida sem gravar")
    parser.add_argument("--manter", type=int, default=12, help="versões retidas")
    args = parser.parse_args()
    if args.check:
        print(json.dumps(verificar(), ensure_ascii=False, indent=2))
        return 0
    try:
        resultado = preparar(manter=args.manter)
    except (ValueError, OSError) as erro:
        print(json.dumps({"preparado": False, "erro": str(erro)}, ensure_ascii=False, indent=2))
        return 1
    print(json.dumps(resultado, ensure_ascii=False, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
