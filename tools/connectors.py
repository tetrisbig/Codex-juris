#!/usr/bin/env python3
"""Molde único de conector de fontes oficiais (v1.7, Apêndice B).

Nenhum coletor faz HTTP direto: todos implementam esta interface e delegam o
download para ``cjhttp``. Um conector nunca lança exceção para o orquestrador —
falhas viram ``DocumentoCru.status``.
"""

from __future__ import annotations

import datetime as dt
from abc import ABC, abstractmethod
from dataclasses import dataclass
from typing import Any

import cjhttp


@dataclass
class DocumentoCru:
    referencia: str
    bytes: bytes
    mime_type: str
    url: str
    fetched_at: str
    status: str = "OK"           # OK | NOT_FOUND | ERROR
    erro: str = ""

    @property
    def vazio(self) -> bool:
        return self.status != "OK" or not self.bytes


@dataclass
class Referencia:
    identificador: str
    atualizado_em: str = ""
    meta: dict[str, Any] | None = None


class Conector(ABC):
    nome: str = "sem-nome"

    @abstractmethod
    def cobertura(self) -> dict:
        """Janela temporal, abrangência e escopo do que a fonte fornece."""

    @abstractmethod
    def atualizados_desde(self, cursor: str) -> list[Referencia]:
        """Referências alteradas desde um cursor opaco da própria fonte."""

    @abstractmethod
    def resolver(self, referencia: str) -> DocumentoCru:
        """Documento cru canônico para uma referência."""

    def _baixar(self, url: str, accept: str = "*/*") -> DocumentoCru:
        resultado = cjhttp.fetch_bytes(url, source=self.nome, accept=accept)
        return DocumentoCru(
            referencia=url, bytes=resultado.content, mime_type=resultado.mime_type,
            url=url, fetched_at=resultado.fetched_at, status=resultado.status,
            erro=resultado.error,
        )


def agora() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat()
