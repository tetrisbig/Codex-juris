#!/usr/bin/env python3
"""F1: capas oficiais, vínculos literais, offline-first e ausência de tese."""
from __future__ import annotations

import copy
import json
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlparse

import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
import build_manifest as bm  # noqa: E402
import cjhttp  # noqa: E402
import juris_f1 as jf  # noqa: E402


class TestFaseF1(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.curadoria = json.loads(jf.CURADORIA.read_text(encoding="utf-8"))
        cls.snapshot_texto = jf.SAIDA.read_text(encoding="utf-8")
        cls.snapshot = json.loads(cls.snapshot_texto)
        cls.alvos = [
            alvo
            for processo in cls.snapshot.get("processes") or []
            for alvo in (processo.get("targets") or [])
        ]

    def test_snapshot_reproduzivel_por_comando_unico(self):
        primeiro = jf.montar(self.curadoria, jf.CARIMBO, False)
        segundo = jf.montar(self.curadoria, jf.CARIMBO, False)
        self.assertEqual(jf.compacto(primeiro), jf.compacto(segundo))
        self.assertEqual(
            self.snapshot_texto,
            json.dumps(primeiro, sort_keys=True, ensure_ascii=False, indent=2) + "\n",
        )

    def test_cli_check_valida_curadoria_sem_gravar(self):
        antes = jf.SAIDA.read_bytes()
        resultado = subprocess.run(
            [sys.executable, str(ROOT / "tools/juris_f1.py"), "--check",
             "--checked-at", jf.CARIMBO],
            cwd=ROOT, capture_output=True, text=True,
        )
        self.assertEqual(resultado.returncode, 0, resultado.stderr)
        dados = json.loads(resultado.stdout)
        self.assertTrue(dados["valido"])
        self.assertEqual(dados["processos"], len(self.snapshot["processes"]))
        self.assertEqual(
            dados["vinculos"],
            sum(len(p.get("targets") or []) for p in self.snapshot["processes"]),
        )
        self.assertEqual(jf.SAIDA.read_bytes(), antes)

    def test_vinculo_literal_e_estavel(self):
        self.assertTrue(self.alvos)
        self.assertEqual(len({a["refId"] for a in self.alvos}), len(self.alvos))
        self.assertEqual(len({a["targetKey"] for a in self.alvos}), len(self.alvos))
        for alvo in self.alvos:
            artigos = jf.artigos_do_asset(alvo["evidenceFile"])
            self.assertIn(alvo["evidence"], artigos[str(alvo["articleNumber"])])
            self.assertTrue(alvo["articleUid"].endswith("#art-" + alvo["articleNumber"]))
            self.assertEqual(alvo["reviewStatus"], "PENDENTE")
            self.assertFalse(alvo.get("reviewedBy"))
            self.assertFalse(alvo.get("reviewedAt"))

    def test_citacao_modificada_e_rejeitada(self):
        alterada = copy.deepcopy(self.curadoria)
        alterada["fontes"][0]["targets"][0]["evidence"] = "(Vide ADI 9999)"
        with self.assertRaises(ValueError):
            jf.montar(alterada, jf.CARIMBO, False)

    def test_cobertura_e_lacunas_explicitas(self):
        cobertura = self.snapshot["cobertura"]
        self.assertTrue(cobertura["declarada"])
        self.assertTrue(cobertura["semTextoDecisorio"])
        self.assertTrue(cobertura["semTeseInferida"])
        self.assertTrue(cobertura["porTribunal"])
        self.assertGreater(len(self.snapshot["lacunas"]), 0)
        self.assertTrue(any("1004752-21.2020.5.02.0000" in json.dumps(lacuna, ensure_ascii=False)
                            for lacuna in self.snapshot["lacunas"]))

    def test_urls_oficiais_e_whitelist(self):
        self.assertTrue(jf.host_oficial("https://portal.stf.jus.br/processos/detalhe.asp"))
        self.assertFalse(jf.host_oficial("http://portal.stf.jus.br/processos"))
        self.assertFalse(jf.host_oficial("https://example.com/stf"))
        self.assertFalse(jf.host_oficial("https://portal.stf.jus.br.evil.test/x"))
        for processo in self.snapshot["processes"]:
            for chave in ("evidenceUrl", "movementsUrl"):
                url = processo.get(chave)
                if url:
                    self.assertTrue(jf.host_oficial(url), url)
                    self.assertTrue(urlparse(url).hostname.endswith("jus.br"))

    def test_sem_texto_decisorio_ou_tese(self):
        proibidas = ("tese", "ementa", "decisao", "decision", "acordao", "texto_decisorio")
        chaves = (
            {chave for p in self.snapshot["processes"] for chave in p}
            | {chave for alvo in self.alvos for chave in alvo}
        )
        self.assertEqual(
            [c for c in chaves if any(palavra in c.lower() for palavra in proibidas)], [])
        fonte = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text()
        self.assertIn("status TEXT NOT NULL DEFAULT 'SEM_TESE'", fonte)

    def test_offline_first_sem_chamada_de_rede(self):
        original_post = jf.cjhttp.post_json
        original_get = jf.cjhttp.fetch_bytes

        def proibido(*_args, **_kwargs):
            raise AssertionError("rede chamada na geração offline")

        jf.cjhttp.post_json = proibido
        jf.cjhttp.fetch_bytes = proibido
        try:
            gerado = jf.montar(self.curadoria, jf.CARIMBO, False)
        finally:
            jf.cjhttp.post_json = original_post
            jf.cjhttp.fetch_bytes = original_get
        self.assertEqual(
            jf.compacto(gerado), jf.compacto(self.snapshot))
        self.assertEqual(
            gerado["coleta"]["datajud"]["estado"], "NAO_CONSULTADO")

    def test_datajud_sem_resposta_vira_lacuna(self):
        original = jf.cjhttp.post_json

        def gateway(*_args, **_kwargs):
            return cjhttp.FetchResult(
                url=jf.DATAJUD, status="ERROR", mime_type="application/json",
                content=b"", source="datajud", attempts=1, http_status=504,
                error="504 Gateway Time-out",
            )

        jf.cjhttp.post_json = gateway
        try:
            resultado = jf.consultar_datajud(jf.CARIMBO)
        finally:
            jf.cjhttp.post_json = original
        self.assertEqual(resultado["estado"], "LACUNA_EXPLICITA")
        self.assertEqual(resultado["httpStatus"], 504)
        self.assertNotIn("tribunal", resultado)
        self.assertNotIn("classe", resultado)
        self.assertNotIn("movimentos", resultado)

    def test_schema_v7_add_only(self):
        fonte = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text()
        esquema = (ROOT / "app/src/main/java/com/codex/juris/data/LegalSchema.kt").read_text()
        self.assertIn("const val DB_VERSION = LegalSchema.VERSION", fonte)
        self.assertIn("const val VERSION = 8", esquema)
        self.assertNotIn("DROP ", fonte.upper())
        alteracoes = re.findall(r"ALTER\s+TABLE\s+\w+\s+(.+?)(?:\"|\)|$)", fonte, re.I | re.S)
        self.assertTrue(all(re.match(r"\s*ADD\s+COLUMN\b", a, re.I) for a in alteracoes))
        for tabela in ("juris_ref", "juris_favorite", "precedent"):
            self.assertIn(f'"{tabela}" to', fonte)
        self.assertIn("CREATE INDEX IF NOT EXISTS idx_juris_ref_article", fonte)

    def test_auditoria_verificador_e_gate_incluem_f1(self):
        auditoria = subprocess.run(
            [sys.executable, str(ROOT / "tools/audit_sqlite.py")],
            cwd=ROOT, capture_output=True, text=True,
        )
        self.assertEqual(auditoria.returncode, 0, auditoria.stderr)
        self.assertTrue(json.loads(auditoria.stdout)["gate_publicacao"])
        verificador = subprocess.run(
            [sys.executable, str(ROOT / "tools/verify_phase_f1.py")],
            cwd=ROOT, capture_output=True, text=True,
        )
        self.assertEqual(verificador.returncode, 0, verificador.stderr)
        self.assertTrue(json.loads(verificador.stdout)["aprovado"])
        self.assertTrue(bm.executar_gate()["aprovado"])

    def test_manifest_registra_contagens_e_estado_datajud(self):
        contagens = bm.contagens(ROOT / "app/src/main/assets")
        self.assertEqual(contagens["juris_processes"], 3)
        self.assertEqual(contagens["juris_links"], 3)
        self.assertGreater(contagens["juris_lacunas"], 0)
        fontes = bm.fontes(ROOT / "app/src/main/assets")
        self.assertIn("datajud", fontes)
        self.assertEqual(fontes["datajud"]["estado"], "NAO_CONSULTADO")


if __name__ == "__main__":
    unittest.main()
