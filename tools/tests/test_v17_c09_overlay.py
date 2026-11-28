"""C-09: overlay de revisões humanas — validação, persistência e idempotência."""

import json
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import overlay_e3 as oe  # noqa: E402
import proposicoes_e as pe  # noqa: E402

URL_OFICIAL = "https://www.camara.leg.br/proposicoesWeb/prop_mostrarintegra?codteor=3197428"
ASSET = ROOT / "app/src/main/assets/proposicoes/proposicoes.json"


def amostra():
    return json.loads(ASSET.read_text(encoding="utf-8"))["propositions"]


def overlay_base(decisoes=None):
    return {
        "overlayVersion": 1,
        "meta": {"reviewerName": "Revisor de teste", "updatedAt": "2026-11-28T00:00:00Z"},
        "decisions": decisoes or [],
    }


def decisao(proposta, alvo, verdict="CONFIRMED", note=None):
    item = {
        "propositionRef": proposta["id"],
        "targetKey": oe.alvo_key(alvo),
        "verdict": verdict,
        "evidenceUrl": URL_OFICIAL,
        "reviewedBy": "Revisor de teste",
        "reviewedAt": "2026-11-28T01:02:03Z",
    }
    if note is not None:
        item["note"] = note
    return item


class OverlayC09Test(unittest.TestCase):
    def test_overlay_versionado_valido_e_assinado(self):
        carregado = oe.carregar()
        self.assertEqual(carregado["overlayVersion"], 1)
        self.assertEqual(len(carregado["decisions"]), 52)
        self.assertEqual(carregado["meta"]["reviewerName"], "Ledson")
        self.assertEqual(carregado["meta"]["updatedAt"], "2026-11-28T13:21:00Z")
        self.assertEqual(
            {v: sum(1 for d in carregado["decisions"] if d["verdict"] == v)
             for v in ("CONFIRMED", "REJECTED")},
            {"CONFIRMED": 51, "REJECTED": 1},
        )

    def test_round_trip_por_escrita_atomica(self):
        proposta, alvo = amostra()[0], amostra()[0]["targets"][0]
        esperado = overlay_base([decisao(proposta, alvo, note="conferido")])
        with tempfile.TemporaryDirectory() as tmp:
            destino = Path(tmp) / "overlay.json"
            oe.salvar(esperado, destino)
            self.assertEqual(oe.carregar(destino), esperado)
            self.assertEqual(sorted(p.name for p in Path(tmp).iterdir()), ["overlay.json"])

    def test_overlay_malformado_aborta(self):
        proposta, alvo = amostra()[0], amostra()[0]["targets"][0]
        base = decisao(proposta, alvo)
        casos = []
        incompleto = dict(base)
        incompleto.pop("reviewedBy")
        casos.append(overlay_base([incompleto]))
        casos.append(overlay_base([{**base, "verdict": "TALVEZ"}]))
        casos.append(overlay_base([{**base, "reviewedAt": "28/11/2026"}]))
        casos.append(overlay_base([{**base, "evidenceUrl": "http://www.camara.leg.br/x"}]))
        casos.append(overlay_base([{**base, "evidenceUrl": "https://example.org/x"}]))
        casos.append(overlay_base([{**base, "verdict": "REJECTED"}]))
        casos.append({"overlayVersion": 2, "meta": overlay_base()["meta"], "decisions": []})
        for caso in casos:
            with self.subTest(caso=caso):
                with tempfile.TemporaryDirectory() as tmp:
                    destino = Path(tmp) / "overlay.json"
                    destino.write_text(json.dumps(caso), encoding="utf-8")
                    with self.assertRaises(oe.OverlayInvalido):
                        oe.carregar(destino)

    def test_duplicidade_e_referencia_inexistente(self):
        proposta, alvo = amostra()[0], amostra()[0]["targets"][0]
        item = decisao(proposta, alvo)
        with self.assertRaises(oe.OverlayInvalido):
            oe.indice([item, item])
        with tempfile.TemporaryDirectory() as tmp:
            destino = Path(tmp) / "overlay.json"
            destino.write_text(json.dumps(overlay_base([item, item])), encoding="utf-8")
            with self.assertRaises(oe.OverlayInvalido):
                oe.carregar(destino)
        nonexistente = {**item, "propositionRef": "XXX-0-0000"}
        with self.assertRaises(oe.OverlayInvalido):
            oe.aplicar(amostra(), overlay_base([nonexistente]))

    def test_aplicacao_e_reexecucao_idempotentes(self):
        propostas = amostra()
        overlay = oe.carregar()
        chaves_antes = [oe.alvo_key(p["targets"][0]) for p in propostas]
        contagens1 = oe.aplicar(propostas, overlay)
        bytes1 = json.dumps(propostas, ensure_ascii=False, sort_keys=True)
        contagens2 = oe.aplicar(propostas, overlay)
        bytes2 = json.dumps(propostas, ensure_ascii=False, sort_keys=True)
        self.assertEqual(bytes1, bytes2)
        self.assertEqual(contagens1, contagens2)
        self.assertEqual(contagens1, {"PENDENTE": 0, "CONFIRMADO": 51, "REJEITADO": 1})
        self.assertEqual(
            [p["targets"][0]["targetKey"] for p in propostas], chaves_antes)

    def test_decisoes_registradas_sobrevivem_a_geracao_dos_documentos(self):
        propostas = amostra()
        proposta = propostas[0]
        alvo = proposta["targets"][0]
        confirmada = decisao(proposta, alvo, note=None)
        rejeitada = decisao(propostas[1], propostas[1]["targets"][0], "REJECTED",
                            note="ementa cita norma diversa da detectada")
        overlay = overlay_base([confirmada, rejeitada])
        with tempfile.TemporaryDirectory() as tmp:
            overlay_path = Path(tmp) / "overlay.json"
            oe.salvar(overlay, overlay_path)
            bytes_overlay = overlay_path.read_bytes()
            carregado = oe.carregar(overlay_path)
            contagens = oe.aplicar(propostas, carregado)
            self.assertEqual(contagens, {"PENDENTE": 50, "CONFIRMADO": 1, "REJEITADO": 1})
            revisao = Path(tmp) / "revisao.md"
            kit = Path(tmp) / "kit.md"
            original_revisao, original_kit = pe.REVISAO, pe.KIT
            pe.REVISAO, pe.KIT = revisao, kit
            try:
                janela = {"desde": "2026-11-20", "ate": "2026-11-27"}
                pe.escrever_revisao(propostas, janela, {}, contagens)
                primeiro = revisao.read_bytes()
                pe.escrever_revisao(propostas, janela, {}, contagens)
                self.assertEqual(primeiro, revisao.read_bytes())
                pe.escrever_kit(propostas, janela)
                kit_bytes = kit.read_bytes()
                pe.escrever_kit(propostas, janela)
                self.assertEqual(kit_bytes, kit.read_bytes())
            finally:
                pe.REVISAO, pe.KIT = original_revisao, original_kit
            texto = revisao.read_text(encoding="utf-8")
            self.assertIn("CONFIRMADO por Revisor de teste em 2026-11-28T01:02:03Z", texto)
            self.assertIn("REJEITADO por Revisor de teste em 2026-11-28T01:02:03Z", texto)
            self.assertIn("ementa cita norma diversa da detectada", texto)
            self.assertIn(confirmada["targetKey"], texto)
            self.assertEqual(overlay_path.read_bytes(), bytes_overlay)

    def test_contagens_sao_explicitas(self):
        self.assertEqual(
            oe.contagens(amostra()), {"PENDENTE": 0, "CONFIRMADO": 51, "REJEITADO": 1})
        with self.assertRaises(oe.OverlayInvalido):
            oe.contagens([{"targets": [{"reviewStatus": "DESCONHECIDO"}]}])


if __name__ == "__main__":
    unittest.main()
