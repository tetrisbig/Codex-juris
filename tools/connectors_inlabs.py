#!/usr/bin/env python3
"""Conector INLABS/DOU (Fase B da v1.7).

Rotas confirmadas no repositório oficial da Imprensa Nacional
(``Imprensa-Nacional/inlabs``, ``public/python/inlabs-auto-download-xml.py``):

* login:  ``POST https://inlabs.in.gov.br/logar.php`` (``email``, ``password``)
* edição: ``GET  https://inlabs.in.gov.br/index.php?p=AAAA-MM-DD&dl=AAAA-MM-DD-DO1.zip``
* o download exige o cookie ``inlabs_session_cookie`` e o header ``origem``.

Nada aqui inventa rota: se o portal estiver em manutenção (como em
2026-11-27), o conector devolve ``DocumentoCru`` com status de erro e o
orquestrador registra a indisponibilidade. Credenciais vêm **somente** de
``CJ_INLABS_EMAIL``/``CJ_INLABS_PASSWORD``; nenhuma é gravada em arquivo.
"""

from __future__ import annotations

import datetime as dt
import os
import re
from typing import Any

import cjhttp
import dou_parser
from connectors import Conector, DocumentoCru, Referencia

BASE = "https://inlabs.in.gov.br"
LOGIN_URL = f"{BASE}/logar.php"
ORIGEM = "736372697074"  # valor usado pelo script oficial ("script" em hex)
COOKIE_NAME = "inlabs_session_cookie"
SECOES = ("DO1", "DO2", "DO3", "DO1E", "DO2E", "DO3E")
JANELA_DIAS = 120  # janela móvel documentada: ~4 meses


class InlabsConnector(Conector):
    nome = "inlabs"

    def __init__(
        self,
        email: str | None = None,
        senha: str | None = None,
        hoje: dt.date | None = None,
        cookie: str | None = None,
    ):
        self.email = email if email is not None else os.environ.get("CJ_INLABS_EMAIL", "")
        self.senha = senha if senha is not None else os.environ.get("CJ_INLABS_PASSWORD", "")
        self.hoje = hoje or dt.date.today()
        self._cookie_override = cookie
        self._autenticado = False
        self.ultimo_erro = ""

    # ------------------------------------------------------------------ #
    # Contrato do conector
    # ------------------------------------------------------------------ #

    def cobertura(self) -> dict[str, Any]:
        inicio = self.hoje - dt.timedelta(days=JANELA_DIAS)
        return {
            "fonte": "INLABS/Imprensa Nacional",
            "tipo": "edicoes completas do DOU em XML",
            "secoes": list(SECOES),
            "janelaInicio": inicio.isoformat(),
            "janelaFim": self.hoje.isoformat(),
            "janelaDias": JANELA_DIAS,
            "historicoAnterior": "depende das coleções históricas da Imprensa Nacional",
            "autenticacao": "login com CJ_INLABS_EMAIL/CJ_INLABS_PASSWORD",
            "observacao": "janela móvel de ~4 meses; não cobre atos antigos",
        }

    def atualizados_desde(self, cursor: str) -> list[Referencia]:
        """Datas/seções a baixar a partir de ``cursor`` (``AAAA-MM-DD``).

        O cursor é opaco para o orquestrador; aqui é a última data processada.
        Nunca ultrapassa a janela do INLABS nem o dia corrente.
        """
        inicio_janela = self.hoje - dt.timedelta(days=JANELA_DIAS)
        try:
            ultima = dt.date.fromisoformat(cursor) if cursor else inicio_janela
        except ValueError:
            ultima = inicio_janela
        inicio = max(ultima + dt.timedelta(days=1), inicio_janela)
        referencias: list[Referencia] = []
        dia = inicio
        while dia <= self.hoje:
            for secao in SECOES:
                referencias.append(Referencia(
                    identificador=f"{dia.isoformat()}/{secao}",
                    atualizado_em=dia.isoformat(),
                    meta={"data": dia.isoformat(), "secao": secao},
                ))
            dia += dt.timedelta(days=1)
        return referencias

    def resolver(self, referencia: str) -> DocumentoCru:
        """Baixa o ZIP de uma edição. ``referencia`` = ``AAAA-MM-DD/DO1``."""
        data, _, secao = referencia.partition("/")
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", data) or secao not in SECOES:
            return DocumentoCru(
                referencia=referencia, bytes=b"", mime_type="", url="",
                fetched_at=dt.datetime.now(dt.timezone.utc).isoformat(),
                status="ERROR", erro="referência inválida; use AAAA-MM-DD/DO1",
            )
        if not self._garantir_login():
            return DocumentoCru(
                referencia=referencia, bytes=b"", mime_type="", url=LOGIN_URL,
                fetched_at=dt.datetime.now(dt.timezone.utc).isoformat(),
                status="ERROR", erro=self.ultimo_erro or "login indisponível",
            )
        url = f"{BASE}/index.php?p={data}&dl={data}-{secao}.zip"
        resultado = cjhttp.fetch_bytes(
            url, source=self.nome, accept="application/zip",
            headers={"Cookie": f"{COOKIE_NAME}={self._cookie()}", "origem": ORIGEM},
        )
        return DocumentoCru(
            referencia=referencia, bytes=resultado.content,
            mime_type=resultado.mime_type or "application/zip", url=url,
            fetched_at=resultado.fetched_at, status=resultado.status,
            erro=resultado.error,
        )

    # ------------------------------------------------------------------ #
    # Login e índice
    # ------------------------------------------------------------------ #

    def _cookie(self) -> str:
        return self._cookie_override or cjhttp.cookie(COOKIE_NAME)

    def _garantir_login(self) -> bool:
        if self._autenticado and self._cookie():
            return True
        if not self.email or not self.senha:
            self.ultimo_erro = "credenciais ausentes: defina CJ_INLABS_EMAIL/CJ_INLABS_PASSWORD"
            return False
        if self._cookie_override:
            self._autenticado = True
            return True
        resultado = cjhttp.post_form(
            LOGIN_URL, {"email": self.email, "password": self.senha},
            source=self.nome,
        )
        if resultado.status != "OK":
            self.ultimo_erro = f"login indisponível: {resultado.error or resultado.status}"
            return False
        if not self._cookie():
            self.ultimo_erro = "login respondeu sem cookie de sessão"
            return False
        self._autenticado = True
        return True

    def indexar(self, documento: DocumentoCru, data: str, secao: str) -> dict[str, Any]:
        """Converte o ZIP em índice local de matérias (determinístico)."""
        if documento.vazio:
            return {"data": data, "secao": secao, "materias": [], "erros": [{
                "arquivo": "", "erro": documento.erro or documento.status,
            }]}
        materias, erros = dou_parser.parse_zip(documento.bytes)
        indice = []
        for materia in materias:
            item = materia.resumo()
            item["referencia"] = f"DOU:{data}:{secao}:{materia.id}"
            item["normaTratada"] = dou_parser.norma_tratada(materia.ementa, materia.texto)
            item["revogacoes"] = dou_parser.extrair_revogacoes(materia.texto)
            item["vigencia"] = dou_parser.extrair_vigencia(materia.texto)
            indice.append(item)
        return {"data": data, "secao": secao, "materias": indice, "erros": erros}


def procurar_por_norma(
    materias: list[dict[str, Any]], tipo: str, numero: str, ano: str
) -> list[dict[str, Any]]:
    """Candidatos cuja ementa/texto cita a norma informada.

    Heurística conservadora: exige tipo + número + ano no mesmo trecho. Não
    decide que a matéria *altera* a norma; apenas reduz a fila de leitura.
    """
    tipo_re = re.escape(tipo).replace(r"\ ", r"\s+")
    padrao = re.compile(
        rf"{tipo_re}\s*n[º°o]?\.?\s*{re.escape(numero)}\s*(?:,|\s)\s*(?:de\s*)?"
        rf"(?:\d{{1,2}}\s+de\s+\w+\s+de\s+)?{ano}\b",
        re.I,
    )
    achados = []
    for materia in materias:
        corpo = f"{materia.get('ementa', '')}\n{materia.get('identifica', '')}"
        if padrao.search(corpo):
            achados.append(materia)
    return achados
