package com.codex.juris

import com.codex.juris.data.EffectiveBasis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fase D: a tela nunca pode mostrar cálculo como confirmação, nem `UNKNOWN` como data segura. */
class EffectiveBasisTest {
    @Test
    fun distingue_confirmado_calculado_e_desconhecido() {
        assertEquals(
            "confirmada (dispositivo citado)",
            EffectiveBasis.descricao("2016-01-03", "CONFIRMED_BY_DEVICE")
        )
        assertEquals(
            "calculada (cláusula do ato)",
            EffectiveBasis.descricao("2016-01-03", EffectiveBasis.CALCULATED_FROM_CLAUSE)
        )
        assertEquals(
            "calculada (LINDB art. 1º)",
            EffectiveBasis.descricao("2016-01-03", EffectiveBasis.CALCULATED_FROM_LINDB_45)
        )
        assertEquals(
            "desconhecida (sem base documental)",
            EffectiveBasis.descricao("2016-01-03", EffectiveBasis.UNKNOWN)
        )
        // Base v1.6 sem o campo: data presente não autoriza dizer "confirmada".
        assertEquals(
            "desconhecida (sem base documental)",
            EffectiveBasis.descricao("2016-01-03", null)
        )
        assertEquals(
            "não informada (sem base documental)",
            EffectiveBasis.descricao(null, EffectiveBasis.UNKNOWN)
        )
    }

    @Test
    fun so_calculo_e_classificado_como_calculo() {
        assertTrue(EffectiveBasis.eCalculada(EffectiveBasis.CALCULATED_FROM_CLAUSE))
        assertTrue(EffectiveBasis.eCalculada(EffectiveBasis.CALCULATED_FROM_LINDB_45))
        assertFalse(EffectiveBasis.eCalculada(EffectiveBasis.UNKNOWN))
        assertFalse(EffectiveBasis.eCalculada("CONFIRMED_BY_DEVICE"))
        assertFalse(EffectiveBasis.eCalculada(null))
    }

    @Test
    fun ausencia_ou_unknown_nunca_e_confirmada() {
        assertTrue(EffectiveBasis.eConfirmada("CONFIRMED_BY_DEVICE"))
        assertFalse(EffectiveBasis.eConfirmada(null))
        assertFalse(EffectiveBasis.eConfirmada(""))
        assertFalse(EffectiveBasis.eConfirmada(EffectiveBasis.UNKNOWN))
        assertFalse(EffectiveBasis.eConfirmada(EffectiveBasis.CALCULATED_FROM_CLAUSE))
        assertFalse(EffectiveBasis.eConfirmada(EffectiveBasis.CALCULATED_FROM_LINDB_45))
    }
}
