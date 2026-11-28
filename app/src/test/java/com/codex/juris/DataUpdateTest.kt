package com.codex.juris

import com.codex.juris.data.Prefs
import com.codex.juris.data.IngestState
import com.codex.juris.data.ResultadoIngestao
import com.codex.juris.data.update.DataUpdateCoordinator
import com.codex.juris.data.update.UpdateChecksum
import com.codex.juris.data.update.UpdateStatus
import com.codex.juris.data.update.UpdateTransport
import com.codex.juris.data.update.UpdateValidator
import com.codex.juris.data.update.UpdateVersions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Fase G: manifest, hashes e rollback — sem rede e sem Android runtime. */
class DataUpdateTest {

    @get:Rule
    val temporario = TemporaryFolder()

    private class TransporteFalso(
        private val respostas: Map<String, ByteArray?>,
    ) : UpdateTransport {
        val chamadas = mutableListOf<String>()
        override fun buscar(url: String): ByteArray? {
            chamadas += url
            return respostas[url]
        }
    }

    private fun manifest(conteudo: String, versao: String = "1.7.0-20261128T010101Z"): String = """
        {"data_version":"$versao","contract_version":2,"min_app_version":"1.7.0",
         "generated_at":"2026-11-28T01:01:01Z",
         "files":{"laws/lei.md":{"sha256":"${UpdateChecksum.sha256(conteudo.encodeToByteArray())}",
         "size":${conteudo.encodeToByteArray().size},"url":"assets/laws/lei.md"}}}
    """.trimIndent()

    @Test
    fun canal_padrao_de_atualizacao_e_https_do_dono() {
        assertTrue(Prefs.UPDATE_BASE_URL_PADRAO.startsWith("https://"))
        assertEquals("https://tetrisbig.github.io/Codex-juris/", Prefs.UPDATE_BASE_URL_PADRAO)
    }

    @Test
    fun versao_monotonica_e_invalida() {
        assertTrue(UpdateVersions.valida("1.7.0-20261127T190503Z.2"))
        assertFalse(UpdateVersions.valida("2026-11-27"))
        assertEquals(1, UpdateVersions.comparar("1.7.0-20261128T000000Z", "1.7.0-20261127T235959Z"))
        assertEquals(0, UpdateVersions.comparar("1.7.0-20261127T190503Z.2", "1.7.0-20261127T190503Z.2"))
        assertEquals(-1, UpdateVersions.comparar("1.7.0-20261127T190503Z.1", "1.7.0-20261127T190503Z.2"))
    }

    @Test
    fun manifest_parse_valida_conteudo() {
        val conteudo = "Lei com acentuação çãõ"
        val lido = UpdateValidator.parse(manifest(conteudo))
        assertEquals("1.7.0-20261128T010101Z", lido.dataVersion)
        assertTrue(UpdateValidator.errosDeDownload(
            lido, mapOf("laws/lei.md" to conteudo.encodeToByteArray())).isEmpty())
        assertFalse(UpdateValidator.errosDeDownload(
            lido, mapOf("laws/lei.md" to "outro".encodeToByteArray())).isEmpty())
    }

    @Test
    fun manifest_rejeita_caminho_inseguro_e_campo_ausente() {
        val inseguro = """
            {"data_version":"1.7.0-20261128T010101Z","contract_version":2,
             "min_app_version":"1.7.0","files":{"../segredo.txt":
             {"sha256":"${"0".repeat(64)}","size":0,"url":"assets/../segredo.txt"}}}
        """.trimIndent()
        val lido = UpdateValidator.parse(inseguro)
        val erros = UpdateValidator.errosDeDownload(
            lido, mapOf("../segredo.txt" to ByteArray(0)))
        assertTrue(erros.any { it.contains("caminho inseguro") })
        val urlTrocada = inseguro.replace("assets/../segredo.txt", "assets/outro.txt")
        val errosUrl = UpdateValidator.errosDeDownload(
            UpdateValidator.parse(urlTrocada), mapOf("../segredo.txt" to ByteArray(0)))
        assertTrue(errosUrl.any { it.contains("url não corresponde") })
        val semMinApp = inseguro.replace("\"min_app_version\":\"1.7.0\",", "")
        assertFalse(runCatching { UpdateValidator.parse(semMinApp) }.isSuccess)
    }

    @Test
    fun aplicacao_atualiza_arquivos_e_registra_callback() = runBlocking {
        val dados = temporario.newFolder("dados")
        File(dados, "laws/lei.md").apply { parentFile?.mkdirs(); writeText("versão antiga") }
        val tmp = temporario.newFolder("tmp")
        val conteudo = "versão nova oficial"
        val transporte = TransporteFalso(mapOf(
            "https://base.local/update-manifest.json" to manifest(conteudo).encodeToByteArray(),
            "https://base.local/assets/laws/lei.md" to conteudo.encodeToByteArray(),
        ))
        var registrado: Pair<String, Int>? = null
        val versao = "1.7.0-20261128T010101Z"
        val coordenador = DataUpdateCoordinator(
            dados, tmp, "https://base.local/", { "1.7.0-20261127T000000Z" }, transporte,
            { v, nomes -> registrado = v to nomes.size; true },
        )
        val estado = coordenador.verificar()
        assertEquals(UpdateStatus.APLICADO, estado.status)
        assertEquals(versao, estado.version)
        assertEquals(conteudo, File(dados, "laws/lei.md").readText())
        assertEquals(versao to 1, registrado)
    }

    @Test
    fun download_corrompido_nao_substitui_base() = runBlocking {
        val dados = temporario.newFolder("dados")
        File(dados, "laws/lei.md").apply { parentFile?.mkdirs(); writeText("base original") }
        val transporte = TransporteFalso(mapOf(
            "https://base.local/update-manifest.json" to
                manifest("conteúdo esperado").encodeToByteArray(),
            "https://base.local/assets/laws/lei.md" to "corrompido".encodeToByteArray(),
        ))
        val coordenador = DataUpdateCoordinator(
            dados, temporario.newFolder("tmp"), "https://base.local/", { "1.7.0-20261127T000000Z" },
            transporte,
        )
        val estado = coordenador.verificar()
        assertEquals(UpdateStatus.ERRO, estado.status)
        assertTrue(estado.mensagem.orEmpty().contains("sha256"))
        assertEquals("base original", File(dados, "laws/lei.md").readText())
    }

    @Test
    fun falha_na_reingestao_reverte_arquivos() = runBlocking {
        val dados = temporario.newFolder("dados-reingest")
        File(dados, "laws/lei.md").apply { parentFile?.mkdirs(); writeText("base original") }
        val conteudo = "versão nova"
        val transporte = TransporteFalso(mapOf(
            "https://base.local/update-manifest.json" to manifest(conteudo).encodeToByteArray(),
            "https://base.local/assets/laws/lei.md" to conteudo.encodeToByteArray(),
        ))
        val coordenador = DataUpdateCoordinator(
            dados, temporario.newFolder("tmp-reingest"), "https://base.local/",
            { "1.7.0-20261127T000000Z" }, transporte,
            { _, _ -> false },
        )
        val estado = coordenador.verificar()
        assertEquals(UpdateStatus.REVERTIDO, estado.status)
        assertEquals("base original", File(dados, "laws/lei.md").readText())
    }

    @Test
    fun canal_http_e_rejeitado_sem_requisicao() = runBlocking {
        val transporte = TransporteFalso(emptyMap())
        val coordenador = DataUpdateCoordinator(
            temporario.newFolder("dados-http"), temporario.newFolder("tmp-http"),
            "http://base.local/", { "1.7.0-20261127T000000Z" }, transporte,
        )
        assertEquals(UpdateStatus.ERRO, coordenador.verificar().status)
        assertTrue(transporte.chamadas.isEmpty())
    }

    @Test
    fun interrupção_restaura_backup_antes_de_continuar() = runBlocking {
        val dados = temporario.newFolder("dados2")
        File(dados, "laws/lei.md").apply { parentFile?.mkdirs(); writeText("corrompida pelo meio") }
        val tmp = temporario.newFolder("tmp2")
        File(tmp, "update").mkdirs()
        File(tmp, "update/em-andamento").writeText("1.7.0-20261128T010101Z")
        val backup = File(tmp, "update/1.7.0-20261128T010101Z.old/laws/lei.md")
        backup.parentFile?.mkdirs()
        backup.writeText("base íntegra do backup")
        val transporte = TransporteFalso(emptyMap())
        val coordenador = DataUpdateCoordinator(
            dados, tmp, "https://base.local/", { "1.7.0-20261127T000000Z" }, transporte,
        )
        assertEquals(UpdateStatus.SILENCIOSO, coordenador.verificar().status)
        assertEquals("base íntegra do backup", File(dados, "laws/lei.md").readText())
        assertFalse(File(tmp, "update/em-andamento").exists())
    }

    @Test
    fun sem_rede_e_sem_url_sao_silenciosos_e_ttl_respeitado() = runBlocking {
        val transporte = TransporteFalso(emptyMap())
        val coordenador = DataUpdateCoordinator(
            temporario.newFolder("dados3"), temporario.newFolder("tmp3"), "https://base.local/",
            { "1.7.0-20261127T000000Z" }, transporte,
        )
        assertEquals(UpdateStatus.SILENCIOSO, coordenador.verificar().status)
        assertEquals(1, transporte.chamadas.size) // manifest tentado uma vez
        transporte.chamadas.clear()
        val recente = coordenador.verificarAoAbrir(System.currentTimeMillis())
        assertEquals(UpdateStatus.SILENCIOSO, recente.status)
        assertTrue(transporte.chamadas.isEmpty()) // TTL respeitado
        val semUrl = DataUpdateCoordinator(
            temporario.newFolder("dados4"), temporario.newFolder("tmp4"), "",
            { "1.7.0-20261127T000000Z" }, transporte,
        )
        assertEquals(UpdateStatus.SILENCIOSO, semUrl.verificar().status)
        assertTrue(transporte.chamadas.isEmpty())
    }

    @Test
    fun erro_de_ingestao_gera_resultado_falha() {
        assertTrue(ResultadoIngestao.de(IngestState(error = "falha na leitura")).isFailure)
        assertTrue(ResultadoIngestao.de(IngestState(done = true)).isSuccess)
    }

    @Test
    fun backup_ausente_limpa_base_e_remove_marcador() = runBlocking {
        val dados = temporario.newFolder("dados-sem-backup")
        File(dados, "laws/lei.md").apply { parentFile?.mkdirs(); writeText("parcialmente sobrescrita") }
        val tmp = temporario.newFolder("tmp-sem-backup")
        File(tmp, "update").mkdirs()
        File(tmp, "update/em-andamento").writeText("1.7.0-20261128T010101Z")
        val transporte = TransporteFalso(emptyMap())
        val coordenador = DataUpdateCoordinator(
            dados, tmp, "https://base.local/", { "1.7.0-20261127T000000Z" }, transporte,
        )
        val estado = coordenador.verificar()
        assertEquals(UpdateStatus.ERRO, estado.status)
        assertTrue(estado.mensagem.orEmpty().contains("backup ausente"))
        assertFalse(File(dados, "laws/lei.md").exists())
        assertFalse(File(tmp, "update/em-andamento").exists())
        // Execução seguinte não fica bloqueada pelo marcador órfão.
        assertEquals(UpdateStatus.SILENCIOSO, coordenador.verificar().status)
    }

    private fun manifestDois(conteudoLei: String, conteudoTimeline: String): String {
        val hashLei = UpdateChecksum.sha256(conteudoLei.encodeToByteArray())
        val hashTimeline = UpdateChecksum.sha256(conteudoTimeline.encodeToByteArray())
        return """
            {"data_version":"1.7.0-20261128T010101Z","contract_version":2,
             "min_app_version":"1.7.0","generated_at":"2026-11-28T01:01:01Z",
             "files":{
               "laws/lei.md":{"sha256":"$hashLei","size":${conteudoLei.encodeToByteArray().size},"url":"assets/laws/lei.md"},
               "senado/timeline.json":{"sha256":"$hashTimeline","size":${conteudoTimeline.encodeToByteArray().size},"url":"assets/senado/timeline.json"}
             }}
        """.trimIndent()
    }

    @Test
    fun arquivo_local_identico_e_valido_sem_download() {
        val conteudo = "lei já presente no aparelho"
        val arquivo = temporario.newFile("lei-local.md").apply { writeText(conteudo) }
        val manifest = UpdateValidator.parse(manifest(conteudo))
        assertTrue(UpdateValidator.errosDeDownload(
            manifest, emptyMap(), mapOf("laws/lei.md" to arquivo)).isEmpty())
        arquivo.writeText("conteúdo diferente")
        assertFalse(UpdateValidator.errosDeDownload(
            manifest, emptyMap(), mapOf("laws/lei.md" to arquivo)).isEmpty())
    }

    @Test
    fun somente_timeline_muda_e_lei_nao_e_baixada() = runBlocking {
        val dados = temporario.newFolder("dados-timeline")
        val lei = "lei já idêntica"
        val timeline = "{\"eventos\":[1]}"
        File(dados, "laws/lei.md").apply { parentFile?.mkdirs(); writeText(lei) }
        val transporte = TransporteFalso(mapOf(
            "https://base.local/update-manifest.json" to
                manifestDois(lei, timeline).encodeToByteArray(),
            "https://base.local/assets/senado/timeline.json" to timeline.encodeToByteArray(),
        ))
        var recebidos: Set<String>? = null
        val coordenador = DataUpdateCoordinator(
            dados, temporario.newFolder("tmp-timeline"), "https://base.local/",
            { "1.7.0-20261127T000000Z" }, transporte,
            { _, nomes -> recebidos = nomes; true },
        )
        assertEquals(UpdateStatus.APLICADO, coordenador.verificar().status)
        assertEquals(setOf("senado/timeline.json"), recebidos)
        assertFalse(transporte.chamadas.any { it.contains("laws/lei.md") })
        assertEquals(timeline, File(dados, "senado/timeline.json").readText())
    }

    @Test
    fun primeira_abertura_usa_assets_embutidos_e_so_baixa_timeline() = runBlocking {
        val dados = temporario.newFolder("dados-primeira-abertura")
        val lei = "lei idêntica embutida no APK"
        val timeline = "{\"eventos\":[1]}"
        val transporte = TransporteFalso(mapOf(
            "https://base.local/update-manifest.json" to
                manifestDois(lei, timeline).encodeToByteArray(),
            "https://base.local/assets/senado/timeline.json" to timeline.encodeToByteArray(),
        ))
        var recebidos: Set<String>? = null
        val coordenador = DataUpdateCoordinator(
            dados, temporario.newFolder("tmp-primeira-abertura"), "https://base.local/",
            { "1.7.0-20261127T000000Z" }, transporte,
            { _, nomes -> recebidos = nomes; true },
            assetLocal = { nome ->
                if (nome == "laws/lei.md") lei.encodeToByteArray() else null
            },
        )
        assertEquals(UpdateStatus.APLICADO, coordenador.verificar().status)
        assertEquals(setOf("senado/timeline.json"), recebidos)
        assertFalse(transporte.chamadas.any { it.contains("laws/lei.md") })
        assertEquals(lei, File(dados, "laws/lei.md").readText())
        assertEquals(timeline, File(dados, "senado/timeline.json").readText())
    }

    @Test
    fun versao_nova_sem_arquivos_mudados_aplica_sem_baixar_assets() = runBlocking {
        val dados = temporario.newFolder("dados-sem-mudanca")
        val lei = "lei idêntica"
        val timeline = "{\"eventos\":[]}"
        File(dados, "laws/lei.md").apply { parentFile?.mkdirs(); writeText(lei) }
        File(dados, "senado/timeline.json").apply { parentFile?.mkdirs(); writeText(timeline) }
        val transporte = TransporteFalso(mapOf(
            "https://base.local/update-manifest.json" to
                manifestDois(lei, timeline).encodeToByteArray(),
        ))
        var recebidos: Set<String>? = null
        val coordenador = DataUpdateCoordinator(
            dados, temporario.newFolder("tmp-sem-mudanca"), "https://base.local/",
            { "1.7.0-20261127T000000Z" }, transporte,
            { _, nomes -> recebidos = nomes; true },
        )
        assertEquals(UpdateStatus.APLICADO, coordenador.verificar().status)
        assertTrue(recebidos.orEmpty().isEmpty())
        assertEquals(1, transporte.chamadas.size) // somente o manifesto
    }
}
