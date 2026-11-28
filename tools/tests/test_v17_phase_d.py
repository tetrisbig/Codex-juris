"""Testes offline da Fase D (v1.7): classificação, calendário e reconciliação."""

import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import vigencia_d  # noqa: E402

class VigenciaDTest(unittest.TestCase):
    def test_classificacao_das_formas_reais(self):
        casos = {
            "Esta Lei entra em vigor na data de sua publicação.": "IMEDIATA",
            "Esta Lei entra em vigor após decorridos 180 (cento e oitenta) dias de sua publicação.":
                "PRAZO_DIAS",
            "Esta Lei entra em vigor no prazo de sessenta dias da sua publicação.": "PRAZO_DIAS",
            "Esta Lei entra em vigor cento e vinte dias após sua publicação.": "PRAZO_DIAS",
            "Esta Lei entra em vigor no 1º (primeiro) dia do 6º (sexto) mês após a sua publicação.":
                "COMPLEXA_MESES",
            "Esta Lei entra em vigor: I - (VETADO); II - na data de sua publicação, para os demais artigos.":
                "RESSALVA",
        }
        for trecho, esperado in casos.items():
            self.assertEqual(vigencia_d.classificar(trecho)["tipo"], esperado, trecho)

    def test_calendario_limite_e_rationale(self):
        imediata = vigencia_d.calcular(
            {"tipo": "IMEDIATA", "trecho": "na data de sua publicação", "quantidade": None,
             "data": None}, "2024-12-31")
        self.assertEqual(imediata["effectiveFrom"], "2024-12-31")
        self.assertIn("CALCULATED", imediata["effectiveBasis"])
        self.assertTrue(imediata["rationale"])

        dias = vigencia_d.calcular(
            {"tipo": "PRAZO_DIAS", "trecho": "45 dias após a publicação", "quantidade": 45,
             "data": None}, "2024-12-15")
        self.assertEqual(dias["effectiveFrom"], "2025-01-29")

        meses = vigencia_d.calcular(
            {"tipo": "PRAZO_MESES", "trecho": "1 mês", "quantidade": 1, "data": None},
            "2024-01-31")
        self.assertEqual(meses["effectiveFrom"], "2024-02-29")

        anos = vigencia_d.calcular(
            {"tipo": "PRAZO_ANOS", "trecho": "1 ano", "quantidade": 1, "data": None},
            "2024-02-29")
        self.assertEqual(anos["effectiveFrom"], "2025-02-28")

    def test_sem_publicacao_nao_calcula(self):
        resultado = vigencia_d.calcular(
            {"tipo": "IMEDIATA", "trecho": "na data de sua publicação", "quantidade": None,
             "data": None}, None)
        self.assertIsNone(resultado["effectiveFrom"])
        self.assertEqual(resultado["effectiveBasis"], "UNKNOWN")
        self.assertIn("publicação", resultado["rationale"])

    def test_corpus_real_e_controle_manual(self):
        itens = vigencia_d.classificar_corpus(vigencia_d.corpus_real())
        self.assertGreaterEqual(len(itens), 40)
        controle = json.loads(
            (ROOT / "tools/state/vigencia_controle_d.json").read_text(encoding="utf-8"))
        metricas = vigencia_d.medir_controle(controle)
        self.assertGreaterEqual(metricas["precisao"], 0.95)

    def test_cache_vazio_nao_autoriza_lindb(self):
        url = "https://fonte.oficial/lei-1"
        with tempfile.TemporaryDirectory() as tmp:
            raiz = Path(tmp)
            nome = hashlib.sha1(url.encode("utf-8")).hexdigest() + ".html"
            (raiz / nome).write_text("   \n", encoding="latin-1")
            history = {"entries": {"art-1": {"versions": [{
                "sequence": 0, "kind": "ORIGINAL", "text": "x",
                "recoveryStatus": "CONFIRMED_FULL", "evidenceUrl": url,
                "normCausa": "Lei nº 1 de 01/01/2000", "publishedAt": "2000-01-02",
            }]}}}
            with patch.object(vigencia_d, "CACHE", raiz):
                vigencia_d.reconcililar(history)
        versao = history["entries"]["art-1"]["versions"][0]
        self.assertFalse(vigencia_d.ato_legivel("   \n"))
        self.assertEqual(versao["effectiveBasis"], "UNKNOWN")
        self.assertIsNone(versao["effectiveFrom"])
        self.assertIn("ato_ilegivel", versao["rationale"])

    def test_reconciliacao_e_idempotente(self):
        history = {"entries": {"art-1": {"versions": [
            {"sequence": 0, "kind": "ORIGINAL", "text": "texto", "recoveryStatus": "CONFIRMED_FULL"},
            {"sequence": 1, "kind": "ALTERED", "text": "texto", "recoveryStatus": "EVENT_ONLY",
             "eventId": "inexistente", "normCausa": "Decreto nº 1 de 01/01/2000"},
        ]}}}
        primeiro = vigencia_d.reconcililar(history)
        copia = json.dumps(history, sort_keys=True)
        segundo = vigencia_d.reconcililar(history)
        self.assertEqual(copia, json.dumps(history, sort_keys=True))
        self.assertEqual(segundo["contadores"]["ja_processadas"], primeiro["versoesAlteradas"])
        for versao in history["entries"]["art-1"]["versions"]:
            self.assertEqual(versao["effectiveBasis"], "UNKNOWN")
            self.assertIsNone(versao["effectiveFrom"])


if __name__ == "__main__":
    unittest.main()
