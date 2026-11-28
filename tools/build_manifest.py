#!/usr/bin/env python3
"""G1/G2: identidade de build de dados e manifest de atualização.

Nenhum arquivo é publicado aqui: o script apenas produz `buildinfo.json` e
`update-manifest.json` **depois** de o gate de publicação passar. URLs são
relativas ao release (não se inventa host). Uso::

    python3 tools/build_manifest.py            # gera/valida e grava
    python3 tools/build_manifest.py --check    # só valida, não grava
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets"
BUILDINFO = ASSETS / "buildinfo.json"
DIST = ROOT / "dist"
UPDATE_MANIFEST = DIST / "update-manifest.json"
CHECKSUMS = DIST / "CHECKSUMS-v1.7.txt"
VERSAO_APP = "1.7.0"
PREFIXO = "1.7.0-"
RE_STAMPO = re.compile(r"^1\.7\.0-(\d{8}T\d{6}Z)(?:\.(\d+))?$")


def sha256(caminho: Path) -> str:
    digest = hashlib.sha256()
    with caminho.open("rb") as arquivo:
        for bloco in iter(lambda: arquivo.read(1024 * 1024), b""):
            digest.update(bloco)
    return digest.hexdigest()


def arquivos_dos_assets(raiz: Path = ASSETS) -> dict:
    """Todos os assets, menos o próprio buildinfo (que descreve os demais)."""
    return {
        str(p.relative_to(raiz).as_posix()): {
            "sha256": sha256(p), "size": p.stat().st_size,
        }
        for p in sorted(raiz.rglob("*")) if p.is_file() and p.name != "buildinfo.json"
    }


def contagens(raiz: Path = ASSETS) -> dict:
    history = json.loads((raiz / "lawversions/history.json").read_text(encoding="utf-8"))
    timeline = json.loads((raiz / "senado/timeline.json").read_text(encoding="utf-8"))
    resultado = {
        "norms": len(timeline.get("norms") or {}),
        "articles": len(history.get("entries") or {}),
        "events": sum(len(n.get("events") or []) for n in (timeline.get("norms") or {}).values()),
        "versions": sum(len(e.get("versions") or []) for e in history.get("entries", {}).values()),
    }
    caminho_juris = raiz / "juris/processos.json"
    if caminho_juris.is_file():
        juris = json.loads(caminho_juris.read_text(encoding="utf-8"))
        processos = juris.get("processes") or []
        resultado.update({
            "juris_processes": len(processos),
            "juris_links": sum(len(p.get("targets") or []) for p in processos),
            "juris_lacunas": len(juris.get("lacunas") or []),
        })
    return resultado


def fontes(raiz: Path = ASSETS) -> dict:
    """Só registra cursor/checkedAt quando a fonte realmente os forneceu."""
    timeline = json.loads((raiz / "senado/timeline.json").read_text(encoding="utf-8"))
    resultado = {}
    cursors = timeline.get("cursors") or {}
    for nome, cursor in sorted(cursors.items()):
        resultado[nome] = {"last_cursor": cursor,
                           "last_checked_at": timeline.get("checkedAt")}
    if not resultado:
        resultado["senado"] = {
            "last_cursor": None,
            "last_checked_at": timeline.get("checkedAt"),
            "estado": "LACUNA_EXPLICITA",
            "motivo": "timeline.json não registra cursors; builds incrementais ainda não publicados",
        }

    # Fase E: cursor/checkedAt vêm do próprio asset de proposições, nunca inventados.
    caminho_proposicoes = raiz / "proposicoes/proposicoes.json"
    if caminho_proposicoes.is_file():
        proposicoes = json.loads(caminho_proposicoes.read_text(encoding="utf-8"))
        for nome, dados in sorted((proposicoes.get("coleta") or {}).items()):
            if not isinstance(dados, dict) or not dados.get("cursor"):
                continue
            resultado[f"proposicoes-{nome}"] = {
                "last_cursor": dados["cursor"],
                "last_checked_at": proposicoes.get("checkedAt"),
                "falhas": dados.get("falhas") or [],
            }

    # Fase F1: somente estado declarado no snapshot; nenhuma coleta é inventada.
    caminho_juris = raiz / "juris/processos.json"
    if caminho_juris.is_file():
        juris = json.loads(caminho_juris.read_text(encoding="utf-8"))
        coleta = (juris.get("coleta") or {}).get("datajud") or {}
        resultado["datajud"] = {
            "last_checked_at": juris.get("checkedAt"),
            "estado": coleta.get("estado"),
            "endpoint": coleta.get("endpoint"),
            "motivo": coleta.get("motivo"),
        }
    return resultado


def proxima_versao(anterior: str | None, agora: dt.datetime) -> str:
    """Versão monotônica: 1.7.0-<UTC>[.contador]."""
    stamp = agora.astimezone(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    if anterior and anterior.startswith(PREFIXO):
        match = RE_STAMPO.match(anterior)
        if match and match.group(1) == stamp:
            return f"{PREFIXO}{stamp}.{int(match.group(2) or 0) + 1}"
    return f"{PREFIXO}{stamp}"


def versao_ordenada(v: str) -> tuple:
    match = RE_STAMPO.match(v)
    if not match:
        raise ValueError(f"data_version inválida: {v}")
    return (match.group(1), int(match.group(2) or 0))


def gate(aprovado: bool, razao: str) -> dict:
    return {"aprovado": aprovado, "razao": razao}


def executar_gate(raiz: Path = ROOT) -> dict:
    """Gate real: auditoria + verificações C/D, E e F1; falha = nenhum manifest."""
    try:
        for arquivo, chave in (
            ("audit_sqlite.py", "gate_publicacao"),
            ("verify_phase_cd.py", None),
            ("verify_phase_e.py", None),
            ("verify_phase_f1.py", None),
        ):
            processo = subprocess.run(
                [sys.executable, str(raiz / "tools" / arquivo)],
                cwd=raiz, capture_output=True, text=True, check=True,
            )
            dados = json.loads(processo.stdout)
            if chave == "gate_publicacao" and not dados.get(chave):
                return gate(False, f"{arquivo}: {chave}=false")
            if chave is None and not (
                dados.get("aprovado") is True
                or dados.get("checks", {}).get("aprovado") is True
            ):
                return gate(False, f"{arquivo}: aprovado=false")
    except (subprocess.CalledProcessError, json.JSONDecodeError, OSError) as erro:
        return gate(False, f"gate não executável: {erro}")
    return gate(True, "audit_sqlite.py + verify_phase_cd/e/f1 aprovados")


def montar_buildinfo(raiz: Path = ASSETS, agora: dt.datetime | None = None) -> dict:
    agora = agora or dt.datetime.now(dt.timezone.utc)
    anterior = None
    if (raiz / "buildinfo.json").exists():
        anterior = json.loads((raiz / "buildinfo.json").read_text(encoding="utf-8")).get("data_version")
    return {
        "data_version": proxima_versao(anterior, agora),
        "contract_version": 2,
        "generated_at": agora.astimezone(dt.timezone.utc).isoformat().replace("+00:00", "Z"),
        "generator_version": VERSAO_APP,
        "files": arquivos_dos_assets(raiz),
        "sources": fontes(raiz),
        "counts": contagens(raiz),
    }


def montar_manifest(buildinfo: dict, anterior: str | None) -> dict:
    return {
        "data_version": buildinfo["data_version"],
        "previous_data_version": anterior,
        "generated_at": buildinfo["generated_at"],
        "contract_version": buildinfo["contract_version"],
        "min_app_version": VERSAO_APP,
        "files": {
            nome: {**dados, "url": f"assets/{nome}"}
            for nome, dados in sorted(buildinfo["files"].items())
        },
        "politica": "URLs relativas ao release; o publicador resolve o host, sem inventar endpoint.",
    }


def validar(buildinfo: dict, manifest: dict | None, raiz: Path = ASSETS) -> dict:
    erros = []
    arquivos = arquivos_dos_assets(raiz)
    if buildinfo.get("files") != arquivos:
        erros.append("hashes/tamanhos dos assets divergentes")
    try:
        versao_ordenada(buildinfo["data_version"])
    except (KeyError, ValueError) as erro:
        erros.append(str(erro))
    if buildinfo.get("contract_version") != 2:
        erros.append("contract_version inesperado")
    if manifest is not None and manifest.get("data_version") != buildinfo["data_version"]:
        erros.append("manifest e buildinfo com data_version diferentes")
    if manifest is not None and manifest.get("files") != {
        nome: {**dados, "url": f"assets/{nome}"} for nome, dados in sorted(arquivos.items())
    }:
        erros.append("manifest não cobre exatamente os assets atuais")
    return {"valido": not erros, "erros": erros}


def linhas_checksums(raiz: Path = ASSETS) -> list[str]:
    """Assets + buildinfo, no mesmo formato do CHECKSUMS-v1.6."""
    linhas = [
        f"{dados['sha256']}  {nome}"
        for nome, dados in sorted(arquivos_dos_assets(raiz).items())
    ]
    buildinfo = raiz / "buildinfo.json"
    if buildinfo.is_file():
        linhas.append(f"{sha256(buildinfo)}  buildinfo.json")
    return linhas


def validar_checksums(raiz: Path = ASSETS) -> dict:
    if not CHECKSUMS.exists():
        return {"valido": False, "erros": ["CHECKSUMS-v1.7.txt ausente"]}
    atual = CHECKSUMS.read_text(encoding="utf-8").splitlines()
    esperado = linhas_checksums(raiz)
    if atual != esperado:
        return {"valido": False, "erros": ["CHECKSUMS-v1.7.txt divergente dos assets"]}
    return {"valido": True, "erros": []}


def escrever_checksums(raiz: Path = ASSETS) -> None:
    CHECKSUMS.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(
        "w", encoding="utf-8", dir=CHECKSUMS.parent, delete=False, prefix=".tmp-"
    ) as tmp:
        tmp.write("\n".join(linhas_checksums(raiz)) + "\n")
        nome = tmp.name
    Path(nome).replace(CHECKSUMS)


def escrever_atomico(caminho: Path, dados: dict) -> None:
    caminho.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(
        "w", encoding="utf-8", dir=caminho.parent, delete=False, prefix=".tmp-"
    ) as tmp:
        json.dump(dados, tmp, ensure_ascii=False, indent=2, sort_keys=True)
        tmp.write("\n")
        nome = tmp.name
    Path(nome).replace(caminho)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="valida sem gravar")
    args = parser.parse_args()

    if args.check:
        if not BUILDINFO.exists() or not UPDATE_MANIFEST.exists():
            print(json.dumps({"valido": False, "erros": ["buildinfo/manifest ausentes"]}, indent=2))
            return 1
        bi = json.loads(BUILDINFO.read_text(encoding="utf-8"))
        man = json.loads(UPDATE_MANIFEST.read_text(encoding="utf-8"))
        resultado = validar(bi, man)
        checagem = validar_checksums()
        if not checagem["valido"]:
            resultado["erros"].extend(checagem["erros"])
            resultado["valido"] = False
        print(json.dumps(resultado, ensure_ascii=False, indent=2))
        return 0 if resultado["valido"] else 1

    resultado_gate = executar_gate()
    if not resultado_gate["aprovado"]:
        print(json.dumps({"publicado": False, "gate": resultado_gate}, ensure_ascii=False, indent=2))
        return 2

    anterior = None
    if BUILDINFO.exists():
        anterior = json.loads(BUILDINFO.read_text(encoding="utf-8")).get("data_version")
    buildinfo = montar_buildinfo()
    manifest = montar_manifest(buildinfo, anterior)
    checagem = validar(buildinfo, manifest)
    if not checagem["valido"]:
        print(json.dumps({"publicado": False, "validacao": checagem}, ensure_ascii=False, indent=2))
        return 3

    escrever_atomico(BUILDINFO, buildinfo)
    escrever_atomico(DIST / "buildinfo.json", buildinfo)
    escrever_atomico(UPDATE_MANIFEST, manifest)
    escrever_checksums()
    print(json.dumps({
        "publicado": False,
        "motivo": "manifest de dados gerado; publicação depende de release (sem push neste loop)",
        "gate": resultado_gate, "data_version": buildinfo["data_version"],
        "arquivos": len(buildinfo["files"]), "contagens": buildinfo["counts"],
    }, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
