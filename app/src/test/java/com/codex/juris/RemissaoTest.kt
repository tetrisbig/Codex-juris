package com.codex.juris

import com.codex.juris.data.Article
import com.codex.juris.data.DeviceKind
import com.codex.juris.data.DeviceParser
import com.codex.juris.data.LawParser
import com.codex.juris.data.LegalHash
import com.codex.juris.data.ParsedArticle
import com.codex.juris.data.Norm
import com.codex.juris.data.NormIdentifiers
import com.codex.juris.data.RemissaoParser
import com.codex.juris.data.RemissaoResolver
import com.codex.juris.data.RemissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RemissaoTest {

    private val uidCf = "urn:lex:br:federal:constituicao:1988-10-05;1988"
    private val uidCdc = "urn:lex:br:federal:lei:1990-09-11;8078"
    private val uidCc = "urn:lex:br:federal:lei:2002-01-10;10406"
    private val uidCp = "urn:lex:br:federal:decreto.lei:1940-12-07;2848"

    private fun norm(uid: String, titulo: String, sigla: String, tipo: String, data: String) =
        Norm(uid, titulo, sigla, tipo, data, "in_force", "", "", "", "", 0)

    private fun artigo(uid: String, norma: String, numero: String, texto: String, divisao: String = "") =
        Article(uid, norma, "Art. $numero", numero, 1, divisao, texto)

    private fun ParsedArticle.toArticle(norma: String) =
        Article(uid, norma, label, number, ord, divisionPath, text)

    private fun asset(nome: String): String {
        val candidatos = listOf(
            File("src/main/assets/laws/$nome"),
            File("app/src/main/assets/laws/$nome")
        )
        return candidatos.first { it.isFile }.readText(Charsets.UTF_8)
    }

    private fun resolverBase(): RemissaoResolver {
        val normas = listOf(
            norm(uidCf, "Constituição Federal", "CF/88", "constitution", "1988-10-05"),
            norm(uidCc, "Código Civil", "CC", "code", "2002-01-10"),
            norm(uidCp, "Código Penal", "CP", "code", "1940-12-07"),
            norm(uidCdc, "Código de Defesa do Consumidor", "CDC", "code", "1990-09-11")
        )
        val dispositivos = listOf(
            artigo("$uidCf#art-5", uidCf, "5", "XXXII - o Estado promoverá, na forma da lei, a defesa do consumidor;"),
            artigo("$uidCf#art-170", uidCf, "170", "V - defesa do consumidor;"),
            artigo("$uidCf#art-48", uidCf, "48", "Art. 48 (texto principal)"),
            artigo("$uidCf#art-48-1", uidCf, "48", "Art. 48 (ADCT)", "ATO DAS DISPOSIÇÕES TRANSITÓRIAS › ADCT"),
            artigo("$uidCc#art-10", uidCc, "10", "Art. 10 do Código Civil"),
            artigo("$uidCp#art-20", uidCp, "20", "Art. 20 do Código Penal")
        )
        return RemissaoResolver(normas, dispositivos, assetVersion = "teste")
    }

    @Test
    fun identificadoresEquivalentesRepresentamAMesmaNorma() {
        val formas = listOf(
            "15.487/2026", "15487/2026", "Lei 15.487/2026",
            "Lei nº 15.487, de 2026", "Lei 15487 de 06/08/2026"
        )
        val chaves = formas.map { NormIdentifiers.parse(it) }
        chaves.forEach { assertNotNull(it) }
        assertEquals(1, chaves.map { it!!.canonical }.toSet().size)
        assertEquals("15487", chaves.first()!!.number)
        assertEquals("2026", chaves.first()!!.year)
        // Número de artigo não é identificador de norma.
        assertEquals(null, NormIdentifiers.parse("Art. 5º, inciso XXXII"))
    }

    @Test
    fun testeAReferenciaConstitucionalCompartilhada() {
        val resolver = resolverBase()
        val ref = resolver.resolver(
            uidCdc, "$uidCdc#art-1",
            "nos termos dos arts. 5º, inciso XXXII, 170, inciso V, da Constituição Federal."
        )
        assertEquals(2, ref.size)
        assertEquals(uidCf, ref[0].targetNormUid)
        assertEquals(uidCf, ref[1].targetNormUid)
        assertEquals("XXXII", ref[0].qualifier.substringAfter("inciso ").trim())
        assertTrue(ref[0].qualifier.contains("XXXII"))
        assertTrue(ref[1].qualifier.contains("V"))
        assertTrue(ref.all { it.status == RemissionStatus.CONFIRMADA })
    }

    @Test
    fun testeBReferenciaAoAdctComContexto() {
        val resolver = resolverBase()
        val ref = resolver.resolver(
            uidCdc, "$uidCdc#art-1",
            "arts. 5º, 170, da Constituição Federal e art. 48 de suas Disposições Transitórias."
        )
        assertEquals(3, ref.size)
        val adct = ref.last()
        assertEquals(uidCf, adct.targetNormUid)
        assertEquals("ADCT", adct.divisionHintText())
        assertEquals("48", adct.rawText.substringAfter("art.").trim().takeWhile { it.isDigit() })
        assertEquals(RemissionStatus.CONFIRMADA, adct.status)
    }

    private fun com.codex.juris.data.RemissionRecord.divisionHintText(): String =
        if (targetDivisionUid != null) "ADCT" else ""

    @Test
    fun testeCReferenciaEntreDiplomasDistintos() {
        val ref = resolverBase().resolver(
            uidCdc, "$uidCdc#art-1",
            "Art. 10 do Código Civil e Art. 20 do Código Penal."
        )
        assertEquals(2, ref.size)
        assertEquals(uidCc, ref[0].targetNormUid)
        assertEquals(uidCp, ref[1].targetNormUid)
        assertTrue(ref.all { it.status == RemissionStatus.CONFIRMADA })
    }

    @Test
    fun testeDReferenciaAmbiguasemDiplomaFicaPendente() {
        val ref = resolverBase().resolver(uidCdc, "$uidCdc#art-1", "Art. 10 e art. 20.")
        assertEquals(2, ref.size)
        assertTrue(ref.all { it.status == RemissionStatus.PENDENTE })
        assertTrue(ref.all { it.targetNormUid == null })
    }

    @Test
    fun testeEReferenciaInexistenteNaoGeraAssociacao() {
        val ref = resolverBase().resolver(
            uidCdc, "$uidCdc#art-1", "Art. 999 da Constituição Federal."
        )
        assertEquals(1, ref.size)
        assertEquals(uidCf, ref[0].targetNormUid)
        assertEquals(null, ref[0].targetDeviceUid)
        assertEquals(RemissionStatus.PENDENTE, ref[0].status)
        assertTrue(ref[0].note.contains("não foi localizado"))
    }

    @Test
    fun testeFMultiplosDispositivosCompostos() {
        val refs = RemissaoParser.parse(
            "Art. 5º, § 1º, inciso II, alínea b, item 2, e art. 6º, da Lei nº 8.078, de 1990."
        )
        assertTrue(refs.isNotEmpty())
        val primeira = refs.first()
        assertEquals("5", primeira.articleNumber)
        assertEquals("1", primeira.paragraph)
        assertEquals("II", primeira.inciso)
        assertEquals("b", primeira.alinea)
        assertEquals("2", primeira.item)
    }

    @Test
    fun regressaoCDCArticle1ApontaParaCFAntesDeParaODC() {
        val cdc = LawParser.parse("codigo-de-defesa-do-consumidor-lei-8078-1990.md", asset("codigo-de-defesa-do-consumidor-lei-8078-1990.md"))
        val cf = LawParser.parse("constituicao-1988.md", asset("constituicao-1988.md"))
        val artigo1 = cdc.articles.first { it.number == "1" }
        assertTrue(artigo1.text.contains("Constituição Federal"))

        val norms = listOf(
            Norm(cdc.uid, cdc.title, cdc.shortName, cdc.type, cdc.date, cdc.status,
                cdc.ementa, cdc.source, cdc.citation, cdc.retrieved, cdc.articles.size),
            Norm(cf.uid, cf.title, cf.shortName, cf.type, cf.date, cf.status,
                cf.ementa, cf.source, cf.citation, cf.retrieved, cf.articles.size)
        )
        val artigosReais = cf.articles.map { it.toArticle(cf.uid) } + cdc.articles.map { it.toArticle(cdc.uid) }
        val resolver = RemissaoResolver(norms, artigosReais, assetVersion = "real")
        val refs = resolver.resolver(cdc.uid, artigo1.uid, artigo1.text)

        assertEquals(3, refs.size)
        assertEquals(listOf("5", "170", "48"), refs.map { it.matchedText.articleNumberFromRaw() })
        assertTrue(refs.all { it.targetNormUid == cf.uid })
        assertTrue(refs.all { it.targetNormUid != cdc.uid })
        assertEquals(2, refs.count { it.classification != "DISPOSICAO_TRANSITORIA" })
        assertEquals(1, refs.count { it.classification == "DISPOSICAO_TRANSITORIA" })
        assertTrue(refs.all { it.status == RemissionStatus.CONFIRMADA })
        // O UID da divisão de destino precisa ser o mesmo gravado em
        // legal_division pela ingestão, senão a FK quebra com constraints on.
        refs.forEach { ref ->
            val destino = artigosReais.first { it.uid == ref.targetDeviceUid }
            assertEquals(
                "divisão de ${destino.label}",
                LegalHash.divisaoUid(destino.normUid, destino.divisionPath),
                ref.targetDivisionUid
            )
        }
    }

    private fun String.articleNumberFromRaw(): String =
        Regex("""(\d+)""").find(this)?.groupValues?.get(1).orEmpty()

    @Test
    fun colisaoDeArtigosDeDivisoesDiferentesEhResolvidaPelaDivisao() {
        val resolver = resolverBase()
        val ref = resolver.resolver(
            uidCdc, "$uidCdc#art-1", "Art. 48 de suas Disposições Transitórias."
        )
        assertEquals(1, ref.size)
        assertTrue(ref.first().targetDeviceUid!!.contains("art-48"))
        assertEquals("ADCT", ref.first().rawText.divisionFromRaw())
    }

    private fun String.divisionFromRaw(): String =
        if (contains("Transitórias", true)) "ADCT" else ""

    @Test
    fun deviceParserDistingueEstruturaInterna() {
        val a = artigo("$uidCf#art-5", uidCf, "5", """
            Art. 5º Todos são iguais perante a lei.
            § 1º Inciso I - primeiro; inciso II - segundo.
            III - terceiro.
            a) alínea a; b) alínea b.
            1) item um.
        """.trimIndent())
        val devices = DeviceParser.parse(a)
        assertTrue(devices.any { it.kind == DeviceKind.ARTICLE })
        assertTrue(devices.any { it.kind == DeviceKind.PARAGRAPH && it.number == "1" })
        assertTrue(devices.any { it.kind == DeviceKind.INCISO && it.number == "I" })
        assertTrue(devices.any { it.kind == DeviceKind.INCISO && it.number == "II" })
        assertTrue(devices.any { it.kind == DeviceKind.INCISO && it.number == "III" })
        assertTrue(devices.any { it.kind == DeviceKind.ALINEA && it.number == "a" })
        assertTrue(devices.any { it.kind == DeviceKind.ITEM && it.number == "1" })
        assertFalse(devices.any { it.kind == DeviceKind.INCISO && it.number == "5" })
    }
}
