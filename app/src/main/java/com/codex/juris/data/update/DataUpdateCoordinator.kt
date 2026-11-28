package com.codex.juris.data.update

import android.util.Log
import com.codex.juris.data.LawVersions
import com.codex.juris.data.SenadoTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

enum class UpdateStatus {
    SILENCIOSO, SEM_MUDANCA, APLICADO, REVERTIDO, ERRO
}

data class UpdateState(
    val status: UpdateStatus = UpdateStatus.SILENCIOSO,
    val version: String? = null,
    val arquivos: Int = 0,
    val mensagem: String? = null,
)

interface UpdateTransport {
    fun buscar(url: String): ByteArray?
}

/** Transporte padrão: apenas HTTPS, timeouts curtos, redirects permitidos até HTTPS. */
class HttpUpdateTransport : UpdateTransport {
    override fun buscar(url: String): ByteArray? {
        if (!url.startsWith("https://")) return null
        return try {
            val conexao = URL(url).openConnection() as HttpURLConnection
            conexao.connectTimeout = 8_000
            conexao.readTimeout = 8_000
            conexao.instanceFollowRedirects = true
            conexao.useCaches = false
            try {
                if (conexao.responseCode !in 200..299) null
                else if (conexao.url.protocol != "https") null
                else conexao.inputStream.use { it.readBytes() }
            } finally {
                conexao.disconnect()
            }
        } catch (e: Exception) {
            Log.d("DataUpdate", "falha de rede: ${e.javaClass.simpleName}")
            null
        }
    }
}

/**
 * G3: atualização de dados pós-entrega, sem reinstalação e sem tocar no banco na mão.
 * A raiz de dados é `filesDir/data`; os assets embutidos continuam como fábrica/rollback.
 */
class DataUpdateCoordinator(
    private val raizDados: File,
    private val raizTemporaria: File,
    private val baseUrl: String,
    private val versaoAtual: () -> String?,
    private val transporte: UpdateTransport = HttpUpdateTransport(),
    /** Retorna false se a reingestão falhou: os arquivos são restaurados.
     *  O conjunto recebido contém somente os arquivos que realmente mudaram. */
    private val aoAplicar: suspend (String, Set<String>) -> Boolean = { _, _ -> true },
    /** Assets embutidos no APK: na primeira abertura não há arquivos em filesDir. */
    private val assetLocal: (String) -> ByteArray? = { null },
) {
    companion object {
        private const val MIN_APP_VERSION = "1.7.0"
        private const val TTL_MS = 24L * 60 * 60 * 1000
    }

    suspend fun verificarAoAbrir(ultimaVerificacao: Long): UpdateState = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank() || System.currentTimeMillis() - ultimaVerificacao < TTL_MS) {
            UpdateState(UpdateStatus.SILENCIOSO)
        } else {
            verificar()
        }
    }

    suspend fun verificar(): UpdateState = withContext(Dispatchers.IO) {
        try {
            executar()
        } catch (e: Exception) {
            restaurarSeHouverBackup()
            UpdateState(UpdateStatus.ERRO, mensagem = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun resolver(caminho: String): String =
        baseUrl.trimEnd('/') + "/" + caminho.trimStart('/')

    private suspend fun executar(): UpdateState {
        if (baseUrl.isBlank()) {
            return UpdateState(UpdateStatus.SILENCIOSO, mensagem = "sem URL configurada")
        }
        if (!baseUrl.startsWith("https://")) {
            return UpdateState(UpdateStatus.ERRO, mensagem = "canal de atualização deve usar HTTPS")
        }
        val falhaRestauracao = restaurarSeHouverBackup()
        if (falhaRestauracao != null) {
            return UpdateState(UpdateStatus.ERRO, mensagem = falhaRestauracao)
        }

        val bruto = transporte.buscar(resolver("update-manifest.json"))
            ?: return UpdateState(UpdateStatus.SILENCIOSO, mensagem = "manifest indisponível")
        val manifest = try {
            UpdateValidator.parse(bruto.decodeToString())
        } catch (e: Exception) {
            return UpdateState(UpdateStatus.ERRO, mensagem = "manifest inválido: ${e.message}")
        }
        if (UpdateVersions.comparar(manifest.dataVersion, versaoAtual()) <= 0) {
            return UpdateState(UpdateStatus.SEM_MUDANCA, version = manifest.dataVersion)
        }
        if (manifest.minAppVersion != MIN_APP_VERSION) {
            return UpdateState(
                UpdateStatus.ERRO, version = manifest.dataVersion,
                mensagem = "versão mínima incompatível: ${manifest.minAppVersion}",
            )
        }

        // Arquivos já idênticos no aparelho não são transferidos nem reescritos.
        // Isto evita baixar ~32 MB e reprocessar o history.json de 21 MB quando
        // o job diário mudou apenas senado/timeline.json.
        val locais = manifest.files.keys.associateWith { File(raizDados, it) }
        val bytes = linkedMapOf<String, ByteArray>()
        val alterados = linkedSetOf<String>()
        for ((nome, arquivo) in manifest.files.toSortedMap()) {
            val esperadoHash = arquivo.sha256.lowercase()
            val local = locais.getValue(nome)
            if (local.isFile && local.length() == arquivo.size &&
                UpdateChecksum.sha256(local) == esperadoHash
            ) continue

            // Primeira abertura após instalar: o asset embutido é idêntico ao do
            // manifesto. Copiamos do APK para filesDir sem rede e sem reingestão.
            val embutido = assetLocal(nome)
            if (embutido != null && embutido.size.toLong() == arquivo.size &&
                UpdateChecksum.sha256(embutido) == esperadoHash
            ) {
                bytes[nome] = embutido
                continue
            }

            val conteudo = transporte.buscar(resolver(arquivo.url))
                ?: return UpdateState(UpdateStatus.ERRO, version = manifest.dataVersion,
                    mensagem = "download falhou: $nome")
            bytes[nome] = conteudo
            alterados += nome
        }
        val erros = UpdateValidator.errosDeDownload(manifest, bytes, locais)
        if (erros.isNotEmpty()) {
            return UpdateState(UpdateStatus.ERRO, version = manifest.dataVersion,
                mensagem = erros.joinToString("; "))
        }

        val destino = File(raizTemporaria, "update/${manifest.dataVersion}")
        val backup = File(raizTemporaria, "update/${manifest.dataVersion}.old")
        val emAndamento = File(raizTemporaria, "update/em-andamento")
        apagar(destino)
        apagar(backup)
        destino.mkdirs()
        for ((nome, conteudo) in bytes) {
            val arquivo = File(destino, nome)
            arquivo.parentFile?.mkdirs()
            val temporario = File(arquivo.parentFile, ".tmp-${arquivo.name}")
            temporario.writeBytes(conteudo)
            if (!temporario.renameTo(arquivo)) {
                temporario.delete()
                return UpdateState(UpdateStatus.ERRO, version = manifest.dataVersion,
                    mensagem = "não foi possível preparar $nome")
            }
        }
        try {
            if (raizDados.exists() && !raizDados.copyRecursively(backup, overwrite = true)) {
                return UpdateState(UpdateStatus.ERRO, version = manifest.dataVersion,
                    mensagem = "não foi possível fazer backup da base")
            }
            raizDados.mkdirs()
            emAndamento.writeText(manifest.dataVersion)
            for (nome in bytes.keys.sorted()) {
                val alvo = File(raizDados, nome)
                alvo.parentFile?.mkdirs()
                File(destino, nome).copyTo(alvo, overwrite = true)
            }
            val aplicado = aoAplicar(manifest.dataVersion, alterados.toSet())
            if (!aplicado) {
                val restaurado = restaurar(backup)
                if (restaurado) emAndamento.delete()
                return UpdateState(
                    if (restaurado) UpdateStatus.REVERTIDO else UpdateStatus.ERRO,
                    version = manifest.dataVersion,
                    mensagem = if (restaurado) "reingestão falhou; base anterior restaurada"
                               else "reingestão falhou e o backup não pôde ser restaurado",
                )
            }
            File(destino, "aplicado").writeText(manifest.dataVersion)
            emAndamento.delete()
            return UpdateState(UpdateStatus.APLICADO, version = manifest.dataVersion, arquivos = bytes.size)
        } catch (e: Exception) {
            val restaurado = restaurar(backup)
            if (restaurado) emAndamento.delete()
            return UpdateState(
                if (restaurado) UpdateStatus.REVERTIDO else UpdateStatus.ERRO,
                version = manifest.dataVersion,
                mensagem = (e.message ?: e.javaClass.simpleName) +
                    if (restaurado) "" else "; backup não restaurado",
            )
        }
    }

    /**
     * Interrupção no meio da cópia não deixa base corrompida. Se o backup foi
     * removido (cache limpo pelo SO), a única recuperação segura é apagar os
     * arquivos internos e voltar aos assets embutidos — nunca manter uma base
     * parcialmente sobrescrita nem bloquear todas as execuções futuras.
     */
    private fun restaurarSeHouverBackup(): String? {
        val marcador = File(raizTemporaria, "update/em-andamento")
        if (!marcador.exists()) return null
        val versao = marcador.readText().trim()
        val backup = File(raizTemporaria, "update/$versao.old")
        if (!backup.isDirectory) {
            apagar(raizDados)
            LawVersions.clearCache()
            SenadoTimeline.clearCache()
            marcador.delete()
            return "backup ausente da versão $versao; base local limpa e assets embutidos restabelecidos"
        }
        if (!restaurar(backup)) {
            return "backup da versão $versao não pôde ser restaurado; marcador preservado"
        }
        marcador.delete()
        return null
    }

    private fun restaurar(backup: File): Boolean = try {
        apagar(raizDados)
        raizDados.mkdirs()
        backup.copyRecursively(raizDados, overwrite = true)
    } catch (_: Exception) {
        false
    }

    private fun apagar(caminho: File) {
        if (!caminho.exists()) return
        if (caminho.isDirectory) caminho.walkBottomUp().forEach { it.delete() }
        else caminho.delete()
    }
}
