#!/usr/bin/env python3
"""Fase B da v1.7 — decisão explícita para cada ato sem documento.

O que este script faz (e o que **não** faz):

* percorre todas as versões ``EVENT_ONLY`` de ``history.json`` e grava, em cada
  uma, uma ``recoveryDecision`` catalogada (janela, motivo, fonte);
* registra ``recoveryAttempts`` por entrada **somente** para tentativas HTTP
  realmente executadas, com URL, status e horário;
* sonda uma amostra pequena das URLs já registradas nos eventos e uma edição
  do INLABS (se houver credencial), sem martelar fonte fora do ar;
* **não** promove redação, não altera ``recoveryStatus`` e não inventa texto.

Se a fonte estiver indisponível, o resultado correto é zero recuperação com
decisão explícita — nunca um ganho fictício de cobertura.

Uso::

    python3 tools/recovery_b.py            # reutiliza sonda registrada
    python3 tools/recovery_b.py --probe    # sonda a rede agora
    python3 tools/recovery_b.py --offline  # não toca a rede
"""

from __future__ import annotations

import argparse
import collections
import datetime as dt
import json
import os
import sys
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

os.environ.setdefault("CJ_READ_TIMEOUT", "10")
os.environ.setdefault("CJ_CONNECT_TIMEOUT", "8")

import cjhttp  # noqa: E402

HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"
STATE = ROOT / "tools/state"
PROBE_FILE = STATE / "recovery_probe.json"
SUMMARY_FILE = STATE / "recovery_b_summary.json"

JANELA_DIAS = 120
CORTE_2020 = dt.date(2020, 1, 1)

STATUS_DECISAO = {
    "SEM_URL_REGISTRADA": "evento sem URL de publicação registrada",
    "JANELA_INLABS_FONTE_INDISPONIVEL": "ato dentro da janela do INLABS, mas a fonte está indisponível",
    "JANELA_INLABS_NAO_INDEXADO": "fonte disponível, mas a edição do dia ainda não foi indexada",
    "JANELA_INLABS_NAO_ENCONTRADO": "ato dentro da janela do INLABS, sem matéria localizada",
    "JANELA_INLABS_CANDIDATO": "ato dentro da janela do INLABS com candidato localizado; exige conferência",
    "INLABS_JANELA_EXPIRADA_COLECOES_HISTORICAS": "ato pós-2020 fora da janela móvel; depende de coleções históricas",
    "ANTERIOR_2020_COLECOES_HISTORICAS": "ato anterior a 2020; depende de coleções históricas",
}


def carregar() -> dict[str, Any]:
    return json.loads(HISTORY.read_text(encoding="utf-8"))


def salvar(history: dict[str, Any]) -> None:
    cjhttp.atomic_write(
        HISTORY, json.dumps(history, ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    )


def data_do_evento(version: dict[str, Any]) -> dt.date | None:
    for campo in ("eventDate", "signedAt", "publishedAt"):
        valor = version.get(campo)
        if not valor:
            continue
        try:
            return dt.date.fromisoformat(str(valor)[:10])
        except ValueError:
            continue
    return None


def sonda_offline() -> dict[str, Any]:
    return {
        "executadoEm": None, "modo": "offline", "resultados": [],
        "resumo": "sonda não executada (--offline)",
    }


def executar_sonda(history: dict[str, Any]) -> dict[str, Any]:
    """Sonda poucas URLs: uma amostra dos eventos + uma edição do INLABS."""
    urls: list[str] = []
    for entry in history.get("entries", {}).values():
        for version in entry.get("versions", []):
            if version.get("recoveryStatus") != "EVENT_ONLY":
                continue
            url = version.get("evidenceUrl")
            if url and url not in urls:
                urls.append(url)
            if len(urls) >= 3:
                break
        if len(urls) >= 3:
            break

    resultados: list[dict[str, Any]] = []
    for url in urls:
        resultado = cjhttp.fetch_bytes(url, source="dou-consulta", attempts=1)
        resultados.append({
            "fonte": "dou-consulta", "url": url, "status": resultado.status,
            "httpStatus": resultado.http_status, "erro": resultado.error,
            "tentadoEm": resultado.fetched_at,
        })

    # Uma única tentativa de edição do INLABS; sem credencial, registra o motivo.
    email = os.environ.get("CJ_INLABS_EMAIL", "")
    senha = os.environ.get("CJ_INLABS_PASSWORD", "")
    if email and senha:
        import connectors_inlabs
        try:
            conector = connectors_inlabs.InlabsConnector(email=email, senha=senha)
            referencia = f"{(dt.date.today() - dt.timedelta(days=1)).isoformat()}/DO1"
            documento = conector.resolver(referencia)
            resultados.append({
                "fonte": "inlabs", "url": documento.url,
                "status": documento.status, "httpStatus": None,
                "erro": documento.erro, "tentadoEm": documento.fetched_at,
                "referencia": referencia,
            })
        except Exception as exc:  # o conector não deve derrubar a fase
            resultados.append({
                "fonte": "inlabs", "url": connectors_inlabs.LOGIN_URL,
                "status": "ERROR", "httpStatus": None,
                "erro": f"{type(exc).__name__}: {exc}",
                "tentadoEm": dt.datetime.now(dt.timezone.utc).isoformat(),
            })
    else:
        resultados.append({
            "fonte": "inlabs", "url": "https://inlabs.in.gov.br/logar.php",
            "status": "NAO_TENTADO", "httpStatus": None,
            "erro": "credenciais ausentes: CJ_INLABS_EMAIL/CJ_INLABS_PASSWORD",
            "tentadoEm": None,
        })

    return {
        "executadoEm": dt.datetime.now(dt.timezone.utc).isoformat(),
        "modo": "rede", "resultados": resultados,
        "resumo": "sonda limitada; nenhuma fonte foi martelada",
    }


def carregar_sonda(forcar: bool, offline: bool, history: dict[str, Any]) -> dict[str, Any]:
    if offline:
        return sonda_offline()
    if not forcar and PROBE_FILE.exists():
        try:
            return json.loads(PROBE_FILE.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            pass
    sonda = executar_sonda(history)
    cjhttp.atomic_write(
        PROBE_FILE, json.dumps(sonda, ensure_ascii=False, indent=2, sort_keys=True) + "\n"
    )
    return sonda


def fonte_disponivel(sonda: dict[str, Any], fonte: str) -> bool:
    for item in sonda.get("resultados", []):
        if item.get("fonte") == fonte and item.get("status") == "OK":
            return True
    return False


def indexar_sonda(sonda: dict[str, Any]) -> dict[str, dict[str, Any]]:
    return {item.get("url", ""): item for item in sonda.get("resultados", []) if item.get("url")}


def decidir(
    version: dict[str, Any], hoje: dt.date, inlabs_ok: bool
) -> dict[str, Any]:
    data = data_do_evento(version)
    url = version.get("evidenceUrl") or ""
    dentro_janela = bool(data and data >= hoje - dt.timedelta(days=JANELA_DIAS))
    pos2020 = bool(data and data >= CORTE_2020)

    if not url:
        status = "SEM_URL_REGISTRADA"
    elif dentro_janela and not inlabs_ok:
        status = "JANELA_INLABS_FONTE_INDISPONIVEL"
    elif dentro_janela and inlabs_ok:
        status = "JANELA_INLABS_NAO_INDEXADO"
    elif pos2020:
        status = "INLABS_JANELA_EXPIRADA_COLECOES_HISTORICAS"
    else:
        status = "ANTERIOR_2020_COLECOES_HISTORICAS"

    return {
        "status": status,
        "motivo": STATUS_DECISAO[status],
        "atoData": data.isoformat() if data else None,
        "atoNome": version.get("normCausa"),
        "janelaInlabs": dentro_janela,
        "pos2020": pos2020,
        "fonte": "inlabs" if dentro_janela else "colecoes-historicas",
        "url": url or None,
    }


def aplicar(history: dict[str, Any], sonda: dict[str, Any]) -> dict[str, Any]:
    hoje = dt.date.today()
    inlabs_ok = fonte_disponivel(sonda, "inlabs")
    tentativas_por_url = indexar_sonda(sonda)

    decisoes = collections.Counter()
    atos: dict[str, dict[str, Any]] = {}
    tentativas = 0

    for entry in history.get("entries", {}).values():
        tentativas_entrada: list[dict[str, Any]] = []
        for version in entry.get("versions", []):
            if version.get("recoveryStatus") != "EVENT_ONLY":
                continue
            decisao = decidir(version, hoje, inlabs_ok)
            version["recoveryDecision"] = decisao
            decisoes[decisao["status"]] += 1
            nome = decisao.get("atoNome") or "ato não identificado"
            ato = atos.setdefault(nome, {
                "ato": nome, "status": decisao["status"],
                "motivo": decisao["motivo"], "data": decisao["atoData"],
                "versoes": 0, "urls": set(),
            })
            ato["versoes"] += 1
            if decisao.get("url"):
                ato["urls"].add(decisao["url"])
            tentativa = tentativas_por_url.get(decisao.get("url") or "")
            if tentativa:
                tentativas_entrada.append({
                    "source": tentativa["fonte"], "url": tentativa["url"],
                    "status": tentativa["status"],
                    "httpStatus": tentativa.get("httpStatus"),
                    "error": tentativa.get("erro") or "",
                    "attemptedAt": tentativa.get("tentadoEm"),
                })
        if tentativas_entrada:
            # Deduplica tentativas idênticas dentro da mesma entrada.
            vistos = set()
            unicas = []
            for item in tentativas_entrada:
                chave = (item["source"], item["url"], item["status"])
                if chave in vistos:
                    continue
                vistos.add(chave)
                unicas.append(item)
            entry["recoveryAttempts"] = unicas
            tentativas += len(unicas)

    recuperados = sum(
        1 for entry in history.get("entries", {}).values()
        for version in entry.get("versions", [])
        if version.get("recoveryStatus") == "CONFIRMED_FULL"
        and version.get("recoveryDecision", {}).get("status") == "JANELA_INLABS_CANDIDATO"
    )

    resumo = {
        "fase": "B",
        "executadoEm": dt.datetime.now(dt.timezone.utc).isoformat(),
        "hoje": hoje.isoformat(),
        "janelaInlabsDias": JANELA_DIAS,
        "inlabsDisponivel": inlabs_ok,
        "atosPendentes": len(atos),
        "versoesPendentes": sum(decisoes.values()),
        "decisoesPorVersao": dict(sorted(decisoes.items())),
        "atosPorDecisao": dict(sorted(collections.Counter(
            ato["status"] for ato in atos.values()).items())),
        "tentativasRegistradas": tentativas,
        "recuperados": recuperados,
        "sonda": sonda.get("resumo"),
        "fonte": "tools/recovery_b.py",
    }
    return {"resumo": resumo, "atos": atos}


def atualizar_recovery(history: dict[str, Any], resultado: dict[str, Any]) -> None:
    recovery = history.setdefault("recovery", {})
    recovery.setdefault("baseline", {
        "origem": "v1.6",
        "actsFetched": recovery.get("actsFetched"),
        "actsMissing": recovery.get("actsMissing"),
        "actsTotal": recovery.get("actsTotal"),
        "recovered": recovery.get("recovered"),
        "ambiguous": recovery.get("ambiguous"),
        "subdivisionMismatch": recovery.get("subdivisionMismatch"),
        "revogacoesSemTexto": recovery.get("revogacoesSemTexto"),
    })
    recovery.setdefault("phases", {})["B"] = resultado["resumo"]
    recovery["bySource"] = {
        "senado": {"eventos": True, "redacao": False},
        "normas.leg.br": {"redacao": True, "documentos": (recovery.get("sources") or {}).get("normas.leg.br", 0)},
        "planalto": {"redacao": True, "documentos": (recovery.get("sources") or {}).get("Planalto", 0)},
        "inlabs": {"redacao": False, "disponivel": resultado["resumo"]["inlabsDisponivel"]},
        "dou-consulta": {"redacao": False, "tentativas": resultado["resumo"]["tentativasRegistradas"]},
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--probe", action="store_true", help="sondar a rede agora")
    parser.add_argument("--offline", action="store_true", help="não tocar a rede")
    args = parser.parse_args()

    history = carregar()
    sonda = carregar_sonda(args.probe, args.offline, history)
    resultado = aplicar(history, sonda)
    atualizar_recovery(history, resultado)
    salvar(history)

    resumo = resultado["resumo"]
    STATE.mkdir(parents=True, exist_ok=True)
    cjhttp.atomic_write(
        SUMMARY_FILE,
        json.dumps({"resumo": resumo, "atos": {
            nome: {**ato, "urls": sorted(ato["urls"])}
            for nome, ato in resultado["atos"].items()
        }}, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
    )
    print(json.dumps(resumo, ensure_ascii=False, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
