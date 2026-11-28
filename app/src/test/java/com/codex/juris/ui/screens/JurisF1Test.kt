package com.codex.juris.ui.screens

import com.codex.juris.data.JurisProcess
import com.codex.juris.data.JurisTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F1: superfície processual sem texto decisório e sem link para host não oficial. */
class JurisF1Test {

    private fun processo(checkedAt: String = "2026-11-28T14:20Z") = JurisProcess(
        refId = "ref-1",
        capaId = "capa-1",
        jurisRef = "ADI 5953",
        numeroProcesso = "0072518-69.2018.1.00.0000",
        tribunal = "STF",
        classe = "AÇÃO DIRETA DE INCONSTITUCIONALIDADE",
        orgaoJulgador = "Tribunal Pleno",
        relator = "MIN. EDSON FACHIN",
        redator = "",
        assuntos = emptyList(),
        movimentos = emptyList(),
        badge = "CURADO",
        source = "portal.stf.jus.br",
        evidenceUrl = "https://portal.stf.jus.br/processos/detalhe.asp?incidente=5481637",
        movementsUrl = "https://portal.stf.jus.br/processos/abaAndamentos.asp?incidente=5481637&imprimir=1",
        linkType = "stf-portal",
        checkedAt = checkedAt,
        targets = listOf(
            JurisTarget(
                refId = "ref-1",
                targetKey = "alvo-1",
                normUid = "urn:lex:br:federal:lei:2015-03-16;13105",
                articleUid = "urn:lex:br:federal:lei:2015-03-16;13105#art-144",
                articleNumber = "144",
                method = "CITACAO_LITERAL",
                evidence = "(Vide ADI 5953)",
                evidenceFile = "codigo-de-processo-civil-lei-13105-2015.md",
            )
        ),
    )

    @Test
    fun somenteHostsOficiaisComHttps() {
        assertNotNull(urlOficialF1(processo().evidenceUrl))
        assertNotNull(urlOficialF1("https://pje.trt2.jus.br/consultaprocessual/"))
        assertNull(urlOficialF1("http://portal.stf.jus.br/processos/detalhe.asp"))
        assertNull(urlOficialF1("https://example.com/stf"))
        assertNull(urlOficialF1("https://portal.stf.jus.br.evil.test/processos"))
        assertNull(urlOficialF1(""))
    }

    @Test
    fun avisoDeIdadeNaoInventaTimestamp() {
        assertTrue(processo().idadeHoras >= 0)
        assertEquals(0L, processo("timestamp-invalido").idadeHoras)
        assertTrue(processo("2026-11-28T14:20+00:00").idadeHoras >= 0)
    }

    @Test
    fun modeloNaoContemTextoDecisorioNemTese() {
        val proibidos = listOf("tese", "ementa", "decisao", "decision", "textoDecisorio")
        val campos = JurisProcess::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue(campos.none { campo -> proibidos.any { it.lowercase() in campo } })
        assertFalse(processo().targets.first().method == "INFERENCIA")
    }
}
