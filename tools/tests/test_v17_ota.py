#!/usr/bin/env python3
"""Publicação estática contínua: assets preparados, hashes e retenção de versões."""
from __future__ import annotations

import ast
import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
import build_manifest as bm  # noqa: E402
import publicar_pages as pub  # noqa: E402


class TestPublicacaoEstatica(unittest.TestCase):

    def setUp(self):
        self.originais = {
            "bm.ASSETS": bm.ASSETS, "bm.BUILDINFO": bm.BUILDINFO,
            "bm.DIST": bm.DIST, "bm.UPDATE_MANIFEST": bm.UPDATE_MANIFEST,
            "bm.CHECKSUMS": bm.CHECKSUMS,
            "pub.ASSETS": pub.ASSETS, "pub.DIST": pub.DIST,
            "pub.MANIFEST": pub.MANIFEST, "pub.VERSOES": pub.VERSOES,
            "pub.INDICE": pub.INDICE,
        }
        self.tmp = Path(tempfile.mkdtemp())

    def tearDown(self):
        modulos = {"bm": sys.modules["build_manifest"], "pub": sys.modules["publicar_pages"]}
        for nome, valor in self.originais.items():
            atalho, atributo = nome.split(".")
            setattr(modulos[atalho], atributo, valor)
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _preparar_raiz(self) -> tuple[Path, dict, dict]:
        assets = self.tmp / "app/src/main/assets"
        dist = self.tmp / "dist"
        assets.mkdir(parents=True)
        dist.mkdir(parents=True)
        (assets / "law.txt").write_text("Lei com acentuação çãõ", encoding="utf-8")
        dados = bm.arquivos_dos_assets(assets)
        bi = {
            "data_version": "1.7.0-20261128T000000Z",
            "contract_version": 2,
            "generated_at": "2026-11-28T00:00:00Z",
            "generator_version": "1.7.0",
            "files": dados,
            "sources": {},
            "counts": {},
        }
        man = bm.montar_manifest(bi, None)
        (assets / "buildinfo.json").write_text(
            json.dumps(bi, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        (dist / "buildinfo.json").write_text(
            json.dumps(bi, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        (dist / "update-manifest.json").write_text(
            json.dumps(man, ensure_ascii=False, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        (dist / "CHECKSUMS-v1.7.txt").write_text(
            "\n".join(bm.linhas_checksums(assets)) + "\n", encoding="utf-8")
        return self.tmp, bi, man

    def test_prepara_assets_e_indice_sem_rede(self):
        raiz, bi, man = self._preparar_raiz()
        resultado = pub.preparar(raiz)
        self.assertTrue(resultado["preparado"])
        self.assertEqual(resultado["data_version"], bi["data_version"])
        self.assertEqual((raiz / "dist/assets/law.txt").read_text(encoding="utf-8"),
                         "Lei com acentuação çãõ")
        self.assertEqual(bm.sha256(raiz / "dist/assets/law.txt"),
                         man["files"]["law.txt"]["sha256"])
        indice = json.loads((raiz / "dist/versoes/indice.json").read_text(encoding="utf-8"))
        self.assertEqual(indice["atual"], bi["data_version"])
        self.assertEqual(indice["retencao"], 12)
        self.assertTrue((raiz / f"dist/versoes/{bi['data_version']}/update-manifest.json").is_file())

    def test_rejeita_asset_modificado_apos_manifesto(self):
        raiz, _, _ = self._preparar_raiz()
        (raiz / "app/src/main/assets/law.txt").write_text("texto alterado", encoding="utf-8")
        with self.assertRaises(ValueError):
            pub.preparar(raiz)
        self.assertFalse((raiz / "dist/assets").exists())

    def test_retem_no_maximo_doze_versoes(self):
        raiz, bi, _ = self._preparar_raiz()
        versoes = raiz / "dist/versoes"
        versoes.mkdir(parents=True)
        for n in range(13):
            nome = f"1.7.0-202611{n:02d}T000000Z"
            (versoes / nome).mkdir()
        pub.preparar(raiz)
        restantes = [p.name for p in versoes.iterdir() if p.is_dir()]
        self.assertLessEqual(len(restantes), 12)
        self.assertIn(bi["data_version"], restantes)

    def test_verificar_sem_gravar(self):
        raiz, bi, _ = self._preparar_raiz()
        resultado = pub.verificar(raiz)
        self.assertTrue(resultado["valido"])
        self.assertEqual(resultado["data_version"], bi["data_version"])
        self.assertFalse((raiz / "dist/assets").exists())

    def test_workflow_deploy_sem_push(self):
        workflow = (ROOT / ".github/workflows/atualizar-dados.yml").read_text(encoding="utf-8")
        self.assertIn("actions/deploy-pages@v4", workflow)
        self.assertIn("python3 tools/build_manifest.py", workflow)
        self.assertIn("python3 tools/ci_dados.py", workflow)
        self.assertNotIn("git push", workflow)
        self.assertNotIn("workflow_dispatch: false", workflow)

    def test_workflow_preserva_gate_e_snapshot_revisado(self):
        workflow = (ROOT / ".github/workflows/atualizar-dados.yml").read_text(encoding="utf-8")
        # verify_phase_cd.py usa git show de commits antigos: checkout raso
        # faria o gate falhar no runner antes do deploy.
        self.assertIn("fetch-depth: 0", workflow)
        # E3/C-09 é um snapshot com vereditos humanos (51 CONFIRMADO /
        # 1 REJEITADO), e F1 é curadoria aprovada por ADR-001. Regenerá-los
        # com data corrente acrescentaria itens sem decisão e mudaria o sha256
        # das capas, quebrando os testes de reprodução. O job atualiza apenas
        # a fonte contínua (timeline), sem tocar em snapshots revisados.
        self.assertNotIn("proposicoes_e.py", workflow)
        self.assertNotIn("--numdias", workflow)
        self.assertNotIn("tools/juris_f1.py", workflow)
        self.assertIn("fetch_senado_timeline.py --refresh", workflow)
        # cjhttp.py importa requests; runner limpo precisa instalá-lo antes
        # de qualquer gerador, senão o gate nem chega a rodar.
        self.assertIn("-r requirements.txt", workflow)
        self.assertIn("requests", (ROOT / "requirements.txt").read_text(encoding="utf-8"))

    def test_snapshot_c09_permanece_congelado(self):
        # Nenhum teste foi relaxado: as contagens revisadas e a janela
        # aprovada continuam exatas, protegendo contra veredito inventado.
        dados = json.loads(
            (ROOT / "app/src/main/assets/proposicoes/proposicoes.json").read_text(encoding="utf-8")
        )
        self.assertEqual(dados["janela"], {
            "ate": "2026-11-27",
            "camara": "dataInicio/dataFim aplicados ao intervalo de tramitação",
            "desde": "2026-11-20",
            "senado": "numdias relativo à requisição; --ate não altera a janela do Senado",
        })
        self.assertEqual(dados["estatisticas"]["revisao"], {
            "PENDENTE": 0, "CONFIRMADO": 51, "REJEITADO": 1,
        })

    def test_geradores_compativeis_com_python_311(self):
        # O runner usa Python 3.11; sintaxe aceita só a partir de 3.12 (como
        # backslash dentro de expressão de f-string) quebraria a publicação.
        for caminho in sorted((ROOT / "tools").glob("*.py")):
            with self.subTest(arquivo=caminho.name):
                ast.parse(
                    caminho.read_text(encoding="utf-8"),
                    filename=str(caminho),
                    feature_version=(3, 11),
                )

    def test_app_usa_host_decidido_pelo_dono(self):
        fonte = (ROOT / "app/src/main/java/com/codex/juris/data/Prefs.kt").read_text(encoding="utf-8")
        self.assertIn('const val UPDATE_BASE_URL_PADRAO = "https://tetrisbig.github.io/Codex-juris/"', fonte)
        self.assertIn("sp.getString(\"update_base_url\", UPDATE_BASE_URL_PADRAO)", fonte)


if __name__ == "__main__":
    unittest.main()
