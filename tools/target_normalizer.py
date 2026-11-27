#!/usr/bin/env python3
"""Normalizador único de alvos de dispositivo (Fase C / C1).

Entradas observadas nos 6.353 eventos e 1.361 vides do Senado usam formas
como ``Art. 1.228, § 2º, Inciso III`` e ``art. 1228, parágrafo 2, III``.
A chave produzida é estável e idempotente: normalizar a própria chave devolve
a mesma chave. Nenhuma inferência é feita sobre o texto da norma: se o rótulo
não contiver artigo, o resultado é ``None`` e o caso vai para quarentena.
"""

from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass

_ROMAN = {"I": 1, "V": 5, "X": 10, "L": 50, "C": 100, "D": 500, "M": 1000}
_ROMAN_RE = re.compile(r"^[ivxlcdm]{1,7}$")
_KEY_RE = re.compile(
    r"^A:(?P<article>[0-9]+[A-Z0-9-]*)(?:\|P:(?P<paragraph>[CU0-9][A-Z0-9-]*))?"
    r"(?:\|I:(?P<inciso>[0-9][A-Z0-9-]*))?"
    r"(?:\|L:(?P<alinea>[a-z]))?"
    r"(?:\|T:(?P<item>[0-9][A-Z0-9-]*))?"
    r"(?:\|C:(?P<caput>[01]))?(?:\|N:(?P<penalty>[01]))?$"
)
_IGNORE_PARTS = {"", "caput", "apenas o caput", "pena", "penalidade", "pena penalidade"}


def _ascii(value: str) -> str:
    # Os indicadores ordinais não são marcas de acento: NFKD transforma 'º'
    # em 'o'. Removê-los antes evita chaves como 'A:5O' ou 'P:2O'.
    clean = (value or "").replace("º", "").replace("°", "").replace("ª", "")
    text = unicodedata.normalize("NFKD", clean)
    return "".join(ch for ch in text if not unicodedata.combining(ch)).lower()


def _roman_to_int(token: str) -> str:
    """Converte algarismos romanos; devolve o próprio token se não for romano."""
    upper = token.upper().rstrip(".")
    if not _ROMAN_RE.match(upper.lower()):
        return token.upper()
    total = 0
    previous = 0
    for char in reversed(upper):
        value = _ROMAN[char]
        total = total - value if value < previous else total + value
        previous = max(previous, value)
    return str(total)


def _token(value: str) -> str:
    """Normaliza um identificador: '2º' -> '2', 'iii' -> '3', '5-a' -> '5-A'."""
    value = (value or "").strip().rstrip(".)").replace("º", "").replace("°", "")
    value = value.replace(" ", "").replace(".", "").replace(",", "")
    if _ROMAN_RE.match(value.lower()):
        return _roman_to_int(value)
    digits = re.sub(r"\D", "", value)
    prefix = digits or ""
    suffix = re.sub(r"^[0-9]+", "", value).upper()
    return (prefix + suffix) or value.upper()


@dataclass(frozen=True)
class Target:
    article: str
    paragraph: str = "C"       # C = caput, U = parágrafo único
    inciso: str | None = None
    alinea: str | None = None
    item: str | None = None
    caput_only: bool = False
    penalty: bool = False

    @property
    def key(self) -> str:
        parts = [f"A:{self.article}", f"P:{self.paragraph}"]
        if self.inciso:
            parts.append(f"I:{self.inciso}")
        if self.alinea:
            parts.append(f"L:{self.alinea}")
        if self.item:
            parts.append(f"T:{self.item}")
        if self.caput_only:
            parts.append("C:1")
        if self.penalty:
            parts.append("N:1")
        return "|".join(parts)


def parse_target(label: str) -> Target | None:
    """Interpreta um rótulo oficial; ``None`` quando não há artigo identificável."""
    if not label or not str(label).strip():
        return None
    raw = str(label)
    if raw.strip().startswith("A:"):
        match = _KEY_RE.match(raw.strip())
        if not match:
            return None
        groups = match.groupdict()
        return Target(
            article=groups["article"],
            paragraph=groups["paragraph"] or "C",
            inciso=groups["inciso"],
            alinea=groups["alinea"],
            item=groups["item"],
            caput_only=groups["caput"] == "1",
            penalty=groups["penalty"] == "1",
        )

    text = _ascii(raw)
    article_match = re.search(r"\bart(?:igo)?\.?\s*([0-9]+(?:[.,][0-9]+)*[a-z0-9-]*)", text)
    if not article_match:
        article_match = re.match(r"^\s*([0-9]+[a-z0-9-]*)\b", text)
    if not article_match:
        return None
    article = _token(article_match.group(1))

    paragraph = "C"
    if re.search(r"paragrafo\s+unico|\bunico\b", text):
        paragraph = "U"
    else:
        match = (re.search(r"paragrafo\s+([0-9]+[a-z0-9-]*)", text)
                 or re.search(r"§\s*([0-9]+[a-z0-9-]*)", text))
        if match:
            paragraph = _token(match.group(1))

    inciso = None
    match = re.search(r"inciso\s+([0-9ivxlcdm]+[a-z0-9-]*)", text)
    if match:
        inciso = _token(match.group(1))
    else:
        # Forma abreviada: "Art. 1228, parágrafo 2, III".
        for part in text.split(",")[1:]:
            part = part.strip()
            if part in _IGNORE_PARTS or part.startswith("pena"):
                continue
            token = part.split()[0] if part else ""
            if re.fullmatch(r"[0-9]+[a-z-]*|[ivxlcdm]{1,7}", token):
                inciso = _token(token)
                break

    alinea = None
    match = re.search(r"(?:alinea|letra)\s+([a-z])", text)
    if match:
        alinea = match.group(1)

    item = None
    match = re.search(r"item\s+([0-9]+[a-z0-9-]*)", text)
    if match:
        item = _token(match.group(1))

    return Target(
        article=article,
        paragraph=paragraph,
        inciso=inciso,
        alinea=alinea,
        item=item,
        caput_only="apenas o caput" in text,
        penalty=bool(re.search(r"\bpena\b|penalidade", text)),
    )


def normalize_target(label: str) -> str | None:
    """Chave canônica e idempotente de um rótulo de dispositivo."""
    target = parse_target(label)
    return target.key if target else None
