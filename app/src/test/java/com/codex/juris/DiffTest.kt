package com.codex.juris

import com.codex.juris.data.LawVersion
import com.codex.juris.data.RecoveryStatus
import com.codex.juris.data.VersionKind
import com.codex.juris.ui.DiffKind
import com.codex.juris.ui.MAX_DIFF_TOKENS
import com.codex.juris.ui.canCompareVersions
import com.codex.juris.ui.chronologicalPair
import com.codex.juris.ui.diffWords
import com.codex.juris.ui.diffWordsResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffEngineTest {

    private fun oldSide(tokens: List<com.codex.juris.ui.DiffToken>): String =
        tokens.filter { it.kind != DiffKind.ADDED }.joinToString("") { it.text }

    private fun newSide(tokens: List<com.codex.juris.ui.DiffToken>): String =
        tokens.filter { it.kind != DiffKind.REMOVED }.joinToString("") { it.text }

    private fun textOf(tokens: List<com.codex.juris.ui.DiffToken>, kind: DiffKind): String =
        tokens.filter { it.kind == kind }.joinToString("") { it.text }

    @Test
    fun adicaoDeParagrafoPreservaSimboloENumeracao() {
        val oldText = "Art. 5º caput."
        val newText = "Art. 5º caput. § 1º."
        val tokens = diffWords(oldText, newText)

        assertTrue(textOf(tokens, DiffKind.ADDED).contains("§ 1º."))
        assertFalse(tokens.any { it.kind == DiffKind.REMOVED })
        assertEquals(oldText, oldSide(tokens))
        assertEquals(newText, newSide(tokens))
    }

    @Test
    fun mudancaApenasDePontuacaoNaoApagaPalavras() {
        val oldText = "Art. 5º, caput."
        val newText = "Art. 5º. caput."
        val tokens = diffWords(oldText, newText)

        assertTrue(textOf(tokens, DiffKind.REMOVED).contains(","))
        assertTrue(textOf(tokens, DiffKind.ADDED).contains("."))
        assertTrue(textOf(tokens, DiffKind.SAME).contains("caput."))
        assertEquals(oldText, oldSide(tokens))
        assertEquals(newText, newSide(tokens))
    }

    @Test
    fun paragrafoRemovidoEAdicionadoPreservaQuebrasDeLinha() {
        val oldText = "Art. 1º. Caput.\n§ 1º. Revogado.\n§ 2º. Mantido."
        val newText = "Art. 1º. Caput.\n§ 2º. Mantido.\n§ 3º. Incluído."
        val tokens = diffWords(oldText, newText)

        assertTrue(textOf(tokens, DiffKind.REMOVED).contains("1º. Revogado."))
        assertTrue(textOf(tokens, DiffKind.ADDED).contains("3º. Incluído."))
        assertTrue(textOf(tokens, DiffKind.REMOVED).contains("\n"))
        assertTrue(textOf(tokens, DiffKind.ADDED).contains("\n"))
        assertEquals(oldText, oldSide(tokens))
        assertEquals(newText, newSide(tokens))
    }

    @Test
    fun mudancaDeNumeracaoRomanoNaoFicaComoTrocadeTextoIntegral() {
        val oldText = "Art. 9º\nI - primeira;\nII - segunda."
        val newText = "Art. 9º\nII - primeira;\nIII - segunda."
        val tokens = diffWords(oldText, newText)

        assertTrue(textOf(tokens, DiffKind.REMOVED).contains("\nI"))
        assertTrue(textOf(tokens, DiffKind.ADDED).contains("\nIII"))
        assertTrue(textOf(tokens, DiffKind.SAME).contains(" - primeira;"))
        assertEquals(oldText, oldSide(tokens))
        assertEquals(newText, newSide(tokens))
    }

    @Test
    fun textoLongoAcimaDoLimiteMarcaResultadoComoLimitadoSemTrocarTudo() {
        val words = List(MAX_DIFF_TOKENS / 2 + 1) { "palavra" }
        val oldText = words.joinToString(" ")
        val newText = words.dropLast(1).plus("alterada").joinToString(" ")

        val result = diffWordsResult(oldText, newText)

        assertTrue(result.limited)
        assertTrue(result.tokens.isNotEmpty())
        assertTrue(textOf(result.tokens, DiffKind.SAME).isNotBlank())
        assertEquals(oldText, oldSide(result.tokens))
        assertEquals(newText, newSide(result.tokens))
    }

    @Test
    fun chronologyPairSempreDevolveAnteriorESelecionada() {
        val v0 = LawVersion(sequence = 0, text = "a", source = "oficial")
        val v1 = LawVersion(sequence = 1, text = "b", source = "oficial")
        val v2 = LawVersion(sequence = 2, text = "c", source = "oficial")
        val history = listOf(v0, v1, v2)

        assertEquals(v0 to v1, chronologicalPair(history, 1))
        assertEquals(v1 to v2, chronologicalPair(history, 2))
        assertEquals(null to v0, chronologicalPair(history, 0))
        assertNull(chronologicalPair(emptyList(), 0).first)
    }

    @Test
    fun comparacaoSoEPermitidaComTextoConfirmadoNosDoisLados() {
        val confirmed = LawVersion(
            sequence = 0,
            kind = VersionKind.ORIGINAL,
            text = "Art. 1º",
            source = "https://planalto.gov.br/norma"
        )
        val inferred = LawVersion(
            sequence = 1,
            kind = VersionKind.ALTERED,
            text = "Art. 1º (inferida)",
            recoveryStatus = RecoveryStatus.RECONSTRUCTED
        )
        val current = LawVersion(sequence = 2, text = "Art. 1º", source = "compilado")

        assertTrue(canCompareVersions(confirmed, current))
        assertFalse(canCompareVersions(inferred, current))
        assertFalse(canCompareVersions(confirmed, inferred))
        assertFalse(canCompareVersions(null, current))
    }

    @Test
    fun diffNaoPerdeTokensEmSequenciasInterleaved() {
        val cases = listOf(
            "a b c d e f g h" to "a x c d y f g z",
            "um dois tres quatro cinco" to "um tres quatro cinco",
            "12345" to "54321",
            "a  b\n c" to "a b\n\n c"
        )
        cases.forEach { (oldText, newText) ->
            val tokens = diffWords(oldText, newText)
            assertEquals(oldText, oldSide(tokens))
            assertEquals(newText, newSide(tokens))
        }
    }

    @Test
    fun versaoIntermediariaNaoComparaComASeguinte() {
        val v0 = LawVersion(sequence = 0, text = "a", source = "oficial")
        val v1 = LawVersion(sequence = 1, text = "b", source = "oficial")
        val v2 = LawVersion(sequence = 2, text = "c", source = "oficial")
        val (older, newer) = chronologicalPair(listOf(v0, v1, v2), 1)

        assertSame(v0, older)
        assertSame(v1, newer)
        assertFalse(newer === v2)
    }
}
