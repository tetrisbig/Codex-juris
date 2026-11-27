package com.codex.juris

import com.codex.juris.data.LegalEvent
import com.codex.juris.data.OperationKind
import com.codex.juris.data.SenadoTimeline
import com.codex.juris.data.revocations
import com.codex.juris.data.withOperation
import com.codex.juris.data.withTargetKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SenadoTimelineTest {

    @Test
    fun numeroComPontosViraChaveDoSenado() {
        assertEquals("1228", SenadoTimeline.key("1.228"))
        assertEquals("10406", SenadoTimeline.key("10.406"))
    }

    @Test
    fun sufixoDeArtigoEhPreservado() {
        assertEquals("8-A", SenadoTimeline.key("8º-A"))
        assertEquals("48-A", SenadoTimeline.key(" 48-A "))
        assertEquals("1080-A", SenadoTimeline.key("1.080-A"))
    }

    @Test
    fun ordinalAvulsoEhRemovido() {
        assertEquals("5", SenadoTimeline.key("5°"))
        assertEquals("5", SenadoTimeline.key("Art. 5º"))
    }

    @Test
    fun subdivisaoNaoEntraNaChaveDoArtigo() {
        assertEquals("5", SenadoTimeline.key("Art. 5º, § 1º"))
        assertEquals("122", SenadoTimeline.key("Art. 122, inciso II"))
        assertEquals("5-A", SenadoTimeline.key("Art. 5º-A, parágrafo único"))
        assertEquals("48", SenadoTimeline.key("Art. 48, alínea b"))
        assertEquals("37", SenadoTimeline.key("Art. 37 item 4"))
    }

    @Test
    fun eventosSaoFiltradosPorOperacaoEAlvo() {
        val events = listOf(
            LegalEvent(date = "2024-01-01", norm = "Lei 1", operation = OperationKind.REDACAO, targetKey = "5"),
            LegalEvent(date = "2024-02-01", norm = "Lei 2", operation = OperationKind.REVOGACAO_PARAGRAFO, targetKey = "1"),
            LegalEvent(date = "2024-03-01", norm = "Lei 3", operation = OperationKind.REVOGACAO_TOTAL)
        )

        assertEquals(1, events.withOperation(OperationKind.REDACAO).size)
        assertEquals(2, events.revocations().size)
        assertEquals("Lei 2", events.withTargetKey("1").single().norm)
        assertEquals("Lei 2", SenadoTimeline.filterEvents(
            events, OperationKind.REVOGACAO_PARAGRAFO, "1"
        ).single().norm)
    }

    @Test
    fun idAntigoEhDeterministicoQuandoAssetNaoTemId() {
        val event = LegalEvent(date = "2024-01-01", norm = "Lei 1", note = "nota", url = "https://x")
        val equal = LegalEvent(date = "2024-01-01", norm = "Lei 1", note = "nota", url = "https://x")

        assertEquals(event.stableId, equal.stableId)
        assertTrue(event.stableId.contains("Lei 1"))
        assertEquals("explicito", LegalEvent(id = "explicito").stableId)
    }
}
