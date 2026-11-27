package com.codex.juris

import com.codex.juris.data.LawParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LawParserTest {

    private fun parse(name: String): com.codex.juris.data.ParsedNorm =
        LawParser.parse(name, File("src/main/assets/laws/$name").readText())

    @Test
    fun codigoCivilEmFormatoInline() {
        val cc = parse("codigo-civil-lei-10406-2002.md")

        assertEquals("CC", cc.shortName)
        assertTrue("esperado mais de 2000 artigos, veio ${cc.articles.size}", cc.articles.size > 2000)

        val art927 = cc.articles.first { it.number == "927" }
        assertEquals("Art. 927", art927.label)
        assertTrue(art927.text.contains("ato ilícito"))
        assertTrue(art927.text.contains("independentemente de culpa"))

        val art1228 = cc.articles.first { it.number == "1.228" }
        assertTrue(art1228.text.contains("faculdade de usar, gozar e dispor da coisa"))
        assertTrue(art1228.text.contains("§ 1º"))
    }

    @Test
    fun constituicaoEmFormatoHeading() {
        val cf = parse("constituicao-1988.md")

        assertEquals("CF/88", cf.shortName)
        assertTrue(cf.articles.size > 200)

        val art5 = cf.articles.first { it.number == "5" }
        assertTrue(art5.text.contains("todos são iguais perante a lei", ignoreCase = true))
        assertTrue(art5.text.contains("invioláveis"))
    }

    @Test
    fun manifestoDinamicoETodaNormaTemIntegridade() {
        // Nenhuma contagem fixa de normas: o manifesto é o próprio diretório
        // de assets, validado dinamicamente (Fase 9 da especificação 1.6).
        val dir = File("src/main/assets/laws")
        val files = dir.listFiles { file -> file.name.endsWith(".md") }.orEmpty()
        assertTrue("nenhum arquivo de norma encontrado", files.isNotEmpty())

        val urns = mutableSetOf<String>()
        files.forEach { file ->
            val raw = file.readText()
            assertTrue("${file.name}: sem frontmatter", raw.startsWith("---"))
            listOf("title:", "type:", "date:", "status:", "source:").forEach { field ->
                assertTrue("${file.name}: frontmatter sem $field", raw.contains(field))
            }

            val norm = LawParser.parse(file.name, raw)
            assertTrue("${file.name}: uid inválido", norm.uid.startsWith("urn:lex:"))
            assertTrue("${file.name}: UID duplicado", urns.add(norm.uid))
            assertTrue("${file.name}: nenhum artigo", norm.articles.isNotEmpty())
            assertTrue("${file.name}: artigo sem texto", norm.articles.none { it.text.isBlank() })
            assertTrue("${file.name}: rótulo inválido", norm.articles.all { it.label.startsWith("Art.") })
            assertTrue("${file.name}: numeração vazia", norm.articles.all { it.number.isNotBlank() })
        }
    }

    @Test
    fun numeracaoNormalizadaParaSaltoDeArtigo() {
        val cc = parse("codigo-civil-lei-10406-2002.md")
        val numbers = cc.articles.map { it.number }.toSet()

        assertTrue(numbers.contains("1"))
        assertTrue(numbers.contains("927"))
        assertTrue(numbers.contains("2.046"))
    }

    @Test
    fun textoVazadoNoNegritoEntraNoArtigo() {
        val cf = parse("constituicao-1988.md")
        val art27 = cf.articles.first { it.number == "27" }
        assertTrue(art27.text.startsWith("O número de Deputados"))

        val cdc = parse("codigo-de-defesa-do-consumidor-lei-8078-1990.md")
        val art10 = cdc.articles.first { it.number == "10" }
        assertTrue(art10.text.startsWith("O fornecedor não poderá colocar"))

        val cc = parse("codigo-civil-lei-10406-2002.md")
        val art928 = cc.articles.first { it.number == "928" }
        assertTrue(art928.text.startsWith("O incapaz responde"))
    }

    @Test
    fun artigoComSufixoDeLetra() {
        val eca = parse("estatuto-da-crianca-e-do-adolescente-lei-8069-1990.md")
        val art = eca.articles.first { it.number == "8-A" }

        assertEquals("Art. 8º-A", art.label)
        assertTrue(art.text.contains("Semana Nacional de Prevenção da Gravidez"))
    }
}
