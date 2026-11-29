package com.codex.juris

import com.codex.juris.data.FtsQuery
import com.codex.juris.ui.diffWords
import com.codex.juris.ui.DiffKind
import com.codex.juris.ui.normalizeArticleNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FtsQueryTest {

    @Test
    fun termosSoltosUsamPrefixo() {
        assertEquals("dano* moral*", FtsQuery.build("dano moral", exact = false))
        assertEquals("usucapi*", FtsQuery.build("usucapi", exact = false))
    }

    @Test
    fun expressaoEntreAspasEhPreservada() {
        assertEquals("\"dano moral\"", FtsQuery.build("\"dano moral\"", exact = false))
        assertEquals("\"dano moral\"", FtsQuery.build("dano moral", exact = true))
    }

    @Test
    fun operadoresEmPortugues() {
        assertEquals("prescrição* OR decadência*", FtsQuery.build("prescrição OU decadência", exact = false))
        assertEquals("dano* AND moral*", FtsQuery.build("dano E moral", exact = false))
    }

    @Test
    fun operadorSobrandoEhRemovido() {
        assertEquals("dano*", FtsQuery.build("E dano", exact = false))
        assertEquals("dano*", FtsQuery.build("dano E", exact = false))
        assertEquals("dano*", FtsQuery.build("dano OU", exact = false))
    }

    @Test
    fun entradaSemLetrasOuNumerosRetornaNulo() {
        assertNull(FtsQuery.build("!!!", exact = false))
        assertNull(FtsQuery.build("   ", exact = true))
    }

    @Test
    fun acentosSobrevivemAoSanitize() {
        assertEquals("ação*", FtsQuery.build("ação", exact = false))
    }

    @Test
    fun numeroComAnoEHComoArtigoEhNormalizado() {
        assertEquals("927", FtsQuery.numeroDaConsulta("art. 927"))
        assertEquals("927", FtsQuery.numeroDaConsulta("Art. 927"))
        assertEquals("5", FtsQuery.numeroDaConsulta("5º"))
        assertEquals("1.228", FtsQuery.numeroDaConsulta("Art. 1.228."))
        assertEquals("8-A", FtsQuery.numeroDaConsulta("Art. 8º-A"))
    }

    @Test
    fun numeroDeLeiComAnoEComDoDeEComNroDoisNormalizados() {
        assertEquals("15.487", FtsQuery.numeroDaConsulta("15.487/2026"))
        assertEquals("15.487", FtsQuery.numeroDaConsulta("15.487, de 2026"))
        assertEquals("15.487", FtsQuery.numeroDaConsulta("Lei nº 15.487, de 2026"))
        assertEquals("10.406", FtsQuery.numeroDaConsulta("Lei nº 10.406, de 10 de janeiro de 2002"))
    }

    @Test
    fun consultaExataFicaNoFullText() {
        assertNull(FtsQuery.numeroDaConsulta("\"dano moral\"", exact = true))
        assertNull(FtsQuery.numeroDaConsulta("15.487/2026", exact = true))
    }

    @Test
    fun numeroComAnoTemFallbackDeTermosSoltosQuandoExatoFalha() {
        // "15.487/2026" é citado no texto como "Lei nº 15.487, de 2026": a frase
        // exata não casa (token "de" no meio), mas os termos soltos casam.
        assertEquals("\"15 487 2026\"", FtsQuery.build("15.487/2026", exact = true))
        val solto = FtsQuery.build("15.487/2026", exact = false)
        assertNotNull(solto)
        assertTrue(solto!!.contains("15 487"))
        assertTrue(solto.contains("2026"))
        assertFalse(solto.startsWith("\""))
    }
}

class ArticleNumberTest {

    @Test
    fun normalizaEntradasDoUsuario() {
        assertEquals("927", normalizeArticleNumber("Art. 927"))
        assertEquals("927", normalizeArticleNumber("art 927."))
        assertEquals("5", normalizeArticleNumber("5º"))
        assertEquals("1.228", normalizeArticleNumber("Art. 1.228."))
        assertEquals("8-A", normalizeArticleNumber("Art. 8º-A"))
    }
}

class DiffTest {

    @Test
    fun palavraAdicionadaEhMarcada() {
        val tokens = diffWords("prazo de cinco anos", "prazo de dez anos")
        val added = tokens.filter { it.kind == DiffKind.ADDED }.joinToString(" ") { it.text }
        val removed = tokens.filter { it.kind == DiffKind.REMOVED }.joinToString(" ") { it.text }

        assertTrue(added.contains("dez"))
        assertTrue(removed.contains("cinco"))
        assertEquals("prazo de", tokens.first { it.kind == DiffKind.SAME }.text)
    }

    @Test
    fun textosIguaisNaoTemAlteracao() {
        val tokens = diffWords("texto igual", "texto igual")
        assertTrue(tokens.all { it.kind == DiffKind.SAME })
    }
}
