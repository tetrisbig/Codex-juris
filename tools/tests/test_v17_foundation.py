"""Fase A da v1.7: cliente HTTP, cache, checkpoint, breaker e fixtures.

Todos os testes são offline: o transporte é substituído e os diretórios de
cache/log são temporários.
"""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import cjhttp  # noqa: E402
import connectors  # noqa: E402


class FakeResponse:
    def __init__(self, body: bytes, status: int = 200, mime: str = "text/html"):
        self.body = body
        self.content = body
        self.status = status
        self.status_code = status
        self.headers = {"Content-Type": mime}

    def read(self) -> bytes:
        return self.body


def make_transport(script):
    calls = []

    def transport(url, timeout, headers):
        calls.append((url, timeout, headers))
        item = script.pop(0) if script else FakeResponse(b"ok")
        if isinstance(item, Exception):
            raise item
        return item

    return transport, calls


class FoundationTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        cjhttp.reset()
        cjhttp.set_transport(None)
        self.cache = mock.patch.object(cjhttp, "RAW_CACHE", self.dir / "cache")
        self.logs = mock.patch.object(cjhttp, "LOG_DIR", self.dir / "logs")
        self.sleep = mock.patch.object(cjhttp.time, "sleep")
        self.cache.start()
        self.logs.start()
        self.sleep_mock = self.sleep.start()
        self.addCleanup(self.tmp.cleanup)
        self.addCleanup(self.sleep.stop)
        self.addCleanup(self.logs.stop)
        self.addCleanup(self.cache.stop)
        self.addCleanup(cjhttp.reset)
        self.addCleanup(lambda: cjhttp.set_transport(None))

    def test_a1_retry_com_backoff_jitter_e_sucesso(self):
        script = [
            cjhttp.urllib.error.HTTPError("https://x", 503, "indisponível", {}, None),
            TimeoutError("leitura expirou"),
            FakeResponse(b"<html>ok</html>"),
        ]
        transport, calls = make_transport(script)
        cjhttp.set_transport(transport)
        result = cjhttp.fetch_bytes("https://x", source="teste")
        self.assertEqual(result.status, "OK")
        self.assertEqual(result.attempts, 3)
        self.assertEqual(result.text(), "<html>ok</html>")
        self.assertEqual(len(calls), 3)
        self.assertEqual(self.sleep_mock.call_count, 2)

    def test_a1_4xx_nao_retry(self):
        script = [cjhttp.urllib.error.HTTPError("https://x", 404, "não encontrado", {}, None)]
        transport, calls = make_transport(script)
        cjhttp.set_transport(transport)
        result = cjhttp.fetch_bytes("https://x", source="teste")
        self.assertEqual(result.status, "NOT_FOUND")
        self.assertEqual(result.attempts, 1)
        self.assertEqual(len(calls), 1)

    def test_a1_timeout_vira_status_sem_excecao(self):
        transport, _ = make_transport([TimeoutError("lento") for _ in range(5)])
        cjhttp.set_transport(transport)
        result = cjhttp.fetch_bytes("https://x", source="teste")
        self.assertEqual(result.status, "ERROR")
        self.assertIn("TimeoutError", result.error)

    def test_a1_sessao_requests_reutilizavel_com_pool(self):
        import requests
        first = cjhttp.get_session()
        second = cjhttp.get_session()
        self.assertIs(first, second)
        self.assertIsInstance(first, requests.Session)
        adapter = first.get_adapter("https://fonte.oficial")
        self.assertEqual(adapter._pool_connections, cjhttp.POOL_SIZE)
        self.assertEqual(adapter.max_retries.total, 0)

    def test_a2_cache_permanente_por_sha256_da_url(self):
        transport, calls = make_transport([FakeResponse(b"conteudo")])
        cjhttp.set_transport(transport)
        first = cjhttp.fetch_bytes("https://fonte/oficial", source="teste")
        second = cjhttp.fetch_bytes("https://fonte/oficial", source="teste")
        self.assertFalse(first.from_cache)
        self.assertTrue(second.from_cache)
        self.assertEqual(second.content, b"conteudo")
        self.assertEqual(len(calls), 1)
        key = cjhttp.sha256_url("https://fonte/oficial")
        cache_dir = self.dir / "cache" / "teste"
        self.assertTrue((cache_dir / f"{key}.bin").exists())
        self.assertTrue((cache_dir / f"{key}.meta.json").exists())

    def test_a2_cache_corrompido_e_descartado(self):
        transport, calls = make_transport([FakeResponse(b"a"), FakeResponse(b"b")])
        cjhttp.set_transport(transport)
        cjhttp.fetch_bytes("https://x", source="teste")
        blob, _ = cjhttp.cache_paths("https://x", "teste")
        blob.write_bytes(b"corrompido")
        result = cjhttp.fetch_bytes("https://x", source="teste")
        self.assertFalse(result.from_cache)
        self.assertEqual(len(calls), 2)

    def test_a3_checkpoint_resume_e_limpeza(self):
        path = self.dir / "state"
        ck = cjhttp.Checkpoint("fixture", path)
        ck.mark("ato-a", {"quotes": {}, "source": "", "kind": ""})
        ck.mark("ato-b", {"quotes": {}, "source": "", "kind": ""})
        again = cjhttp.Checkpoint("fixture", path)
        self.assertTrue(again.done("ato-a"))
        self.assertFalse(again.done("ato-c"))
        self.assertEqual(again.get("ato-b"), {"quotes": {}, "source": "", "kind": ""})
        again.clear()
        self.assertFalse(cjhttp.Checkpoint("fixture", path).done("ato-a"))

    def test_a3_interrupção_parcial_preserva_o_que_foi_feito(self):
        path = self.dir / "state"
        ck = cjhttp.Checkpoint("interrompido", path)
        for key in ("a", "b"):
            ck.mark(key)
        # Nova instância simula o processo reiniciado após Ctrl+C.
        resumed = cjhttp.Checkpoint("interrompido", path)
        resumed.mark("c")
        self.assertEqual(
            sorted(cjhttp.Checkpoint("interrompido", path).data["items"]),
            ["a", "b", "c"],
        )

    def test_a4_circuit_breaker_abre_e_nao_grava_asset(self):
        with mock.patch.object(cjhttp, "BREAKER_WINDOW", 2), \
             mock.patch.object(cjhttp, "BREAKER_THRESHOLD", 0.5), \
             mock.patch.object(cjhttp, "MAX_ATTEMPTS", 1):
            transport, _ = make_transport([
                cjhttp.urllib.error.HTTPError("https://x", 503, "x", {}, None)
            ] * 2)
            cjhttp.set_transport(transport)
            cjhttp.fetch_bytes("https://x", source="frágil")
            cjhttp.fetch_bytes("https://x", source="frágil")
            with self.assertRaises(cjhttp.CircuitOpen):
                cjhttp.fetch_bytes("https://x", source="frágil")
        self.assertEqual(list(self.dir.glob("cache/**/*.bin")), [])

    def test_a4_gravacao_atomica_sem_arquivo_temporario(self):
        destino = self.dir / "out" / "dados.json"
        cjhttp.atomic_write(destino, '{"ok": true}\n')
        self.assertEqual(destino.read_text(encoding="utf-8"), '{"ok": true}\n')
        self.assertEqual(list((self.dir / "out").glob(".*")), [])

    def test_a5_fixtures_reais_estao_presentes_e_legiveis(self):
        fixtures = ROOT / "tools" / "tests" / "fixtures"
        for name in (
            "senado_norma.json", "senado_processo.json", "planalto_norma.html",
            "planalto_ato.html", "dou_materia.html", "lexml_portal.html",
        ):
            self.assertGreater((fixtures / name).stat().st_size, 500, name)
        norma = json.loads((fixtures / "senado_norma.json").read_text(encoding="utf-8"))
        self.assertIn("DetalheDocumento", norma)
        processo = json.loads((fixtures / "senado_processo.json").read_text(encoding="utf-8"))
        self.assertIsInstance(processo, list)
        self.assertIn("frameset", (fixtures / "dou_materia.html").read_text(encoding="latin-1"))

    def test_a6_metricas_por_fonte(self):
        transport, _ = make_transport([FakeResponse(b"ok"), FakeResponse(b"ok")])
        cjhttp.set_transport(transport)
        cjhttp.fetch_bytes("https://x", source="senado")
        cjhttp.fetch_bytes("https://y", source="dou")
        cjhttp.fetch_bytes("https://y", source="dou")  # cache hit
        metrics = cjhttp.summary()
        self.assertEqual(metrics["senado"]["requests"], 1)
        self.assertEqual(metrics["dou"]["requests"], 2)
        self.assertEqual(metrics["dou"]["cache_hits"], 1)

    def test_a7_gate_de_publicacao_na_auditoria_real(self):
        result = subprocess.run(
            [sys.executable, str(ROOT / "tools" / "audit_sqlite.py")],
            capture_output=True, text=True, check=True,
        )
        audit = json.loads(result.stdout)
        self.assertTrue(audit["gate_publicacao"])
        self.assertTrue(audit["migracao_somente_add_column"])
        self.assertTrue(audit["migracao_sem_drop"])
        self.assertEqual(audit["recovery_status_ausente"], 0)
        self.assertEqual(audit["recovery_status_invalido"], 0)

    def test_a1_conformidade_sem_http_direto_fora_do_cliente(self):
        offenders = []
        for path in (ROOT / "tools").glob("*.py"):
            if path.name == "cjhttp.py":
                continue
            text = path.read_text(encoding="utf-8")
            if "requests.get(" in text or "urllib.request.urlopen" in text:
                offenders.append(path.name)
        self.assertEqual(offenders, [])

    def test_conector_traduz_falha_sem_lancar(self):
        class Fake(connectors.Conector):
            nome = "fake"

            def cobertura(self):
                return {"janela": "teste"}

            def atualizados_desde(self, cursor):
                return []

            def resolver(self, referencia):
                return self._baixar(referencia)

        transport, _ = make_transport([TimeoutError("x") for _ in range(2)])
        cjhttp.set_transport(transport)
        with mock.patch.object(cjhttp, "MAX_ATTEMPTS", 2):
            doc = Fake().resolver("https://x")
        self.assertTrue(doc.vazio)
        self.assertEqual(doc.status, "ERROR")
        self.assertIn("TimeoutError", doc.erro)


if __name__ == "__main__":
    unittest.main()
