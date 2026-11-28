#!/usr/bin/env python3
"""Integridade documental do CodexJuris 1.6 (dados gerados, não fabricados).

Execução: python3 -m unittest discover -s tools/tests -p 'test_*.py' -v
"""

import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TIMELINE = ROOT / "app/src/main/assets/senado/timeline.json"
HISTORY = ROOT / "app/src/main/assets/lawversions/history.json"

CP = "urn:lex:br:federal:decreto.lei:1940-12-07;2848"
CF = "urn:lex:br:federal:constituicao:1988-10-05;1988"
CC = "urn:lex:br:federal:lei:2002-01-10;10406"

EVENT_KEYS = {
    "id", "date", "signedAt", "publishedAt", "norm", "note", "operation",
    "targetKey", "targetLabel", "url",
}
VERSION_KEYS = {
    "sequence", "kind", "text", "from", "to", "eventDate", "signedAt",
    "publishedAt", "effectiveFrom", "effectiveTo", "effectsFrom", "effectsTo",
    "eventId", "operation", "targetKey", "targetLabel", "normCausa", "note",
    "source", "confidence", "recoveryStatus", "verification", "evidenceUrl",
    "previousText", "nextText", "rationale",
}
RECOVERY = {
    "CONFIRMED_FULL", "CONFIRMED_PARTIAL", "EVENT_ONLY", "RECONSTRUCTED", "UNVERIFIED",
}
OPS = {
    "REDACAO", "INCLUSAO", "REVOGACAO_TOTAL", "REVOGACAO_PARCIAL",
    "REVOGACAO_PARAGRAFO", "REVOGACAO_INCISO", "REVOGACAO_ALINEA",
    "REVOGACAO_ITEM", "SUPRESSAO", "RENUMERACAO", "ALTERACAO_SEM_TEXTO", "OUTRO",
}


class IntegrityTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.timeline = json.loads(TIMELINE.read_text(encoding="utf-8"))
        cls.history = json.loads(HISTORY.read_text(encoding="utf-8"))
        cls.entries = cls.history["entries"]

    def events(self, uid, key, date_prefix=None, norm_fragment=None):
        events = self.timeline["norms"][uid]["articles"].get(key, [])
        if date_prefix:
            events = [e for e in events if (e.get("date") or "").startswith(date_prefix)]
        if norm_fragment:
            events = [e for e in events if norm_fragment in (e.get("norm") or "")]
        return events

    def test_timeline_contract_and_unique_ids(self):
        ids = set()
        for norm in self.timeline["norms"].values():
            for event in norm.get("events", []):
                self.assertEqual(set(event), EVENT_KEYS)
                self.assertIn(event["operation"], OPS)
                self.assertNotIn(event["id"], ids, "ID de evento duplicado")
                ids.add(event["id"])
                self.assertTrue(event["targetKey"])
                self.assertTrue(event["targetLabel"])

    def test_history_contract(self):
        for uid, entry in self.entries.items():
            self.assertEqual(uid, entry["articleUid"])
            self.assertEqual(
                [v["sequence"] for v in entry["versions"]],
                list(range(len(entry["versions"]))),
            )
            for version in entry["versions"]:
                self.assertTrue(VERSION_KEYS <= set(version))
                self.assertIn(version["recoveryStatus"], RECOVERY)
                self.assertEqual(
                    set(version["verification"]), {"source", "text", "association", "dates"}
                )
                if version["operation"]:
                    self.assertIn(version["operation"], OPS)

    def test_cp_art_110_paragraph_two_only(self):
        events = self.events(CP, "110", "2010", "12.234")
        revoked = [e for e in events if e["operation"].startswith("REVOGACAO")]
        self.assertEqual(len(revoked), 1)
        self.assertEqual(revoked[0]["targetLabel"], "Art. 110, § 2")
        self.assertEqual(revoked[0]["operation"], "REVOGACAO_PARAGRAFO")
        self.assertFalse(any(e["operation"] == "REVOGACAO_TOTAL" for e in events))

    def test_cp_art_150_paragraph_two_only(self):
        events = self.events(CP, "150", "2019", "13.869")
        self.assertEqual(len(events), 1)
        self.assertEqual(events[0]["targetLabel"], "Art. 150, § 2")
        self.assertEqual(events[0]["operation"], "REVOGACAO_PARAGRAFO")

    def test_cf_art_12_distinct_operations_not_deduplicated(self):
        events = self.events(CF, "12", "2023-10-03", "131")
        described = {(e["operation"], e["targetLabel"]) for e in events}
        required = {
            ("REDACAO", "Art. 12, § 4, Inciso 1"),
            ("REDACAO", "Art. 12, § 4, Inciso 2, apenas o Caput"),
            ("REVOGACAO_ALINEA", "Art. 12, § 4, Inciso 2, Alínea a"),
            ("REVOGACAO_ALINEA", "Art. 12, § 4, Inciso 2, Alínea b"),
            ("INCLUSAO", "Art. 12, § 5"),
        }
        self.assertTrue(required <= described)
        self.assertEqual(len({e["id"] for e in events}), len(events))

    def test_signature_publication_and_effect_are_separate(self):
        event = self.events(CP, "110", "2010", "12.234")[0]
        self.assertEqual(event["signedAt"], "2010-05-05")
        self.assertEqual(event["publishedAt"], "2010-05-06")
        self.assertIsNone(event.get("effectiveFrom"))

        entry = self.entries[f"{CC}#art-3"]
        original, altered = entry["versions"]
        self.assertEqual(original["signedAt"], None)
        self.assertEqual(altered["signedAt"], "2015-07-06")
        self.assertEqual(altered["publishedAt"], "2015-07-07")
        self.assertEqual(altered["effectiveFrom"], "2016-01-03")
        self.assertEqual(original["effectiveTo"], "2016-01-02")
        self.assertIn("vacatio", altered["rationale"].lower())

    def test_no_effective_date_without_evidence(self):
        for entry in self.entries.values():
            for version in entry["versions"]:
                if not version.get("effectiveFrom"):
                    continue
                rationale = (version.get("rationale") or "").lower()
                self.assertTrue(
                    "vigência" in rationale or "vacatio" in rationale,
                    f"vigência sem evidência: {entry['articleUid']}",
                )
                # A v1.6 exigia datas diferentes de assinatura/publicação. Na v1.7,
                # vigência imediata pode coincidir com a publicação — mas somente
                # com cláusula literal e basis CALCULATED_FROM_CLAUSE explícito.
                for campo in ("eventDate", "publishedAt"):
                    if version["effectiveFrom"] == version.get(campo):
                        self.assertEqual(
                            version.get("effectiveBasis"), "CALCULATED_FROM_CLAUSE",
                            f"data igual a {campo} sem cláusula: {entry['articleUid']}",
                        )
                        self.assertIn("cláusula", rationale)

    def test_event_only_has_no_text(self):
        for entry in self.entries.values():
            for version in entry["versions"]:
                if version["recoveryStatus"] == "EVENT_ONLY":
                    self.assertIsNone(version["text"])
                    self.assertIn("não localizada", version["verification"]["text"])

    def test_revocations_do_not_carry_revocation_clause_as_text(self):
        for entry in self.entries.values():
            for version in entry["versions"]:
                operation = version.get("operation") or ""
                if not (operation.startswith("REVOGACAO") or operation == "SUPRESSAO"):
                    continue
                text = (version.get("text") or "").strip().lower()
                self.assertFalse(text.startswith("revogada"))
                self.assertFalse(text.startswith("revogado"))

    def test_clausula_de_revogacao_nao_e_redacao(self):
        # Padrão independente do gerador: detecta cláusulas que revogam,
        # incluindo o prefixo de subdivisão usado pelo Normas.leg.br.
        clause = re.compile(
            r"^\s*(?:(?:Art\.?|§+|Inciso|Alínea|Alinea|Item|Parágrafo)\s*[\wº°.\-]*\s*)*"
            r"\(?\s*(?:revoga-se|revogam-se|revogar-se|revogados?|revogadas?|revogar|"
            r"revoga|fica(?:m)?\s+revogad[oa]s?)\b",
            re.I,
        )
        for uid, entry in self.entries.items():
            for version in entry["versions"]:
                source = version.get("source") or ""
                if "ato alterador" not in source:
                    continue
                text = version.get("text") or ""
                self.assertFalse(
                    clause.match(text),
                    f"cláusula de revogação como redação: {uid}#{version['sequence']}: {text[:100]}",
                )

        # Regressões apontadas pela auditoria independente.
        cf142 = self.entries[f"{CF}#art-142"]["versions"][2]
        cf153 = self.entries[f"{CF}#art-153"]["versions"][0]
        self.assertIsNone(cf142["text"])
        self.assertIsNone(cf153["text"])
        self.assertEqual(cf142["recoveryStatus"], "EVENT_ONLY")
        self.assertEqual(cf153["recoveryStatus"], "EVENT_ONLY")

    def test_current_text_is_not_altered_kind(self):
        for entry in self.entries.values():
            current = entry["current"]
            self.assertEqual(current["kind"] in ("CURRENT", "REVOKED"), True)
            self.assertEqual(current["recoveryStatus"], "CONFIRMED_FULL")


    def test_operacoes_granulares_preservadas(self):
        def find(uid, key, operation, norm_fragment):
            return [
                e for e in self.events(uid, key)
                if e["operation"] == operation and norm_fragment in (e["norm"] or "")
            ]

        inciso = find(CF, "166", "REVOGACAO_INCISO", "100")
        self.assertTrue(inciso)
        self.assertEqual(inciso[0]["targetLabel"], "Art. 166, § 14, Inciso 4")

        renumeracao = find(CF, "100", "RENUMERACAO", "37")
        self.assertTrue(renumeracao)
        self.assertEqual(renumeracao[0]["targetLabel"], "Art. 100, § 5")

        inclusao = find(CF, "100", "INCLUSAO", "37")
        self.assertTrue(inclusao)
        self.assertEqual(inclusao[0]["targetLabel"], "Art. 100, § 4")

        supressao = find(CF, "100", "SUPRESSAO", "62")
        self.assertTrue(supressao)
        self.assertEqual(supressao[0]["targetLabel"], "Art. 100, § 1-A")

    def test_duplas_operacoes_na_mesma_data_nao_sao_deduplicadas(self):
        events = [
            e for e in self.events(CF, "100", "2002-06-12", "37")
            if e["operation"] in ("INCLUSAO", "RENUMERACAO")
        ]
        self.assertGreaterEqual(len(events), 2)
        self.assertEqual(len({e["id"] for e in events}), len(events))
        described = {(e["operation"], e["targetLabel"]) for e in events}
        self.assertTrue(
            {
                ("INCLUSAO", "Art. 100, § 4"),
                ("RENUMERACAO", "Art. 100, § 5"),
            } <= described
        )

    def test_revogacao_total_exige_artigo_inteiro(self):
        events = self.events(CP, "214", "2009", "12.015")
        total = [e for e in events if e["operation"] == "REVOGACAO_TOTAL"]
        self.assertEqual(len(total), 1)
        self.assertEqual(total[0]["targetLabel"], "Art. 214")
        self.assertNotIn("§", total[0]["targetLabel"])

    def test_associacao_exige_norma_de_destino(self):
        pattern = re.compile(r"norma de destino (\d+)")
        for uid, entry in self.entries.items():
            expected = uid.split(";")[-1].split("#")[0]
            for version in entry["versions"]:
                if "ato alterador" not in (version.get("source") or ""):
                    continue
                if not version.get("text"):
                    continue
                association = version["verification"]["association"]
                match = pattern.search(association)
                self.assertIsNotNone(match, f"associação sem norma de destino: {uid}")
                self.assertEqual(
                    match.group(1), expected,
                    "redação associada a norma de destino diferente "
                    f"({match.group(1)} != {expected}) em {uid}#{version['sequence']}",
                )

    def test_alteracoes_sucessivas_sao_cronologicas(self):
        for uid, entry in self.entries.items():
            dates = [v["eventDate"] for v in entry["versions"] if v.get("eventDate")]
            self.assertEqual(dates, sorted(dates), f"eventos fora de ordem em {uid}")


if __name__ == "__main__":
    unittest.main()
