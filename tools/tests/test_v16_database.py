"""Integridade real do SQLite 1.6, executando o SQL do próprio LawDatabase.kt."""
import json
import re
import sqlite3
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
import fetch_redacoes as fr  # noqa: E402
import fetch_senado_timeline as st  # noqa: E402

DB_SOURCE = (ROOT / "app/src/main/java/com/codex/juris/data/LawDatabase.kt").read_text()


def sql_blocks():
    blocks = []
    for block in re.findall(r'"""(.*?)"""', DB_SOURCE, re.S):
        sql = block.strip()
        if re.match(r"CREATE\s+(VIRTUAL\s+)?TABLE", sql, re.I):
            blocks.append(sql)
    return blocks


def create_sql(name):
    for sql in sql_blocks():
        if re.search(rf"CREATE\s+TABLE\s+(?:IF NOT EXISTS\s+)?{name}\s*\(", sql, re.I):
            return sql
    raise AssertionError(f"CREATE TABLE {name} não encontrado no LawDatabase.kt")


class DatabaseTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.execute("PRAGMA foreign_keys=ON")

    def tearDown(self):
        self.db.close()

    def test_migracao_v1_para_v3_preserva_dados_sem_drop(self):
        base = [
            "article_uid", "sequence", "kind", "text", "effective_from", "effective_to",
            "norm_causa", "note", "source", "confidence", "published_at",
        ]
        self.db.execute("CREATE TABLE article_history(" +
                        ",".join(f"{c} TEXT" for c in base) + ")")
        self.db.execute("INSERT INTO article_history VALUES(" + ",".join("?" * len(base)) + ")",
                        ("urn:teste#art-1", 0, "CURRENT", "texto v1", None, None,
                         None, "nota v1", "origem v1", "oficial", None))
        added = re.search(
            r"ARTICLE_HISTORY_ADDED_COLUMNS: List<String> = listOf\((.*?)\)",
            DB_SOURCE, re.S,
        ).group(1)
        added = re.findall(r'"([a-z_]+)"', added)
        self.assertEqual(len(added), 15)
        self.assertIn("effective_basis", added)
        for column in added:
            self.db.execute(f"ALTER TABLE article_history ADD COLUMN {column} TEXT")
        self.assertNotIn("DROP ", DB_SOURCE.upper())
        row = self.db.execute("SELECT text, note, source, event_id FROM article_history").fetchone()
        self.assertEqual(row, ("texto v1", "nota v1", "origem v1", None))
        self.assertEqual(
            {r[1] for r in self.db.execute("PRAGMA table_info(article_history)")},
            set(base + added),
        )

    def test_reingestao_idempotente_e_preservacao_de_dados_locais(self):
        for name in ("article", "note", "bookmark", "reading_state"):
            self.db.execute(create_sql(name))
        article = ("urn:teste#art-1", "urn:teste", "Art. 1º", "1", 0, "", "texto")
        self.db.execute("INSERT INTO article VALUES(?,?,?,?,?,?,?)", article)
        self.db.execute("INSERT INTO note(article_uid,body,color,created_at,updated_at) "
                        "VALUES(?,?,?,?,?)", (article[0], "anotação", "bronze", 1, 1))
        self.db.execute("INSERT INTO bookmark VALUES(?,?)", (article[0], 1))
        self.db.execute("INSERT INTO reading_state VALUES(?,?,?)", ("urn:teste", article[0], 1))

        # Reingestão idêntica não duplica nada.
        for _ in range(3):
            self.db.execute("INSERT OR REPLACE INTO article VALUES(?,?,?,?,?,?,?)", article)
        self.assertEqual(self.db.execute("SELECT count(*) FROM article").fetchone()[0], 1)

        # Artigo removido do manifesto não apaga anotação, favorito nem progresso.
        self.db.execute("DELETE FROM article WHERE uid=?", (article[0],))
        self.assertEqual(self.db.execute("SELECT count(*) FROM article").fetchone()[0], 0)
        self.assertEqual(self.db.execute("SELECT body FROM note").fetchone()[0], "anotação")
        self.assertEqual(self.db.execute("SELECT count(*) FROM bookmark").fetchone()[0], 1)
        self.assertEqual(self.db.execute("SELECT article_uid FROM reading_state").fetchone()[0],
                         article[0])

    def test_vigencia_parcial_e_registrada_com_fundamento(self):
        self.db.execute(create_sql("validity_period"))
        self.db.execute(
            "INSERT INTO validity_period VALUES(?,?,?,?,?,?,?,?)",
            ("urn:teste#art-1#0", "urn:teste#art-1", 0, None, None,
             "2016-01-03", None, "vacatio confirmada pela Lei 13.146/2015"),
        )
        row = self.db.execute(
            "SELECT effective_from, effects_from, basis FROM validity_period").fetchone()
        self.assertIsNone(row[0])
        self.assertEqual(row[1], "2016-01-03")
        self.assertIn("Lei 13.146/2015", row[2])

    def test_article_version_fica_separado_do_historico_legal(self):
        self.db.execute(create_sql("article_version"))
        self.db.execute(create_sql("article_history"))
        self.db.execute(
            "INSERT INTO article_version(article_uid,text,hash,captured_at) "
            "VALUES(?,?,?,?)", ("urn:teste#art-1", "captura local", "abc123", 1))
        self.db.execute(
            "INSERT INTO article_history(article_uid,sequence,kind,text) "
            "VALUES(?,?,?,?)", ("urn:teste#art-1", 0, "CURRENT", "redação oficial"))
        self.assertEqual(self.db.execute("SELECT count(*) FROM article_version").fetchone()[0], 1)
        self.assertEqual(self.db.execute("SELECT text FROM article_history").fetchone()[0],
                         "redação oficial")

    def test_recuperacao_nao_tem_limite_de_45_atos(self):
        history = json.loads(
            (ROOT / "app/src/main/assets/lawversions/history.json").read_text())
        recovery = history["recovery"]
        self.assertGreater(recovery["actsTotal"], 45)
        self.assertGreater(recovery["recovered"], 85)
        self.assertEqual(recovery["normMismatch"], 0)

    def test_classificacao_granular_de_revogacao(self):
        cases = [
            ("Art. 12, § 4, Inciso 2, Alínea b", "Revogação de parte do texto",
             "REVOGACAO_ALINEA"),
            ("Art. 166, § 14, Inciso 4", "Revogação de parte do texto",
             "REVOGACAO_INCISO"),
            ("Art. 100, § 1-A", "Revogação de parte do texto", "REVOGACAO_PARAGRAFO"),
            ("Art. 5º, Inciso X, Item 2", "Revogação de parte do texto", "REVOGACAO_ITEM"),
            ("Art. 214", "Revogação", "REVOGACAO_TOTAL"),
        ]
        for label, note, expected in cases:
            self.assertEqual(st.operation(note, label), expected, label)


if __name__ == "__main__":
    unittest.main()
