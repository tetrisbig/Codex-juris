package com.codex.juris

import com.codex.juris.data.HistorySchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testes puros do esquema v3/v4/v5 (sem Android/SQLite runtime). */
class HistorySchemaTest {

    @Test
    fun versaoDoBancoEhCinco() {
        assertEquals(5, HistorySchema.DB_VERSION)
    }

    @Test
    fun colunasnovasSaoTodasNullableViaAlter() {
        val statements = HistorySchema.alterStatements(HistorySchema.ARTICLE_HISTORY_BASE_COLUMNS)
        assertEquals(HistorySchema.ARTICLE_HISTORY_ADDED_COLUMNS.size, statements.size)
        assertTrue(statements.all { it.startsWith("ALTER TABLE article_history ADD COLUMN ") && it.endsWith(" TEXT") })
        assertTrue(HistorySchema.ARTICLE_HISTORY_ADDED_COLUMNS.all { it !in HistorySchema.ARTICLE_HISTORY_BASE_COLUMNS })
        assertEquals(
            HistorySchema.ARTICLE_HISTORY_COLUMNS.size,
            HistorySchema.ARTICLE_HISTORY_COLUMNS.toSet().size
        )
    }

    @Test
    fun migracaoNaoRepeteColunaExistente() {
        val existing = HistorySchema.ARTICLE_HISTORY_BASE_COLUMNS + listOf(
            "event_id", "signed_at", "target_key", "recovery_status"
        )
        val missing = HistorySchema.missingColumns(existing)
        assertEquals(
            listOf("event_date", "operation", "target_label", "verification", "evidence_url",
                "previous_text", "next_text", "rationale", "effects_from", "effects_to",
                "effective_basis"),
            missing
        )
        assertTrue(HistorySchema.missingColumns(HistorySchema.ARTICLE_HISTORY_COLUMNS).isEmpty())
        // Caixa diferente também é tratada como coluna existente.
        assertTrue(HistorySchema.missingColumns(listOf("EVENT_ID", "SIGNED_AT")).let {
            "event_id" !in it && "signed_at" !in it
        })
    }

    @Test
    fun tabelasV3TemChavesEstrangeirasEIdsEstaveis() {
        val tables = HistorySchema.V3_TABLES
        assertEquals(
            setOf(
                "legal_event", "event_target", "publication", "source_document",
                "validity_period", "verification_log"
            ),
            tables.keys
        )
        assertTrue(tables.values.all { "CREATE TABLE IF NOT EXISTS" in it })
        assertTrue(tables.getValue("legal_event").contains("event_id TEXT PRIMARY KEY"))
        assertTrue(tables.getValue("event_target").contains("REFERENCES legal_event(event_id)"))
        assertTrue(tables.getValue("publication").contains("REFERENCES legal_event(event_id)"))
        assertTrue(tables.getValue("verification_log").contains("REFERENCES legal_event(event_id)"))
        assertTrue(tables.getValue("legal_event").contains("REFERENCES source_document(id)"))
        assertTrue(tables.getValue("validity_period").contains("effects_from"))
        assertTrue(tables.getValue("verification_log").contains("source_reliability"))
        assertTrue(tables.getValue("verification_log").contains("date_reliability"))
        assertTrue(HistorySchema.CREATE_ARTICLE_HISTORY_V3.contains("effects_to TEXT"))
        assertTrue(HistorySchema.CREATE_ARTICLE_HISTORY_V4.contains("effective_basis TEXT"))
        assertTrue(HistorySchema.CREATE_ARTICLE_HISTORY_V4.contains("PRIMARY KEY(article_uid, sequence)"))
    }

    @Test
    fun indicesSaoIdempotentesENaoHaDropNoEsquema() {
        assertTrue(HistorySchema.V3_INDEXES.isNotEmpty())
        assertTrue(HistorySchema.V3_INDEXES.all { "CREATE " in it && "IF NOT EXISTS" in it })
        assertEquals(
            HistorySchema.V3_INDEXES.size,
            HistorySchema.V3_INDEXES.map { it.substringAfter("INDEX ").substringBefore(" ON") }.toSet().size
        )
        assertFalse(HistorySchema.V3_STATEMENTS.any { "DROP " in it.uppercase() })
        assertTrue(HistorySchema.V3_STATEMENTS.any { "UNIQUE INDEX" in it })
    }

    @Test
    fun tabelasV5DeProposicoesSomenteAdicionam() {
        val tabelas = HistorySchema.V5_TABLES
        assertEquals(
            setOf("proposition", "proposition_source", "proposition_target", "proposition_status_log"),
            tabelas.keys
        )
        assertTrue(tabelas.values.all { "CREATE TABLE IF NOT EXISTS" in it })
        assertFalse(HistorySchema.V5_STATEMENTS.any { "DROP " in it.uppercase() })
        assertFalse(HistorySchema.V5_STATEMENTS.any { "ALTER " in it.uppercase() })
        assertTrue(tabelas.getValue("proposition").contains("situacao_tramitacao TEXT NOT NULL"))
        assertTrue(tabelas.getValue("proposition_target").contains("REFERENCES norm(uid)"))
        assertTrue(tabelas.getValue("proposition_target").contains("evidence TEXT NOT NULL"))
        assertTrue(tabelas.getValue("proposition_status_log").contains("detected_at TEXT NOT NULL"))
        assertTrue(HistorySchema.V5_INDEXES.all { "CREATE INDEX IF NOT EXISTS" in it })
        assertEquals(
            HistorySchema.V5_INDEXES.size,
            HistorySchema.V5_INDEXES.map { it.substringAfter("INDEX ").substringBefore(" ON") }.toSet().size
        )
    }
}
