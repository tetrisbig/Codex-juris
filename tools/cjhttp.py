#!/usr/bin/env python3
"""Cliente HTTP padronizado do CodexJuris 1.7 (Fase A).

Regras implementadas aqui (plano v1.7, §0.2 e Fase A):

* toda requisição de qualquer coletor passa por este módulo (A1);
* ``requests.Session`` reutilizável, com pool pequeno por host;
* retry com backoff exponencial + jitter e timeouts separados;
* cache permanente e compartilhado, chave = sha256(URL), particionado por fonte (A2);
* checkpoint/resume atômico por execução (A3);
* circuit breaker por fonte, com abertura antes de gravar assets (A4);
* log JSONL por execução, usado pelo relatório de geração (A6).

O módulo não conhece formatos de normas: devolve bytes + metadados. Testes
substituem o transporte com ``set_transport`` e nunca tocam a rede.
"""

from __future__ import annotations

import collections
import datetime as dt
import hashlib
import json
import os
import random
import re
import tempfile
import time
import urllib.error
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable

import requests
from requests.adapters import HTTPAdapter

ROOT = Path(__file__).resolve().parent.parent
RAW_CACHE = ROOT / "tools" / "raw_cache"
STATE_DIR = ROOT / "tools" / "state"
LOG_DIR = STATE_DIR / "logs"

USER_AGENT = os.environ.get(
    "CJ_USER_AGENT", "CodexJuris-build/1.7 (+offline vade mecum; fontes publicas)"
)
CONNECT_TIMEOUT = float(os.environ.get("CJ_CONNECT_TIMEOUT", "10"))
READ_TIMEOUT = float(os.environ.get("CJ_READ_TIMEOUT", "45"))
MAX_ATTEMPTS = max(1, int(os.environ.get("CJ_MAX_ATTEMPTS", "5")))
BACKOFF_BASE = float(os.environ.get("CJ_BACKOFF_BASE", "2"))
BACKOFF_CAP = float(os.environ.get("CJ_BACKOFF_CAP", "60"))
POOL_SIZE = max(1, int(os.environ.get("CJ_POOL_SIZE", "4")))
BREAKER_WINDOW = int(os.environ.get("CJ_BREAKER_WINDOW", "20"))
BREAKER_THRESHOLD = float(os.environ.get("CJ_BREAKER_THRESHOLD", "0.3"))
CACHE_DISABLED = os.environ.get("CJ_CACHE_DISABLED", "0") == "1"

Transport = Callable[[str, tuple[float, float], dict[str, str]], Any]
_transport: Transport | None = None
_session: requests.Session | None = None

RETRYABLE_STATUS = (408, 425, 429, 500, 502, 503, 504)
NOT_FOUND_STATUS = (400, 401, 403, 404, 410)


class CircuitOpen(RuntimeError):
    """Fonte abortada por taxa de erro acima do limite configurado."""


@dataclass
class FetchResult:
    url: str
    status: str                 # OK | NOT_FOUND | ERROR
    mime_type: str
    content: bytes
    source: str
    from_cache: bool = False
    attempts: int = 0
    duration_ms: int = 0
    error: str = ""
    http_status: int | None = None
    fetched_at: str = field(default_factory=lambda: dt.datetime.now(dt.timezone.utc).isoformat())

    def text(self, encoding: str = "utf-8", errors: str = "replace") -> str:
        return self.content.decode(encoding, errors=errors)

    @property
    def ok(self) -> bool:
        return self.status == "OK"


# --------------------------------------------------------------------------- #
# Utilitários atômicos
# --------------------------------------------------------------------------- #

def atomic_write(path: Path, value: str | bytes) -> Path:
    """Grava arquivo com temp no mesmo diretório + rename atômico."""
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    data = value.encode("utf-8") if isinstance(value, str) else bytes(value)
    fd, tmp = tempfile.mkstemp(prefix=f".{path.name}.", dir=str(path.parent))
    try:
        with os.fdopen(fd, "wb") as handle:
            handle.write(data)
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(tmp, path)
    except BaseException:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        raise
    return path


def sha256_url(url: str) -> str:
    return hashlib.sha256(url.encode("utf-8")).hexdigest()


def set_transport(transport: Transport | None) -> None:
    """Injeta transporte de teste; ``None`` restaura a sessão real."""
    global _transport
    _transport = transport


def get_session() -> requests.Session:
    """Session única com pool moderado: um documento nunca é baixado duas vezes."""
    global _session
    if _session is None:
        session = requests.Session()
        session.headers.update({
            "User-Agent": USER_AGENT,
            "Accept": "*/*",
        })
        adapter = HTTPAdapter(
            pool_connections=POOL_SIZE, pool_maxsize=POOL_SIZE, max_retries=0
        )
        session.mount("http://", adapter)
        session.mount("https://", adapter)
        _session = session
    return _session


def _request(
    url: str,
    timeout: tuple[float, float],
    headers: dict[str, str],
    method: str = "GET",
    data: dict[str, str] | str | None = None,
):
    if _transport is not None:
        if method == "GET":
            return _transport(url, timeout, headers)
        return _transport(url, timeout, headers, data)
    return get_session().request(
        method, url, headers=headers, timeout=timeout, data=data,
        stream=(method == "GET"),
    )


def _read_response(response: Any) -> tuple[int, str, bytes]:
    """Normaliza respostas requests e os fakes dos testes."""
    status = int(getattr(response, "status_code", getattr(response, "status", 200)))
    headers = getattr(response, "headers", {}) or {}
    mime = ""
    if hasattr(headers, "get"):
        mime = headers.get("Content-Type", "") or ""
    if hasattr(response, "content"):
        content = bytes(response.content)
    elif hasattr(response, "read"):
        content = bytes(response.read())
    else:
        content = b""
    close = getattr(response, "close", None)
    if callable(close):
        close()
    return status, (mime or "application/octet-stream").split(";")[0], content


# --------------------------------------------------------------------------- #
# Circuit breaker
# --------------------------------------------------------------------------- #

class _Breaker:
    def __init__(self, window: int, threshold: float):
        self.window = max(1, window)
        self.threshold = threshold
        self.events: collections.deque[bool] = collections.deque(maxlen=self.window)
        self.opened_at: str | None = None

    def check(self, source: str) -> None:
        if len(self.events) < self.window:
            return
        failures = sum(1 for ok in self.events if not ok)
        if failures / len(self.events) >= self.threshold:
            self.opened_at = dt.datetime.now(dt.timezone.utc).isoformat()
            raise CircuitOpen(
                f"fonte '{source}' bloqueada: {failures}/{len(self.events)} "
                f"falhas nas últimas {self.window} requisições"
            )

    def record(self, ok: bool) -> None:
        self.events.append(bool(ok))


_breakers: dict[str, _Breaker] = {}


def breaker(source: str) -> _Breaker:
    return _breakers.setdefault(
        source, _Breaker(BREAKER_WINDOW, BREAKER_THRESHOLD)
    )


# --------------------------------------------------------------------------- #
# Cache permanente (A2)
# --------------------------------------------------------------------------- #

def cache_paths(url: str, source: str = "desconhecida") -> tuple[Path, Path]:
    key = sha256_url(url)
    prefix = re.sub(r"[^A-Za-z0-9_.-]+", "_", source or "desconhecida").strip("_")
    directory = RAW_CACHE / (prefix or "desconhecida")
    return directory / f"{key}.bin", directory / f"{key}.meta.json"


def cache_get(url: str, source: str = "") -> FetchResult | None:
    if CACHE_DISABLED:
        return None
    blob, meta_path = cache_paths(url, source)
    if not blob.exists() or not meta_path.exists():
        return None
    try:
        meta = json.loads(meta_path.read_text(encoding="utf-8"))
        content = blob.read_bytes()
        if hashlib.sha256(content).hexdigest() != meta["sha256"]:
            return None
        return FetchResult(
            url=url, status=meta.get("status", "OK"),
            mime_type=meta.get("mime_type", "application/octet-stream"),
            content=content, source=meta.get("source", source),
            from_cache=True, attempts=0, duration_ms=0,
            http_status=meta.get("http_status"),
            fetched_at=meta.get("fetched_at", ""),
        )
    except (OSError, ValueError, KeyError, TypeError):
        return None


def cache_put(result: FetchResult) -> FetchResult | None:
    if CACHE_DISABLED or result.status != "OK" or result.from_cache:
        return None
    blob, meta_path = cache_paths(result.url, result.source)
    digest = hashlib.sha256(result.content).hexdigest()
    atomic_write(meta_path, json.dumps({
        "url": result.url, "source": result.source, "status": result.status,
        "http_status": result.http_status,
        "mime_type": result.mime_type, "bytes": len(result.content),
        "sha256": digest, "fetched_at": result.fetched_at,
    }, ensure_ascii=False, sort_keys=True) + "\n")
    atomic_write(blob, result.content)
    return result


# --------------------------------------------------------------------------- #
# Log estruturado e métricas (A6)
# --------------------------------------------------------------------------- #

REQUESTS: list[dict[str, Any]] = []
RUN_ID = os.environ.get("CJ_RUN_ID", dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ"))


def log_request(result: FetchResult, **extra: Any) -> None:
    entry = {
        "run_id": RUN_ID, "source": result.source, "url": result.url,
        "status": result.status, "http_status": result.http_status,
        "from_cache": result.from_cache, "attempts": result.attempts,
        "duration_ms": result.duration_ms, "bytes": len(result.content),
        "error": result.error, "fetched_at": result.fetched_at, **extra,
    }
    REQUESTS.append(entry)
    atomic_write(
        LOG_DIR / f"http-{RUN_ID}.jsonl",
        "\n".join(json.dumps(item, ensure_ascii=False, sort_keys=True) for item in REQUESTS) + "\n",
    )


def summary() -> dict[str, Any]:
    out: dict[str, Any] = {}
    for entry in REQUESTS:
        row = out.setdefault(entry["source"], {
            "requests": 0, "cache_hits": 0, "failures": 0,
            "retries": 0, "bytes": 0, "duration_ms": 0, "errors": [],
        })
        row["requests"] += 1
        row["cache_hits"] += int(entry["from_cache"])
        row["failures"] += int(entry["status"] != "OK")
        row["retries"] += max(0, entry["attempts"] - 1)
        row["bytes"] += entry["bytes"]
        row["duration_ms"] += entry["duration_ms"]
        if entry["error"] and len(row["errors"]) < 10:
            row["errors"].append(entry["error"])
    return out


def reset() -> None:
    """Zera estado em memória (usado pelos testes); mantém o pool da sessão."""
    REQUESTS.clear()
    _breakers.clear()


# --------------------------------------------------------------------------- #
# Cliente (A1)
# --------------------------------------------------------------------------- #

def fetch_bytes(
    url: str,
    source: str = "desconhecida",
    accept: str = "*/*",
    refresh: bool = False,
    attempts: int | None = None,
    headers: dict[str, str] | None = None,
) -> FetchResult:
    """Busca URL com retry, backoff, jitter, cache e circuit breaker.

    Nunca lança para erros de rede/HTTP: traduz em ``FetchResult.status``.
    ``CircuitOpen`` é a única exceção normal, pois exige abortar a fase.
    ``headers`` serve para cabeçalhos exigidos pela fonte (ex.: ``origem`` e
    ``Cookie`` do INLABS); o User-Agent do projeto nunca é sobrescrito.
    """
    source_breaker = breaker(source)
    source_breaker.check(source)

    if not refresh:
        cached = cache_get(url, source)
        if cached is not None:
            log_request(cached)
            return cached

    started = time.monotonic()
    limit = MAX_ATTEMPTS if attempts is None else max(1, attempts)
    result: FetchResult | None = None
    last_error = ""
    http_status: int | None = None
    used = 0

    for attempt in range(1, limit + 1):
        used = attempt
        request_headers = {"User-Agent": USER_AGENT, "Accept": accept}
        if headers:
            request_headers.update(headers)
            request_headers["User-Agent"] = USER_AGENT
        try:
            response = _request(url, (CONNECT_TIMEOUT, READ_TIMEOUT), request_headers)
            http_status, mime, content = _read_response(response)
            if http_status >= 400:
                last_error = f"HTTP {http_status}"
                if http_status not in RETRYABLE_STATUS:
                    break
            else:
                result = FetchResult(
                    url=url, status="OK", mime_type=mime, content=content,
                    source=source, attempts=attempt, http_status=http_status,
                    duration_ms=int((time.monotonic() - started) * 1000),
                )
                break
        except urllib.error.HTTPError as exc:
            http_status = int(exc.code)
            last_error = f"HTTP {http_status}"
            if http_status not in RETRYABLE_STATUS:
                break
        except (requests.exceptions.Timeout, TimeoutError) as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except requests.exceptions.RequestException as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except (urllib.error.URLError, OSError) as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except Exception as exc:  # transportes de teste podem lançar outros erros
            last_error = f"{type(exc).__name__}: {exc}"

        if attempt < limit:
            delay = min(BACKOFF_CAP, BACKOFF_BASE ** (attempt - 1))
            time.sleep(delay * (0.5 + random.random()))

    if result is None:
        status = "NOT_FOUND" if http_status in NOT_FOUND_STATUS else "ERROR"
        result = FetchResult(
            url=url, status=status, mime_type="", content=b"", source=source,
            attempts=used, duration_ms=int((time.monotonic() - started) * 1000),
            error=last_error, http_status=http_status,
        )

    source_breaker.record(result.status == "OK")
    cache_put(result)
    log_request(result)
    return result


def fetch_text(url: str, encoding: str = "utf-8", errors: str = "replace", **kwargs: Any) -> FetchResult:
    result = fetch_bytes(url, **kwargs)
    if result.status == "OK":
        result.content = result.text(encoding, errors).encode("utf-8")
    return result


def fetch_json(url: str, **kwargs: Any) -> Any:
    result = fetch_bytes(url, accept="application/json", **kwargs)
    if result.status != "OK":
        raise ValueError(f"JSON indisponível: {url} ({result.error or result.status})")
    return json.loads(result.text("utf-8"))


def post_json(
    url: str,
    payload: dict[str, Any],
    source: str = "desconhecida",
    attempts: int | None = None,
    headers: dict[str, str] | None = None,
) -> FetchResult:
    """POST JSON com o mesmo retry/backoff/breaker/log do cliente.

    Usado por consultas dinâmicas (ex.: DataJud, que exige POST). A resposta
    não entra no cache permanente de documentos; a chave de rastreabilidade é
    ``sha256(URL + corpo canônico)``, registrada no campo ``cache_key`` do log.
    Nunca lança para falha de rede/HTTP; traduz em ``FetchResult.status``.
    """
    source_breaker = breaker(source)
    source_breaker.check(source)
    body = json.dumps(payload, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
    cache_key = sha256_url(f"{url}|{body}")

    started = time.monotonic()
    limit = MAX_ATTEMPTS if attempts is None else max(1, attempts)
    result: FetchResult | None = None
    last_error = ""
    http_status: int | None = None
    used = 0

    for attempt in range(1, limit + 1):
        used = attempt
        request_headers = {
            "User-Agent": USER_AGENT,
            "Accept": "application/json",
            "Content-Type": "application/json",
        }
        if headers:
            request_headers.update(headers)
            request_headers["User-Agent"] = USER_AGENT
        try:
            response = _request(
                url, (CONNECT_TIMEOUT, READ_TIMEOUT), request_headers,
                method="POST", data=body,
            )
            http_status, mime, content = _read_response(response)
            if http_status >= 400:
                last_error = f"HTTP {http_status}"
                if http_status not in RETRYABLE_STATUS:
                    break
            else:
                result = FetchResult(
                    url=url, status="OK", mime_type=mime, content=content,
                    source=source, attempts=attempt, http_status=http_status,
                    duration_ms=int((time.monotonic() - started) * 1000),
                )
                break
        except (requests.exceptions.Timeout, TimeoutError) as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except requests.exceptions.RequestException as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except (urllib.error.URLError, OSError) as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except Exception as exc:
            last_error = f"{type(exc).__name__}: {exc}"

        if attempt < limit:
            delay = min(BACKOFF_CAP, BACKOFF_BASE ** (attempt - 1))
            time.sleep(delay * (0.5 + random.random()))

    if result is None:
        status = "NOT_FOUND" if http_status in NOT_FOUND_STATUS else "ERROR"
        result = FetchResult(
            url=url, status=status, mime_type="", content=b"", source=source,
            attempts=used, duration_ms=int((time.monotonic() - started) * 1000),
            error=last_error, http_status=http_status,
        )

    source_breaker.record(result.status == "OK")
    log_request(result, cache_key=cache_key)
    return result


def post_form(
    url: str,
    data: dict[str, str],
    source: str = "desconhecida",
    accept: str = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    attempts: int | None = None,
    headers: dict[str, str] | None = None,
) -> FetchResult:
    """POST de formulário (login), com o mesmo retry/breaker/log do GET.

    A resposta de login é efêmera e **nunca** entra no cache permanente: ela
    carrega cookie de sessão, não documento oficial. Cookies ficam na
    ``requests.Session`` compartilhada e podem ser lidos por ``cookie()``.
    """
    source_breaker = breaker(source)
    source_breaker.check(source)

    started = time.monotonic()
    limit = MAX_ATTEMPTS if attempts is None else max(1, attempts)
    result: FetchResult | None = None
    last_error = ""
    http_status: int | None = None
    used = 0

    for attempt in range(1, limit + 1):
        used = attempt
        request_headers = {
            "User-Agent": USER_AGENT,
            "Accept": accept,
            "Content-Type": "application/x-www-form-urlencoded",
        }
        if headers:
            request_headers.update(headers)
            request_headers["User-Agent"] = USER_AGENT
        try:
            response = _request(
                url, (CONNECT_TIMEOUT, READ_TIMEOUT), request_headers,
                method="POST", data=data,
            )
            http_status, mime, content = _read_response(response)
            if http_status >= 400:
                last_error = f"HTTP {http_status}"
                if http_status not in RETRYABLE_STATUS:
                    break
            else:
                result = FetchResult(
                    url=url, status="OK", mime_type=mime, content=content,
                    source=source, attempts=attempt, http_status=http_status,
                    duration_ms=int((time.monotonic() - started) * 1000),
                )
                break
        except (requests.exceptions.Timeout, TimeoutError) as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except requests.exceptions.RequestException as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except (urllib.error.URLError, OSError) as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        except Exception as exc:
            last_error = f"{type(exc).__name__}: {exc}"

        if attempt < limit:
            delay = min(BACKOFF_CAP, BACKOFF_BASE ** (attempt - 1))
            time.sleep(delay * (0.5 + random.random()))

    if result is None:
        status = "NOT_FOUND" if http_status in NOT_FOUND_STATUS else "ERROR"
        result = FetchResult(
            url=url, status=status, mime_type="", content=b"", source=source,
            attempts=used, duration_ms=int((time.monotonic() - started) * 1000),
            error=last_error, http_status=http_status,
        )

    source_breaker.record(result.status == "OK")
    log_request(result)
    return result


def cookie(nome: str) -> str:
    """Valor de um cookie da sessão compartilhada (vazio se ausente)."""
    try:
        return get_session().cookies.get(nome) or ""
    except Exception:
        return ""


# --------------------------------------------------------------------------- #
# Checkpoint/resume (A3)
# --------------------------------------------------------------------------- #

class Checkpoint:
    """Progresso atômico e reutilizável de uma execução incremental."""

    def __init__(self, name: str, directory: Path = STATE_DIR):
        self.name = name
        self.path = Path(directory) / f"run-{name}.json"
        self.data: dict[str, Any] = {"id": name, "items": {}}
        self.load()

    def load(self) -> None:
        if self.path.exists():
            try:
                loaded = json.loads(self.path.read_text(encoding="utf-8"))
                if isinstance(loaded.get("items"), dict):
                    self.data = loaded
            except (OSError, ValueError, AttributeError):
                self.data = {"id": self.name, "items": {}}

    def save(self) -> None:
        atomic_write(self.path, json.dumps(self.data, ensure_ascii=False, sort_keys=True) + "\n")

    def done(self, key: str) -> bool:
        return key in self.data["items"]

    def get(self, key: str) -> Any:
        return self.data["items"].get(key)

    def mark(self, key: str, value: Any = None) -> None:
        self.data["items"][key] = value if value is not None else {"done": True}
        self.save()

    def clear(self) -> None:
        self.data = {"id": self.name, "items": {}}
        if self.path.exists():
            self.path.unlink()
