"""Fase B da v1.7: parser do DOU, conector INLABS e decisão de recuperação.

Tudo offline: fixtures reais congeladas, transporte HTTP substituído e
diretórios de cache/log temporários. Nenhum teste toca a rede.
"""

from __future__ import annotations

import io
import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import cjhttp  # noqa: E402
import connectors_inlabs  # noqa: E402
import dou_parser  # noqa: E402
import recovery_b  # noqa: E402

FIXTURES = ROOT / "tools" / "tests" / "fixtures"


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

    def transport(url, timeout, headers, data=None):
        calls.append({"url": url, "timeout": timeout, "headers": dict(headers), "data": data})
        item = script.pop(0) if script else FakeResponse(b"ok")
        if isinstance(item, Exception):
            raise item
        return item

    return transport, calls


def zip_da_fixture() -> bytes:
    payload = (FIXTURES / "dou_article_do1.xml").read_bytes()
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("2026-06-26/DO1/50000041.xml", payload)
    return buffer.getvalue()


class DouParserTest(unittest.TestCase):
    def test_parse_article_do1_real(self):
        materia = dou_parser.parse_article((FIXTURES / "dou_article_do1.xml").read_bytes())
        self.assertIsNotNone(materia)
        self.assertEqual(materia.id, "50000041")
        self.assertEqual(materia.id_materia, "24064981")
        self.assertEqual(materia.secao, "DO1")
        self.assertEqual(materia.tipo, "Portaria")
        self.assertEqual(materia.data_publicacao, "26/06/2026")
        self.assertEqual(materia.edicao, "118")
        self.assertIn("PORTARIA SE/MDA Nº 5", materia.identifica)
        self.assertIn("Plano Diretor de Logística Sustentável", materia.ementa)
        self.assertIn("Art. 1º Instituir o Plano Diretor", materia.texto)
        self.assertIn("Art. 5º Esta Portaria entra em vigor", materia.texto)

    def test_parse_article_xml_invalido_devolve_none(self):
        self.assertIsNone(dou_parser.parse_article(b"<nao-e-dou/>"))
        self.assertIsNone(dou_parser.parse_article(b"lixo"))

    def test_parse_zip_roundtrip_e_erro_catalogado(self):
        materias, erros = dou_parser.parse_zip(zip_da_fixture())
        self.assertEqual(len(materias), 1)
        self.assertEqual(erros, [])
        self.assertEqual(materias[0].id, "50000041")

        materias, erros = dou_parser.parse_zip(b"nao-e-zip")
        self.assertEqual(materias, [])
        self.assertIn("zip inválido", erros[0]["erro"])

    def test_norma_tratada_unica(self):
        achado = dou_parser.norma_tratada(
            "Altera a Lei nº 10.406, de 10 de janeiro de 2002, para dispor sobre condomínio."
        )
        self.assertEqual(achado["tipo"], "Lei")
        self.assertEqual(achado["numero"], "10406")
        self.assertEqual(achado["ano"], "2002")
        self.assertEqual(achado["data"], "2002-01-10")

    def test_norma_tratada_ambigua_nao_escolhe_primeira(self):
        achado = dou_parser.norma_tratada(
            "Altera a Lei nº 10.406, de 10 de janeiro de 2002, e a Lei nº 8.078, de 11 de setembro de 1990."
        )
        self.assertTrue(achado["ambiguo"])
        self.assertEqual(achado["motivo"], "multiplas_normas_citadas")
        self.assertEqual(len(achado["candidatos"]), 2)

    def test_revogacao_ficam_classificada_como_dispositivo(self):
        texto = (FIXTURES / "revogacao_ficam.txt").read_text(encoding="utf-8")
        achados = dou_parser.extrair_revogacoes(texto)
        self.assertEqual(len(achados), 1)
        self.assertEqual(achados[0]["tipo"], "FICA_REVOGADO")
        self.assertEqual(achados[0]["escopo"], "DISPOSITIVO")
        self.assertFalse(achados[0]["ruido"])
        self.assertEqual(texto[achados[0]["offset"]:].lower().startswith("ficam revogadas"), True)

    def test_revogacao_lista_marca_veto(self):
        texto = (FIXTURES / "revogacao_lista.txt").read_text(encoding="utf-8")
        achados = dou_parser.extrair_revogacoes(texto)
        self.assertEqual(len(achados), 1)
        self.assertEqual(achados[0]["escopo"], "LISTA")
        self.assertTrue(achados[0]["contemVeto"])

    def test_revogacao_disposicoes_em_contrario(self):
        texto = (FIXTURES / "revogacao_disposicoes.txt").read_text(encoding="utf-8")
        achados = dou_parser.extrair_revogacoes(texto)
        self.assertEqual(len(achados), 1)
        self.assertEqual(achados[0]["escopo"], "DISPOSICOES_CONTRARIAS")
        self.assertFalse(achados[0]["contemVeto"])

    def test_revogacao_parentetica_e_ruido(self):
        texto = "Art. 3º O caput passa a vigorar com a seguinte redação: (Revogado pela Lei nº 1, de 2020)."
        achados = dou_parser.extrair_revogacoes(texto)
        self.assertTrue(any(item["ruido"] for item in achados))
        self.assertFalse(any(item["escopo"] == "DISPOSITIVO" for item in achados))

    def test_vigencia_prazo_cento_e_cinquenta_dias(self):
        texto = (FIXTURES / "vigencia_prazo.txt").read_text(encoding="utf-8")
        achado = dou_parser.extrair_vigencia(texto)
        self.assertEqual(achado["tipo"], "PRAZO_DIAS")
        self.assertEqual(achado["dias"], 150)

    def test_vigencia_imediata(self):
        texto = (FIXTURES / "vigencia_imediata.txt").read_text(encoding="utf-8")
        achado = dou_parser.extrair_vigencia(texto)
        self.assertEqual(achado["tipo"], "IMEDIATA")
        self.assertIsNone(achado["dias"])

    def test_vigencia_desconhecida_nao_inventa(self):
        achado = dou_parser.extrair_vigencia("Esta Lei altera dispositivos da Lei nº 1, de 2020.")
        self.assertEqual(achado["tipo"], "DESCONHECIDA")
        self.assertEqual(achado["clausulas"], [])

    def test_numero_extenso(self):
        self.assertEqual(dou_parser.numero_extenso("cento e cinquenta"), 150)
        self.assertEqual(dou_parser.numero_extenso("quarenta e cinco"), 45)
        self.assertEqual(dou_parser.numero_extenso("noventa"), 90)
        self.assertIsNone(dou_parser.numero_extenso("muitos"))

    def test_citacao_de_dispositivo(self):
        achados = dou_parser.extrair_citacao(
            "O art. 3º da Lei nº 13.146, de 6 de julho de 2015, passa a vigorar com a seguinte redação."
        )
        self.assertEqual(len(achados), 1)
        self.assertEqual(achados[0]["artigo"], "3º")
        self.assertEqual(achados[0]["normaNumero"], "13146")


class InlabsConnectorTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        cjhttp.reset()
        cjhttp.set_transport(None)
        self.cache = mock.patch.object(cjhttp, "RAW_CACHE", self.dir / "cache")
        self.logs = mock.patch.object(cjhttp, "LOG_DIR", self.dir / "logs")
        self.cache.start()
        self.logs.start()
        self.addCleanup(self.tmp.cleanup)
        self.addCleanup(self.logs.stop)
        self.addCleanup(self.cache.stop)
        self.addCleanup(cjhttp.reset)
        self.addCleanup(lambda: cjhttp.set_transport(None))

    def test_cobertura_declara_janela_e_secoes(self):
        conector = connectors_inlabs.InlabsConnector(hoje=__import__("datetime").date(2026, 11, 27))
        cobertura = conector.cobertura()
        self.assertEqual(cobertura["janelaFim"], "2026-11-27")
        self.assertEqual(cobertura["janelaDias"], 120)
        self.assertIn("DO1", cobertura["secoes"])
        self.assertIn("coleções históricas", cobertura["historicoAnterior"])

    def test_atualizados_desde_respeita_janela(self):
        import datetime as dt
        conector = connectors_inlabs.InlabsConnector(hoje=dt.date(2026, 11, 27))
        referencias = conector.atualizados_desde("2026-11-20")
        datas = sorted({item.meta["data"] for item in referencias})
        self.assertEqual(datas[0], "2026-11-21")
        self.assertEqual(datas[-1], "2026-11-27")
        self.assertEqual(len(referencias), 7 * len(connectors_inlabs.SECOES))

        antigas = conector.atualizados_desde("2020-01-01")
        self.assertEqual(antigas[0].meta["data"], "2026-07-30")

    def test_referencia_invalida_nao_lanca(self):
        conector = connectors_inlabs.InlabsConnector(email="x@y", senha="z")
        documento = conector.resolver("ontem/DO9")
        self.assertEqual(documento.status, "ERROR")
        self.assertIn("referência inválida", documento.erro)

    def test_sem_credencial_devolve_erro_explicito(self):
        conector = connectors_inlabs.InlabsConnector(email="", senha="")
        documento = conector.resolver("2026-11-26/DO1")
        self.assertEqual(documento.status, "ERROR")
        self.assertIn("CJ_INLABS_EMAIL", documento.erro)

    def test_download_e_indexacao_com_transporte_fake(self):
        transport, calls = make_transport([
            FakeResponse(zip_da_fixture(), mime="application/zip"),
        ])
        cjhttp.set_transport(transport)
        conector = connectors_inlabs.InlabsConnector(
            email="build@exemplo", senha="segredo", cookie="cookie-de-teste",
            hoje=__import__("datetime").date(2026, 11, 27),
        )
        documento = conector.resolver("2026-06-26/DO1")
        self.assertEqual(documento.status, "OK")
        self.assertEqual(documento.mime_type, "application/zip")
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0]["headers"].get("origem"), connectors_inlabs.ORIGEM)
        self.assertIn("inlabs_session_cookie=cookie-de-teste", calls[0]["headers"].get("Cookie", ""))

        indice = conector.indexar(documento, "2026-06-26", "DO1")
        self.assertEqual(len(indice["materias"]), 1)
        materia = indice["materias"][0]
        self.assertEqual(materia["referencia"], "DOU:2026-06-26:DO1:50000041")
        self.assertEqual(materia["vigencia"]["tipo"], "IMEDIATA")
        self.assertEqual(indice["erros"], [])

    def test_login_indisponivel_vira_erro_sem_excecao(self):
        transport, _ = make_transport([FakeResponse(b"manutencao", status=404)])
        cjhttp.set_transport(transport)
        conector = connectors_inlabs.InlabsConnector(
            email="build@exemplo", senha="segredo",
            hoje=__import__("datetime").date(2026, 11, 27),
        )
        documento = conector.resolver("2026-11-26/DO1")
        self.assertEqual(documento.status, "ERROR")
        self.assertIn("login indisponível", documento.erro)


class RecoveryBTest(unittest.TestCase):
    def historico(self):
        return {
            "entries": {
                "urn:norma#art-1": {
                    "versions": [
                        {"sequence": 0, "recoveryStatus": "EVENT_ONLY",
                         "eventDate": "2026-11-01", "normCausa": "Lei nº 1 de 01/11/2026",
                         "evidenceUrl": "https://dou.exemplo/a"},
                        {"sequence": 1, "recoveryStatus": "CONFIRMED_FULL",
                         "eventDate": "2026-11-02", "normCausa": "Lei nº 1 de 01/11/2026",
                         "evidenceUrl": "https://dou.exemplo/a"},
                    ],
                },
                "urn:norma#art-2": {
                    "versions": [
                        {"sequence": 0, "recoveryStatus": "EVENT_ONLY",
                         "eventDate": "1990-01-01", "normCausa": "Lei nº 8.078 de 11/09/1990",
                         "evidenceUrl": "https://dou.exemplo/antiga"},
                    ],
                },
            },
            "recovery": {"actsFetched": 0, "actsMissing": 2, "actsTotal": 2,
                         "recovered": 0, "ambiguous": 0, "subdivisionMismatch": 0,
                         "revogacoesSemTexto": 0, "sources": {}},
        }

    def test_decisao_cobre_100_por_cento_das_versoes_event_only(self):
        history = self.historico()
        resultado = recovery_b.aplicar(history, recovery_b.sonda_offline())
        versoes = [v for e in history["entries"].values() for v in e["versions"]
                   if v["recoveryStatus"] == "EVENT_ONLY"]
        self.assertTrue(all("recoveryDecision" in v for v in versoes))
        self.assertEqual(resultado["resumo"]["versoesPendentes"], 2)
        self.assertEqual(
            history["entries"]["urn:norma#art-1"]["versions"][0]["recoveryDecision"]["status"],
            "JANELA_INLABS_FONTE_INDISPONIVEL",
        )
        self.assertEqual(
            history["entries"]["urn:norma#art-2"]["versions"][0]["recoveryDecision"]["status"],
            "ANTERIOR_2020_COLECOES_HISTORICAS",
        )

    def test_tentativa_real_e_registrada_uma_vez(self):
        history = self.historico()
        sonda = {
            "executadoEm": "2026-11-27T00:00:00+00:00", "modo": "rede",
            "resultados": [{
                "fonte": "dou-consulta", "url": "https://dou.exemplo/a",
                "status": "ERROR", "httpStatus": 502, "erro": "HTTP 502",
                "tentadoEm": "2026-11-27T00:00:00+00:00",
            }],
            "resumo": "teste",
        }
        recovery_b.aplicar(history, sonda)
        tentativas = history["entries"]["urn:norma#art-1"]["recoveryAttempts"]
        self.assertEqual(len(tentativas), 1)
        self.assertEqual(tentativas[0]["httpStatus"], 502)

        recovery_b.aplicar(history, sonda)
        self.assertEqual(len(history["entries"]["urn:norma#art-1"]["recoveryAttempts"]), 1)

    def test_historico_real_tem_decisao_para_toda_versao_event_only(self):
        history = json.loads(
            (ROOT / "app/src/main/assets/lawversions/history.json").read_text(encoding="utf-8")
        )
        recovery_b.aplicar(history, recovery_b.sonda_offline())
        pendentes = [v for e in history["entries"].values() for v in e["versions"]
                     if v["recoveryStatus"] == "EVENT_ONLY"]
        sem_decisao = [v for v in pendentes if "recoveryDecision" not in v]
        self.assertEqual(sem_decisao, [])
        self.assertEqual(len(pendentes), 2652)
        sem_url = sum(1 for v in pendentes if not v.get("evidenceUrl"))
        self.assertEqual(
            sum(1 for v in pendentes if v["recoveryDecision"]["status"] == "SEM_URL_REGISTRADA"),
            sem_url,
        )
        self.assertGreater(sem_url, 0)


class CjhttpPostTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        cjhttp.reset()
        cjhttp.set_transport(None)
        self.cache = mock.patch.object(cjhttp, "RAW_CACHE", self.dir / "cache")
        self.logs = mock.patch.object(cjhttp, "LOG_DIR", self.dir / "logs")
        self.cache.start()
        self.logs.start()
        self.addCleanup(self.tmp.cleanup)
        self.addCleanup(self.logs.stop)
        self.addCleanup(self.cache.stop)
        self.addCleanup(cjhttp.reset)
        self.addCleanup(lambda: cjhttp.set_transport(None))

    def test_post_form_usa_transporte_e_nao_cacheia(self):
        transport, calls = make_transport([FakeResponse(b"sessao")])
        cjhttp.set_transport(transport)
        resultado = cjhttp.post_form("https://fonte/logar.php", {"email": "a", "password": "b"},
                                     source="teste")
        self.assertEqual(resultado.status, "OK")
        self.assertEqual(calls[0]["data"], {"email": "a", "password": "b"})
        self.assertIn("application/x-www-form-urlencoded", calls[0]["headers"]["Content-Type"])
        self.assertFalse((self.dir / "cache" / "teste").exists())

    def test_headers_extras_preservam_user_agent(self):
        transport, calls = make_transport([FakeResponse(b"ok")])
        cjhttp.set_transport(transport)
        cjhttp.fetch_bytes("https://fonte/x", source="teste",
                           headers={"origem": "abc", "Cookie": "s=1"})
        headers = calls[0]["headers"]
        self.assertEqual(headers["origem"], "abc")
        self.assertEqual(headers["Cookie"], "s=1")
        self.assertEqual(headers["User-Agent"], cjhttp.USER_AGENT)


if __name__ == "__main__":
    unittest.main()
