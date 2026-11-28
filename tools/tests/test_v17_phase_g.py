"""Testes offline da Fase G (v1.7): identidade de build e manifest."""

import datetime as dt
import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import build_manifest as bm  # noqa: E402


def criar_assets(raiz: Path) -> None:
    (raiz / "lawversions").mkdir(parents=True)
    (raiz / "senado").mkdir(parents=True)
    (raiz / "laws").mkdir(parents=True)
    (raiz / "lawversions/history.json").write_text(json.dumps({"entries": {
        "a": {"versions": [{"sequence": 0}]}, "b": {"versions": []},
    }}), encoding="utf-8")
    (raiz / "senado/timeline.json").write_text(json.dumps({
        "checkedAt": "2026-11-27T12:00:00Z",
        "cursors": {"senado": "cursor-1"},
        "norms": {"n1": {"events": [{"id": 1}, {"id": 2}]}, "n2": {"events": []}},
    }), encoding="utf-8")
    (raiz / "laws/lei.md").write_text("Lei de teste", encoding="utf-8")


class BuildManifestTest(unittest.TestCase):
    def test_versao_e_monotonica_mesmo_stamp(self):
        agora = dt.datetime(2026, 11, 27, 19, 5, 3, tzinfo=dt.timezone.utc)
        v1 = bm.proxima_versao(None, agora)
        v2 = bm.proxima_versao(v1, agora)
        v3 = bm.proxima_versao(v2, agora)
        self.assertLess(bm.versao_ordenada(v1), bm.versao_ordenada(v2))
        self.assertLess(bm.versao_ordenada(v2), bm.versao_ordenada(v3))
        self.assertEqual(v3, "1.7.0-20261127T190503Z.2")

    def test_hashes_e_contagens_sao_reais(self):
        with tempfile.TemporaryDirectory() as tmp:
            raiz = Path(tmp)
            criar_assets(raiz)
            arquivos = bm.arquivos_dos_assets(raiz)
            self.assertEqual(set(arquivos), {
                "lawversions/history.json", "senado/timeline.json", "laws/lei.md"})
            self.assertEqual(
                arquivos["laws/lei.md"]["sha256"],
                hashlib.sha256(b"Lei de teste").hexdigest())
            self.assertEqual(bm.contagens(raiz), {
                "norms": 2, "articles": 2, "events": 2, "versions": 1})
            self.assertEqual(bm.fontes(raiz)["senado"]["last_cursor"], "cursor-1")

    def test_lacuna_de_cursor_e_explicita(self):
        with tempfile.TemporaryDirectory() as tmp:
            raiz = Path(tmp)
            criar_assets(raiz)
            timeline = json.loads((raiz / "senado/timeline.json").read_text())
            timeline.pop("cursors")
            (raiz / "senado/timeline.json").write_text(json.dumps(timeline))
            self.assertEqual(bm.fontes(raiz)["senado"]["estado"], "LACUNA_EXPLICITA")

    def test_manifest_valido_e_deteccao_de_divergencia(self):
        with tempfile.TemporaryDirectory() as tmp:
            raiz = Path(tmp)
            criar_assets(raiz)
            bi = bm.montar_buildinfo(raiz)
            man = bm.montar_manifest(bi, None)
            self.assertTrue(bm.validar(bi, man, raiz)["valido"])
            (raiz / "laws/lei.md").write_text("redação alterada sem build novo", encoding="utf-8")
            resultado = bm.validar(bi, man, raiz)
            self.assertFalse(resultado["valido"])
            self.assertIn("hashes/tamanhos", " ".join(resultado["erros"]))

    def test_checksums_gerado_e_validado(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            raiz = base / "assets"
            criar_assets(raiz)
            (raiz / "buildinfo.json").write_text("{}", encoding="utf-8")
            destino = base / "dist/CHECKSUMS-v1.7.txt"
            with patch.object(bm, "CHECKSUMS", destino):
                bm.escrever_checksums(raiz)
                self.assertTrue(bm.validar_checksums(raiz)["valido"])
                (raiz / "laws/lei.md").write_text("mudou", encoding="utf-8")
                self.assertFalse(bm.validar_checksums(raiz)["valido"])

    def test_gate_reprovado_nao_grava_manifest(self):
        with tempfile.TemporaryDirectory() as tmp:
            raiz = Path(tmp)
            criar_assets(raiz / "app/src/main/assets")
            dist = raiz / "dist"
            destino_bi = raiz / "app/src/main/assets/buildinfo.json"
            destino_man = dist / "update-manifest.json"
            with patch.object(bm, "ROOT", raiz), patch.object(bm, "ASSETS", raiz / "app/src/main/assets"), \
                    patch.object(bm, "BUILDINFO", destino_bi), patch.object(bm, "DIST", dist), \
                    patch.object(bm, "UPDATE_MANIFEST", destino_man), \
                    patch.object(bm, "executar_gate", return_value=bm.gate(False, "gate reprovado")), \
                    patch.object(sys, "argv", ["build_manifest.py"]):
                self.assertEqual(bm.main(), 2)
            self.assertFalse(destino_bi.exists())
            self.assertFalse(destino_man.exists())


if __name__ == "__main__":
    unittest.main()
