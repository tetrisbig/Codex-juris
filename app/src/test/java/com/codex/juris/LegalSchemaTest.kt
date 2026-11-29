package com.codex.juris

import com.codex.juris.data.Article
import com.codex.juris.data.DeviceKind
import com.codex.juris.data.DeviceParser
import com.codex.juris.data.LegalHash
import com.codex.juris.data.LegalSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Migração v8: somente criação idempotente, sem DROP e sem reescrita legada. */
class LegalSchemaTest {

    @Test
    fun migracaoV8EhAddOnlyEIdempotente() {
        assertEquals(8, LegalSchema.VERSION)
        assertTrue(LegalSchema.STATEMENTS.isNotEmpty())
        LegalSchema.STATEMENTS.forEach { sql ->
            assertTrue(sql, sql.startsWith("CREATE TABLE IF NOT EXISTS ") ||
                sql.startsWith("CREATE VIRTUAL TABLE IF NOT EXISTS ") ||
                sql.startsWith("CREATE INDEX IF NOT EXISTS "))
            assertFalse(sql, sql.contains("DROP ", true))
            assertFalse(sql, sql.contains("ALTER TABLE", true))
        }
    }

    @Test
    fun relacoesConsultaveisEstaoForaDeJson() {
        listOf(
            "legal_norm", "legal_norm_identifier", "legal_division", "legal_device",
            "legal_device_version", "legal_amendment", "legal_amendment_target",
            "legal_remission", "legal_tag", "legal_device_tag", "legal_source",
            "legal_ingest_state", "legal_fts"
        ).forEach { tabela -> assertTrue("tabela $tabela", LegalSchema.TABLES.containsKey(tabela)) }

        val fts = LegalSchema.TABLES.getValue("legal_fts")
        assertTrue(fts, fts.contains("fts4(", true))
        assertTrue(fts, fts.contains("tokenize=unicode61"))
        assertTrue(fts, fts.contains("device_uid"))

        val indice = LegalSchema.INDEXES.joinToString("\n")
        listOf(
            "legal_norm_identifier(kind, value)", "legal_device(norm_uid, kind, ord)",
            "legal_amendment(altering_norm_uid", "legal_amendment_target(device_uid)",
            "legal_remission(source_norm_uid", "legal_remission(target_norm_uid"
        ).forEach { assertTrue("índice $it", indice.contains(it)) }
    }

    @Test
    fun grandesVolumesGeramIdentidadesDeterministicas() {
        val inicio = System.nanoTime()
        val uids = HashSet<String>()
        repeat(2_000) { indice ->
            val artigo = Article(
                uid = "lei#$indice#art-${indice + 1}",
                normUid = "lei",
                label = "Art. ${indice + 1}º",
                number = (indice + 1).toString(),
                ord = indice,
                divisionPath = "LIVRO I › TÍTULO I",
                text = "Art. ${indice + 1}º O consumidor tem direito à informação. " +
                    "\n§ 1º A informação deve ser clara." +
                    "\nI - pelo fabricante;" +
                    "\nII - pelo comerciante."
            )
            val dispositivos = DeviceParser.parse(artigo)
            assertTrue(dispositivos.size >= 4)
            assertTrue(dispositivos.any { it.kind == DeviceKind.ARTICLE })
            assertTrue(dispositivos.any { it.kind == DeviceKind.PARAGRAPH })
            assertTrue(dispositivos.any { it.kind == DeviceKind.INCISO })
            dispositivos.forEach { dispositivo ->
                val uid = DeviceParser.uid(artigo.uid, dispositivo)
                assertTrue(uid, uids.add(uid))
                assertEquals(uid, DeviceParser.uid(artigo.uid, dispositivo))
                assertEquals(64, LegalHash.sha256(uid).length)
            }
        }
        assertEquals(2_000 * 4, uids.size)
        val segundos = (System.nanoTime() - inicio) / 1_000_000_000.0
        assertTrue("parse levou ${segundos}s", segundos < 20.0)
    }
}
