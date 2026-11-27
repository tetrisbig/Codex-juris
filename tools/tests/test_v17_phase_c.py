"""Testes offline da Fase C (v1.7): normalizador, conector e matcher."""

import json
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

from connectors_senado import (  # noqa: E402
    DocumentoCru, SenadoLegislacaoConnector, extrair_vides, tipos_declaracao,
)
from matching_c import (  # noqa: E402
    SUMMARY as MATCHING_SUMMARY, carregar_catalogo, marcador_presente, nome_key,
)
from target_normalizer import normalize_target  # noqa: E402

FIXTURES = ROOT / "tools/tests/fixtures"


class NormalizadorTest(unittest.TestCase):
    def test_rutulos_reais_sao_canonicos_e_idempotentes(self):
        casos = {
            "Art. 1.228, § 2º, Inciso III": "A:1228|P:2|I:3",
            "art. 1228, parágrafo 2, III": "A:1228|P:2|I:3",
            "Art. 100, § 3": "A:100|P:3",
            "Art. 5º, inciso II, alínea a": "A:5|P:C|I:2|L:a",
            "Art. 374 ": "A:374|P:C",
        }
        for rotulo, esperado in casos.items():
            chave = normalize_target(rotulo)
            self.assertEqual(chave, esperado, rotulo)
            self.assertEqual(normalize_target(chave), chave, rotulo)

    def test_sem_artigo_vira_lacuna_explicita(self):
        self.assertIsNone(normalize_target("caput"))
        self.assertIsNone(normalize_target(""))
        self.assertIsNone(normalize_target("Parágrafo único"))

    def test_caput_explicito_e_implicito_colidem_sem_perder_alvo(self):
        self.assertEqual(normalize_target("Art. 58"), normalize_target("Art. 58, caput"))


class ConectorSenadoTest(unittest.TestCase):
    def test_cobertura_registra_rotas_ativas_e_deprecadas(self):
        cobertura = SenadoLegislacaoConnector().cobertura()
        self.assertIn("legislacao/tiposVide", " ".join(cobertura["rotas_ativas"]))
        self.assertTrue(any(
            rota.endswith("/processo") for rota in cobertura["rotas_deprecadas"].values()))
        self.assertNotIn("/materia/atualizadas", " ".join(cobertura["rotas_ativas"]))

    def test_referencia_invalida_nao_lanca_e_vira_status(self):
        documento = SenadoLegislacaoConnector().resolver("abc")
        self.assertEqual(documento.status, "ERROR")
        self.assertTrue(documento.vazio)

    def test_fixture_real_de_vides_e_de_tipos(self):
        payload = (FIXTURES / "senado_norma.json").read_bytes()
        documento = DocumentoCru("fixture", payload, "application/json", "", "", status="OK")
        vides = extrair_vides(documento)
        self.assertTrue(vides)
        self.assertTrue(vides[0]["itens"])
        self.assertIn("Art.", vides[0]["itens"][0]["dispositivo"])

        tipos_payload = (FIXTURES / "senado_tipos_vide.json").read_bytes()
        tipos = tipos_declaracao(DocumentoCru(
            "tiposVide", tipos_payload, "application/json", "", "", status="OK"))
        self.assertGreater(len(tipos), 10)

    def test_documento_com_falha_nao_geraaresta(self):
        documento = DocumentoCru("falha", b"", "", "", "", status="ERROR", erro="offline")
        self.assertEqual(extrair_vides(documento), [])
        self.assertEqual(tipos_declaracao(documento), {})


class MatchingCTest(unittest.TestCase):
    def test_nome_key_e_marcador(self):
        self.assertEqual(nome_key("Lei nº 13.146 de 06/07/2015"),
                         nome_key("Lei 13.146 de 06/07/2015"))
        self.assertTrue(marcador_presente("§ 3º do artigo 100", "3"))
        self.assertFalse(marcador_presente("Art. 100, caput", "3"))

    def test_catalogo_usa_mapa_de_artigos(self):
        timeline = json.loads(
            (ROOT / "app/src/main/assets/senado/timeline.json").read_text(encoding="utf-8"))
        catalogo = carregar_catalogo(timeline)
        self.assertEqual(len(catalogo), 20)
        self.assertTrue(any(c["artigos"] for c in catalogo.values()))

    def test_resumo_da_fase_c_registra_reclassificacao_sem_promocao(self):
        resumo = json.loads(MATCHING_SUMMARY.read_text(encoding="utf-8"))
        self.assertTrue(resumo["aprovado"])
        self.assertEqual(resumo["C1"]["semChave"], 0)
        self.assertEqual(resumo["C4"]["total"], 564)
        self.assertEqual(resumo["C6"]["alteracoesEmHistory"], 0)


if __name__ == "__main__":
    unittest.main()
