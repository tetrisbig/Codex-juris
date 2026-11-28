#!/usr/bin/env python3
"""E1–E3/E5: piloto de proposições em curso, com coleta via ``cjhttp``.

Uso::

    python3 tools/proposicoes_e.py --desde 2026-11-20 --ate 2026-11-27

O script:
* usa apenas os conectores oficiais (Câmara v2 e Senado ``/processo``);
* aplica o detector conservador de ``impacto_e.py``;
* deduplica proposições bicamerais somente quando sigla+número+ano conferem;
* grava um snapshot datado em ``tools/state/proposicoes/`` (cache, não versionado)
  para diferenciar mudanças de status entre execuções;
* escreve ``app/src/main/assets/proposicoes/proposicoes.json`` de forma atômica.

Nenhuma redação, vigência ou `recoveryStatus` é alterado aqui.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import re
import sys
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "tools"))

import cjhttp  # noqa: E402
import impacto_e  # noqa: E402
import overlay_e3 as oe  # noqa: E402
from connectors_camara import CamaraProposicoesConnector, extrair_detalhe, extrair_lista, extrair_tramitacoes  # noqa: E402
from connectors_senado import (  # noqa: E402
    SenadoProcessoConnector, extrair_processo, extrair_processos,
)

ASSETS = ROOT / "app/src/main/assets"
SAIDA = ASSETS / "proposicoes/proposicoes.json"
CACHE = ROOT / "tools/state/proposicoes"
REVISAO = ROOT / "docs/E3_REVISAO_AMOSTRA.md"
KIT = ROOT / "docs/E3_KIT_REVISAO.md"
TIPOS_CAMARA = ("PLP", "PLC", "PEC", "MPV", "PL")
LIMITE_SENADO = 200
# Fixado antes da revisão (C-09): não pode ser alterado depois de julgados os casos.
LIMIAR_PRECISAO = 0.90
# Chaves estáveis da triagem: métricas de rede não entram no documento gerado.
CONTAGENS_ESTAVEIS = (
    "candidatos_com_impacto", "descartados_ambiguous", "itens_coletados",
    "sem_referencia_ao_catalogo", "propostas_apos_dedupe", "situacao_tramitacao",
)


def md(valor: Any) -> str:
    """Texto seguro para célula de tabela, sem quebrar o pipe do Markdown."""
    return str(valor if valor is not None else "").replace("|", "\\|").replace("\r", " ").replace("\n", " ")

# Fechamentos explícitos: evita confundir "APROVADO PARECER NA COMISSÃO" (ainda
# em curso) com uma proposição encerrada. Na dúvida, classificação é desconhecida.
ENCERRADOS = (
    "perdeu a eficácia", "convertida em lei", "convertido em lei",
    "rejeitad", "arquivad", "sancionad", "prejudicad", "encerrad",
    "retirado pelo(a) autor(a)", "retirada pelo(a) autor(a)",
)

# Allowlist documentada: apenas descrições inequivocamente em curso nas duas
# casas. Qualquer situação fora desta lista é DESCONHECIDA, nunca "confirmada".
EM_TRAMITE_MARCADORES = (
    "aguardando",
    "tramitando",
    "com a relatoria",
    "aprovado parecer na comissão",
    "incluída na pauta",
    "incluido na pauta",
    "pronta para a pauta",
    "pronto para a pauta",
    "pronta para pauta",
    "pronto para pauta",
    "pronta para deliberação",
    "pronto para deliberação",
)


def classificar_tramitacao(item: dict[str, Any]) -> str:
    """Três estados explícitos; nunca infere 'em trâmite' de status ambíguo."""
    situacao = str(item.get("situacao") or "").strip().lower()
    tramitando = str(item.get("tramitando") or "").strip().lower()
    fechamento = any(marcador in situacao for marcador in ENCERRADOS)
    if fechamento:
        # Campos oficiais em conflito: não escolher um deles para "confirmar".
        return "DESCONHECIDA" if tramitando in ("sim", "s") else "ENCERRADA"
    if tramitando in ("não", "nao", "n"):
        return "ENCERRADA"
    if tramitando in ("sim", "s"):
        return "EM_TRAMITE"
    if any(marcador in situacao for marcador in EM_TRAMITE_MARCADORES):
        return "EM_TRAMITE"
    return "DESCONHECIDA"


def agora() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def chave(item: dict[str, Any]) -> str:
    sigla = re.sub(r"[^A-Z0-9]", "", str(item.get("sigla") or "").upper())
    numero = impacto_e.numero_limpo(str(item.get("numero") or ""))
    ano = str(item.get("ano") or "")
    return f"{sigla}-{numero}-{ano}" if sigla and numero != "0" and ano else ""


def coletar_camara(
    ano: int, paginas: int, desde: str = "", ate: str = ""
) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    conector = CamaraProposicoesConnector()
    itens: list[dict[str, Any]] = []
    falhas: list[str] = []
    estado = {"ano": ano, "paginas": paginas}
    if desde and ate:
        estado.update({"desde": desde, "ate": ate})
    for sigla in TIPOS_CAMARA:
        cursor = json.dumps({**estado, "siglaTipo": sigla}, sort_keys=True)
        for referencia in conector.atualizados_desde(cursor):
            documento = conector.resolver(referencia.identificador)
            pagina, _ = extrair_lista(documento)
            if documento.status != "OK":
                falhas.append(f"{sigla}: {documento.status} {documento.erro}".strip())
            itens.extend(pagina)
        # Uma pausa lógica entre tipos reduz risco de 429 sem depender de timers.
    cursor_final = {**estado, "siglaTipo": list(TIPOS_CAMARA)}
    return itens, {
        "tipos": list(TIPOS_CAMARA), "paginas": paginas, "falhas": falhas,
        "desde": desde, "ate": ate,
        "janela_semantica": "intervalo de tramitação (dataInicio/dataFim), confirmado no OpenAPI v2",
        "cursor": json.dumps(cursor_final, ensure_ascii=False, sort_keys=True),
    }


def coletar_senado(numdias: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    conector = SenadoProcessoConnector()
    cursor = json.dumps({"numdias": numdias, "tramitando": "S"})
    referencias = conector.atualizados_desde(cursor)
    itens: list[dict[str, Any]] = []
    falhas: list[str] = []
    for referencia in referencias:
        documento = conector.resolver(referencia.identificador)
        if documento.status != "OK":
            falhas.append(f"{documento.status} {documento.erro}".strip())
            continue
        itens.extend(extrair_processos(documento)[:LIMITE_SENADO])
    return itens, {
        "numdias": min(max(1, numdias), 30), "tramitando": "S",
        "limite_itens": LIMITE_SENADO, "falhas": falhas,
        "rota": conector.cobertura()["rota_atual"],
        "cursor": json.dumps({"numdias": min(max(1, numdias), 30), "tramitando": "S"},
                             ensure_ascii=False, sort_keys=True),
    }


def enriquecer(item: dict[str, Any], conector: Any, extrair: Any, tramitacoes: Any = None) -> dict[str, Any]:
    """Detalhe oficial somente para candidatos com impacto; falha vira lacuna."""
    copia = dict(item)
    copia["tramitacoes"] = []
    copia["lacunas"] = []
    if item.get("casa") == "CD":
        documento = conector.detalhe(item.get("uri") or "")
        detalhe = extrair(documento)
        if not detalhe:
            copia["lacunas"].append("DETALHE_CAMARA_INDISPONIVEL")
        else:
            for campo in ("situacao", "codSituacao", "dataSituacao", "tramitacao",
                          "ementaDetalhada", "keywords", "urlInteiroTeor", "urnFinal", "url"):
                if detalhe.get(campo):
                    copia[campo] = detalhe[campo]
        if tramitacoes is not None:
            doc_tram = tramitacoes(item.get("uri") or "")
            copia["tramitacoes"] = extrair_tramitacoes(doc_tram) if callable(extrair_tramitacoes) else []
    elif item.get("casa") == "SF":
        documento = conector.detalhe(item.get("id") or "")
        detalhe = extrair(documento)
        if not detalhe:
            copia["lacunas"].append("DETALHE_SENADO_INDISPONIVEL")
        else:
            for campo in ("sigla", "numero", "ano", "identificacao", "situacao",
                          "dataSituacao", "dataAtualizacao", "ementa",
                          "explicacaoEmenta", "url", "tramitacoes"):
                if detalhe.get(campo):
                    copia[campo] = detalhe[campo]
    if not copia.get("situacao"):
        copia["situacao"] = "STATUS_NAO_INFORMADO"
        copia["lacunas"].append("SITUACAO_NAO_INFORMADA")
    copia["url"] = str(copia.get("url") or "")
    if not copia["url"].startswith("https://"):
        copia["url"] = ""
        copia["lacunas"].append("URL_OFICIAL_NAO_HTTPS")
    return copia


def deduplicar(itens: list[dict[str, Any]]) -> tuple[list[dict[str, Any]], int]:
    """Só funde registros das duas casas com sigla+número+ano idênticos."""
    grupos: dict[str, list[dict[str, Any]]] = {}
    sem_chave: list[dict[str, Any]] = []
    for item in itens:
        chave_ = chave(item)
        if not chave_:
            sem_chave.append(item)
            continue
        grupos.setdefault(chave_, []).append(item)
    resultado: list[dict[str, Any]] = []
    pares = 0
    for chave_, grupo in sorted(grupos.items()):
        casas = {item.get("casa") for item in grupo}
        if len(casas) > 1 and len({item.get("id") for item in grupo}) > 1:
            pares += 1
        base = max(grupo, key=lambda x: (bool(x.get("situacao") and x["situacao"] != "STATUS_NAO_INFORMADO"),
                                         len(x.get("tramitacoes") or [])))
        proposta = {
            "id": chave_,
            "sigla": str(base.get("sigla") or "").upper(),
            "numero": str(base.get("numero") or ""),
            "ano": str(base.get("ano") or ""),
            "ementa": base.get("ementa") or "",
            "situacao": base.get("situacao") or "STATUS_NAO_INFORMADO",
            "situacaoTramitacao": classificar_tramitacao(base),
            "codSituacao": base.get("codSituacao", ""),
            "dataSituacao": base.get("dataSituacao", ""),
            "dataAtualizacao": base.get("dataAtualizacao") or base.get("dataSituacao", ""),
            "url": base.get("url", ""),
            "tramitacoes": base.get("tramitacoes") or [],
            "fontes": [
                {
                    "casa": item.get("casa", ""),
                    "id": str(item.get("id") or ""),
                    "url": item.get("url") or item.get("uri") or "",
                    "situacao": item.get("situacao") or "STATUS_NAO_INFORMADO",
                }
                for item in grupo
            ],
            "targets": base.get("targets") or [],
            "lacunas": sorted({lacuna for item in grupo for lacuna in item.get("lacunas") or []}),
        }
        resultado.append(proposta)
    for item in sem_chave:
        item["id"] = item.get("id") or "sem-chave"
        item.setdefault("fontes", [{"casa": item.get("casa", ""), "id": str(item.get("id") or ""),
                                    "url": item.get("url") or item.get("uri") or "",
                                    "situacao": item.get("situacao") or "STATUS_NAO_INFORMADO"}])
        item.setdefault("targets", [])
        item.setdefault("lacunas", ["CHAVE_PROPOSICAO_INCOMPLETA"])
        item["situacaoTramitacao"] = classificar_tramitacao(item)
        resultado.append(item)
    return resultado, pares


def snapshot(propostas: list[dict[str, Any]], ate: str) -> dict[str, Any]:
    CACHE.mkdir(parents=True, exist_ok=True)
    nome = re.sub(r"[^0-9]", "", ate)[:8] or "sem-data"
    destino = CACHE / f"snapshot-{nome}.json"
    atual = {item["id"]: item.get("situacao") or "" for item in propostas}
    anteriores = sorted(p for p in CACHE.glob("snapshot-*.json") if p != destino)
    mudancas: list[dict[str, str]] = []
    if anteriores:
        try:
            anterior = json.loads(anteriores[-1].read_text(encoding="utf-8"))
        except (OSError, ValueError):
            anterior = {}
        for identificador, situacao in sorted(atual.items()):
            antes = anterior.get(identificador)
            if antes and antes != situacao:
                mudancas.append({
                    "id": identificador, "de": antes, "para": situacao,
                    "detectadoEm": ate,
                })
    cjhttp.atomic_write(destino, json.dumps(atual, ensure_ascii=False, indent=2, sort_keys=True))
    return {"arquivo": destino.name, "mudancas": mudancas}


def escrever_revisao(
    propostas: list[dict[str, Any]], janela: dict[str, str], estat: dict,
    contagens: dict[str, int],
) -> None:
    """Renderiza detecção + overlay. Documento gerado; nunca é fonte de verdade."""
    estaveis = {chave: estat[chave] for chave in CONTAGENS_ESTAVEIS if chave in estat}
    linhas = [
        "# E3 — revisão manual da amostra de impacto",
        "",
        f"Janela: {janela.get('desde') or '—'} a {janela.get('ate') or '—'}.",
        "Critério: só é exibida relação com evidência literal na ementa e uma única norma do catálogo.",
        "Fonte de verdade dos vereditos: `docs/E3_REVISOES_APROVADAS.json`.",
        "Documento gerado: edições manuais são sobrescritas na próxima execução.",
        "Lote para preenchimento: `docs/E3_KIT_REVISAO.md`.",
        "'Situação da proposição' refere-se à tramitação, nunca ao impacto confirmado.",
        "",
        "| Proposição | propositionRef | targetKey | Norma do catálogo | Dispositivos | Método "
        "| Evidência detectada | Situação da proposição | Veredito | Revisado por | Revisado em "
        "| URL conferida | Observação |",
        "|---|---|---|---|---|---|---|---|---|---|---|---|---|",
    ]
    for item in propostas:
        rotulo = (f"{item.get('sigla')} {item.get('numero')}/{item.get('ano')} "
                  f"({item.get('id')})")
        for alvo in item.get("targets") or []:
            linhas.append(
                f"| {md(rotulo)} "
                f"| {md(item.get('id'))} | {md(alvo.get('targetKey'))} "
                f"| `{md(alvo.get('normUid'))}` "
                f"| {md(', '.join(alvo.get('articleNumbers') or []) or '—')} "
                f"| {md(alvo.get('method'))} | {md(alvo.get('evidence'))} "
                f"| {md(item.get('situacaoTramitacao'))} | {md(oe.veredito_do_alvo(alvo))} "
                f"| {md(alvo.get('reviewedBy'))} | {md(alvo.get('reviewedAt'))} "
                f"| {md(alvo.get('evidenceUrl'))} | {md(alvo.get('reviewNote'))} |"
            )
    if sum(1 for p in propostas for _ in (p.get("targets") or [])) == 0:
        linhas.append("| — | — | — | — | — | — | nenhum impacto detectado na janela | — | — | — | — | — | — |")
    linhas += [
        "",
        "Contagens de revisão: " + json.dumps(contagens, ensure_ascii=False, sort_keys=True),
        "Contagens da triagem: " + json.dumps(estaveis, ensure_ascii=False, sort_keys=True),
        "",
    ]
    cjhttp.atomic_write(REVISAO, "\n".join(linhas))


def escrever_kit(propostas: list[dict[str, Any]], janela: dict[str, str]) -> None:
    """Lote legível para o revisor: uma linha por alvo, com campos a preencher."""
    linhas = [
        "# E3 — lote de revisão humana (C-09)",
        "",
        f"Janela: {janela.get('desde') or '—'} a {janela.get('ate') or '—'}.",
        "Uma linha por alvo. Preencha apenas as três últimas colunas.",
        "",
        "Instruções do revisor:",
        "1. Conferir sempre na fonte oficial, abrindo a URL da proposição indicada.",
        "2. Marcar `CONFIRMED` somente se a norma/dispositivo indicado for realmente atingido.",
        "3. Caso contrário, marcar `REJECTED` e informar o motivo na Observação (obrigatório).",
        "4. Em dúvida: não confirmar — deixar o veredito em branco e anotar a dúvida.",
        "5. Usar URL HTTPS oficial da Câmara ou do Senado como evidência conferida.",
        f"Limiar de precisão fixado antes da revisão: ≥ {int(LIMIAR_PRECISAO * 100)}% "
        "de acerto entre os casos efetivamente julgados.",
        "Depois de preenchido, o lote é importado para `docs/E3_REVISOES_APROVADAS.json`;",
        "o overlay é a única fonte de verdade e sobrevive às reexecuções.",
        "",
        "| Proposição (tipo/número/ano) | propositionRef | targetKey | Norma-alvo "
        "| Dispositivo-alvo | Ementa resumida | URL oficial da proposição "
        "| Veredito (CONFIRMED/REJECTED) | Evidência conferida (URL) | Observação |",
        "|---|---|---|---|---|---|---|---|---|---|",
    ]
    for item in propostas:
        fontes = item.get("fontes") or []
        url = str(item.get("url") or "") or str((fontes[0] or {}).get("url") or "")
        ementa = md(str(item.get("ementa") or "").strip()[:160])
        rotulo = f"{item.get('sigla')} {item.get('numero')}/{item.get('ano')}"
        for alvo in item.get("targets") or []:
            status = alvo.get("reviewStatus") or "PENDENTE"
            veredito = {"CONFIRMADO": "CONFIRMED", "REJEITADO": "REJECTED"}.get(status, "—")
            linhas.append(
                f"| {md(rotulo)} "
                f"| {md(item.get('id'))} | {md(alvo.get('targetKey'))} "
                f"| `{md(alvo.get('normUid'))}` "
                f"| {md(', '.join(alvo.get('articleNumbers') or []) or '—')} "
                f"| {ementa or '—'} | {md(url or '—')} | {veredito} "
                f"| {md(alvo.get('evidenceUrl') or '—')} "
                f"| {md(alvo.get('reviewNote') or '—')} |"
            )
    if sum(1 for p in propostas for _ in (p.get("targets") or [])) == 0:
        linhas.append("| — | — | — | — | — | nenhum impacto detectado na janela | — | — | — | — |")
    linhas.append("")
    cjhttp.atomic_write(KIT, "\n".join(linhas))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--desde", default="",
        help="dataInicio da Câmara: início do intervalo de tramitação (AAAA-MM-DD)",
    )
    parser.add_argument(
        "--ate", default=dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d"),
        help="dataFim da Câmara: fim do intervalo de tramitação (AAAA-MM-DD)",
    )
    parser.add_argument("--paginas", type=int, default=1)
    parser.add_argument(
        "--numdias", type=int, default=7,
        help="Senado /processo: dias relativos à requisição (máximo 30)",
    )
    args = parser.parse_args()

    cjhttp.reset()
    raiz_ano = args.ate[:4]
    catalogo = impacto_e.carregar_catalogo(ASSETS)
    brutos, meta_camara = coletar_camara(int(raiz_ano), args.paginas, args.desde, args.ate)
    senado, meta_senado = coletar_senado(args.numdias)
    brutos.extend(senado)

    candidatos: list[dict[str, Any]] = []
    ambiguos: list[dict[str, Any]] = []
    sem_referencia = 0
    por_tipo: dict[str, int] = {}
    for item in brutos:
        tipo = str(item.get("sigla") or "").upper()
        por_tipo[tipo] = por_tipo.get(tipo, 0) + 1
        resultado = impacto_e.detectar(item.get("ementa") or "", catalogo)
        if resultado["descartados"]:
            ambiguos.append({"id": item.get("id"), "ementa": item.get("ementa", ""),
                             "normas": [x["normUid"] for x in resultado["descartados"]]})
            continue
        if not resultado["aceitos"]:
            sem_referencia += 1
            continue
        copia = dict(item)
        copia["targets"] = resultado["aceitos"]
        candidatos.append(copia)

    camara = CamaraProposicoesConnector()
    sen_conn = SenadoProcessoConnector()
    enriquecidos = [
        enriquecer(item, camara if item.get("casa") == "CD" else sen_conn,
                   extrair_detalhe if item.get("casa") == "CD" else extrair_processo,
                   camara.tramitacoes if item.get("casa") == "CD" else None)
        for item in candidatos
    ]
    propostas, pares = deduplicar(enriquecidos)
    propostas.sort(key=lambda x: (x.get("sigla", ""), impacto_e.numero_limpo(x.get("numero", "")),
                                  x.get("ano", "")))
    # C-09: overlay é lido antes de qualquer escrita; decisão ausente = PENDENTE.
    overlay = oe.carregar()
    contagens = oe.aplicar(propostas, overlay)
    snap = snapshot(propostas, args.ate)

    estat = {
        "normas_no_catalogo": len(catalogo),
        "itens_coletados": len(brutos),
        "itens_por_tipo": dict(sorted(por_tipo.items())),
        "sem_referencia_ao_catalogo": sem_referencia,
        "descartados_ambiguous": len(ambiguos),
        "candidatos_com_impacto": len(candidatos),
        "propostas_apos_dedupe": len(propostas),
        "situacao_tramitacao": {
            estado: sum(1 for p in propostas if p.get("situacaoTramitacao") == estado)
            for estado in ("EM_TRAMITE", "ENCERRADA", "DESCONHECIDA")
        },
        "revisao": contagens,
        "pares_bicamerais_fundidos": pares,
        "mudancas_de_status": len(snap["mudancas"]),
        "fontes": {nome: {
            "requisicoes": dados["requests"], "cache_hits": dados["cache_hits"],
            "falhas": dados["failures"], "bytes": dados["bytes"],
        } for nome, dados in sorted(cjhttp.summary().items())},
    }
    resultado = {
        "contract_version": 1,
        "checkedAt": agora(),
        "janela": {
            "desde": args.desde, "ate": args.ate,
            "camara": "dataInicio/dataFim aplicados ao intervalo de tramitação",
            "senado": "numdias relativo à requisição; --ate não altera a janela do Senado",
        },
        "coleta": {"camara": meta_camara, "senado": meta_senado},
        "estatisticas": estat,
        "mudancasStatus": snap["mudancas"],
        "lacunas": [
            "Sem inteiro teor: impacto avaliado somente na ementa (heurística conservadora).",
            "Câmara v2 não publica limite numérico de requisições; cadência sequencial por tipo.",
            "Senado usa janela relativa (numdias); não há parâmetro absoluto equivalente a --ate/--desde.",
        ],
        "propositions": propostas,
    }
    cjhttp.atomic_write(SAIDA, json.dumps(resultado, ensure_ascii=False, indent=2, sort_keys=True) + "\n")
    escrever_revisao(propostas, resultado["janela"], estat, contagens)
    escrever_kit(propostas, resultado["janela"])
    print(json.dumps({
        "asset": str(SAIDA.relative_to(ROOT)), "snapshot": snap["arquivo"],
        "estatisticas": estat, "revisao": contagens, "ambiguidades": ambiguos[:5],
    }, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
