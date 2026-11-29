"""Testes offline da Fase E (v1.7): conectores, impacto conservador e persistência."""

import json
import re
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import build_manifest as bm  # noqa: E402
import connectors_camara as cc  # noqa: E402
import connectors_senado as cs  # noqa: E402
import impacto_e as ie  # noqa: E402
import proposicoes_e as pe  # noqa: E402
from connectors import DocumentoCru  # noqa: E402


def documento(payload: object, url: str) -> DocumentoCru:
    return DocumentoCru(
        referencia=url, bytes=json.dumps(payload).encode("utf-8"),
        mime_type="application/json", url=url, fetched_at="2026-11-27T00:00:00Z",
    )


class ConectoresE1E2Test(unittest.TestCase):
    def test_camara_rejeita_host_inventado_e_parametro_invalido(self):
        self.assertTrue(cc.url_segura(cc.url_lista(ano=2026, sigla_tipo="PLP")))
        self.assertFalse(cc.url_segura("https://example.org/api/v2/proposicoes"))
        self.assertFalse(cc.url_segura("http://dadosabertos.camara.leg.br/api/v2/proposicoes"))
        self.assertNotIn("sigla=", cc.url_lista(ano=2026, sigla_tipo="PLP"))
        self.assertIn("siglaTipo=PLP", cc.url_lista(ano=2026, sigla_tipo="PLP"))

    def test_camara_extrai_apenas_campos_confirmados(self):
        url = cc.url_lista(ano=2026, sigla_tipo="PLP")
        doc = documento({"dados": [{
            "id": 1, "uri": url + "/1", "siglaTipo": "PLP", "numero": 2,
            "ano": 2026, "ementa": "Altera a Lei nº 9.099, de 1995.",
            "campoInexistente": "não deve aparecer",
        }], "links": [{"href": "https://example.org/errado"}]}, url)
        itens, links = cc.extrair_lista(doc)
        self.assertEqual(len(itens), 1)
        self.assertEqual(itens[0]["id"], "1")
        self.assertNotIn("campoInexistente", itens[0])
        self.assertEqual(links, [])

    def test_senado_usaprotege_rota_atual_e_registra_deprecacao(self):
        url = cs.url_processo(numdias=7, sigla="PLP", tramitando="S")
        self.assertIn("/dadosabertos/processo?", url)
        self.assertIn("numdias=7", url)
        self.assertTrue(cs.url_segura_processo(url))
        self.assertFalse(cs.url_segura_processo(
            "https://legis.senado.leg.br/dadosabertos/materia/atualizadas"))
        cobertura = cs.SenadoProcessoConnector().cobertura()
        self.assertIn("/materia/atualizadas", str(cobertura["rotas_deprecadas"]))
        self.assertIn("/dadosabertos/processo", str(cobertura["rotas_deprecadas"].values()))

    def test_senado_extrai_processo_sem_inferir_campos(self):
        url = cs.url_processo(numdias=7)
        doc = documento([{
            "id": 10, "codigoMateria": 20, "identificacao": "PLP 1/2026",
            "sigla": "PLP", "numero": "1", "ano": 2026,
            "ementa": "Altera a Lei nº 9.099, de 1995.",
            "situacaoAtual": "AGUARDANDO RELATOR", "tramitando": "Sim",
            "urlDocumento": "https://legis.senado.gov.br/x",
        }], url)
        itens = cs.extrair_processos(doc)
        self.assertEqual(len(itens), 1)
        self.assertEqual(itens[0]["casa"], "SF")
        self.assertEqual(itens[0]["situacao"], "AGUARDANDO RELATOR")


class ImpactoE3Test(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.catalogo = ie.carregar_catalogo(ROOT / "app/src/main/assets")

    def test_catalogo_vem_dos_assets_reais(self):
        self.assertGreaterEqual(len(self.catalogo), 20)
        self.assertTrue(all(item["uid"] and item["numero"] for item in self.catalogo))

    def test_aceita_referencia_unica_com_ano_e_artigos(self):
        resultado = ie.detectar(
            "Altera os arts. 122 e 123 da Lei nº 8.069, de 13 de julho de 1990.",
            self.catalogo,
        )
        self.assertEqual(resultado["motivo"], "ACEITO")
        self.assertEqual(resultado["aceitos"][0]["articleNumbers"], ["122", "123"])
        self.assertEqual(resultado["aceitos"][0]["confidence"], "alta")

    def test_rejeita_ambiguidade_e_ano_divergente(self):
        duplo = ie.detectar(
            "Altera a Lei nº 8.429, de 1992, e a Lei nº 9.099, de 1995.",
            self.catalogo,
        )
        self.assertEqual(duplo["motivo"], "AMBIGUO_MULTIPLAS_NORMAS")
        self.assertEqual(duplo["aceitos"], [])
        divergente = ie.detectar("Altera a Lei nº 8.429, de 1995.", self.catalogo)
        self.assertEqual(divergente["aceitos"], [])

    def test_sem_evidencia_nunca_gera_alvo(self):
        self.assertEqual(
            ie.detectar("Dispõe sobre assunto sem norma do catálogo.", self.catalogo)["aceitos"],
            [],
        )

    def test_classificacao_de_tramitacao_e_explicita(self):
        self.assertEqual(pe.classificar_tramitacao({"tramitando": "Sim"}), "EM_TRAMITE")
        self.assertEqual(pe.classificar_tramitacao({"tramitando": "Não"}), "ENCERRADA")
        self.assertEqual(
            pe.classificar_tramitacao({"situacao": "Perdeu a Eficácia"}), "ENCERRADA")
        self.assertEqual(
            pe.classificar_tramitacao({"situacao": "STATUS_NAO_INFORMADO"}), "DESCONHECIDA")
        self.assertEqual(
            pe.classificar_tramitacao({"situacao": "SIGLA INESPERIDA"}), "DESCONHECIDA")
        self.assertEqual(
            pe.classificar_tramitacao({"tramitando": "Sim", "situacao": "Perdeu a Eficácia"}),
            "DESCONHECIDA")

    def test_janela_da_camara_esta_no_cursor_e_no_asset(self):
        cursor = json.dumps({
            "ano": 2026, "paginas": 1, "desde": "2026-11-20", "ate": "2026-11-27",
            "siglaTipo": "PLP",
        }, sort_keys=True)
        refs = cc.CamaraProposicoesConnector().atualizados_desde(cursor)
        self.assertTrue(refs)
        self.assertTrue(all("dataInicio=2026-11-20" in r.identificador for r in refs))
        self.assertTrue(all("dataFim=2026-11-27" in r.identificador for r in refs))
        url = cc.url_lista(ano=2026, sigla_tipo="PLP", desde="2026-11-20", ate="2026-11-27")
        self.assertIn("dataInicio=2026-11-20", url)
        self.assertIn("dataFim=2026-11-27", url)
        dados = json.loads(
            (ROOT / "app/src/main/assets/proposicoes/proposicoes.json").read_text(encoding="utf-8")
        )
        self.assertEqual(dados["janela"]["desde"], "2026-11-20")
        self.assertEqual(dados["janela"]["ate"], "2026-11-27")
        self.assertIn("2026-11-20", dados["coleta"]["camara"]["cursor"])
        self.assertIn("2026-11-27", dados["coleta"]["camara"]["cursor"])
        self.assertIn("dataInicio/dataFim", dados["janela"]["camara"])
        self.assertFalse(any("sem interpretação confirmada" in lacuna
                             for lacuna in dados["lacunas"]))


class AssetEPersistenciaTest(unittest.TestCase):
    def test_asset_tem_contrato_evidencia_e_cursor(self):
        dados = json.loads(
            (ROOT / "app/src/main/assets/proposicoes/proposicoes.json").read_text(encoding="utf-8")
        )
        self.assertEqual(dados["contract_version"], 1)
        self.assertTrue(dados["checkedAt"].endswith("Z"))
        self.assertTrue(dados["coleta"]["camara"]["cursor"])
        self.assertTrue(dados["coleta"]["senado"]["cursor"])
        self.assertIn("EM_TRAMITE", dados["estatisticas"]["situacao_tramitacao"])
        self.assertGreater(dados["estatisticas"]["itens_coletados"], 0)
        for proposta in dados["propositions"]:
            self.assertTrue(proposta["id"])
            self.assertTrue(proposta["targets"])
            for alvo in proposta["targets"]:
                self.assertTrue(alvo["evidence"])
                self.assertTrue(alvo["method"])
                self.assertTrue(alvo["normUid"].startswith("urn:lex:br:"))
                self.assertTrue(alvo["targetKey"])
                self.assertIn(alvo["reviewStatus"], ("PENDENTE", "CONFIRMADO", "REJEITADO"))
            self.assertIn(
                proposta["situacaoTramitacao"], ("EM_TRAMITE", "ENCERRADA", "DESCONHECIDA"))

    def test_manifest_registra_fontes_de_proposicoes(self):
        fontes = bm.fontes(ROOT / "app/src/main/assets")
        self.assertIn("proposicoes-camara", fontes)
        self.assertIn("proposicoes-senado", fontes)
        self.assertTrue(fontes["proposicoes-camara"]["last_cursor"])
        self.assertTrue(fontes["proposicoes-senado"]["last_checked_at"])

    def test_sqlite_e_add_only_com_dados_de_proposicoes(self):
        fonte = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text()
        esquema = (ROOT / "app/src/main/java/com/codex/juris/data/LegalSchema.kt").read_text()
        self.assertIn("const val DB_VERSION = LegalSchema.VERSION", fonte)
        self.assertIn("const val VERSION = 8", esquema)
        self.assertNotIn("DROP ", fonte.upper())
        self.assertIn("CREATE TABLE IF NOT EXISTS proposition", fonte)
        alteracoes = re.findall(r'ALTER\s+TABLE\s+\w+\s+(.+?)(?:"|\)|$)', fonte, re.I | re.S)
        self.assertTrue(all(re.match(r"\s*ADD\s+COLUMN\b", item, re.I) for item in alteracoes))


if __name__ == "__main__":
    unittest.main()
