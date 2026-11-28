package com.codex.juris.data.update

import java.io.File
import java.security.MessageDigest

data class UpdateFile(val sha256: String, val size: Long, val url: String)

data class UpdateManifest(
    val dataVersion: String,
    val contractVersion: Int,
    val minAppVersion: String,
    val files: Map<String, UpdateFile>,
)

object UpdateVersions {
    private val PADRAO = Regex("""^1\.7\.0-(\d{8}T\d{6}Z)(?:\.(\d+))?$""")

    fun valida(version: String): Boolean = PADRAO.matches(version)

    private fun chave(version: String): Pair<String, Long> {
        val match = PADRAO.matchEntire(version)
            ?: throw IllegalArgumentException("data_version inválida: $version")
        return match.groupValues[1] to (match.groupValues.getOrNull(2)?.toLongOrNull() ?: 0L)
    }

    /** -1 = anterior, 0 = igual, 1 = mais recente. Nunca aceita versão inválida como nova. */
    fun comparar(nova: String, atual: String?): Int {
        require(valida(nova)) { "data_version inválida: $nova" }
        if (atual.isNullOrBlank() || !valida(atual)) return 1
        val (novaData, novaSequencia) = chave(nova)
        val (atualData, atualSequencia) = chave(atual)
        return when {
            novaData > atualData -> 1
            novaData < atualData -> -1
            novaSequencia > atualSequencia -> 1
            novaSequencia < atualSequencia -> -1
            else -> 0
        }
    }
}

object UpdateChecksum {
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256(arquivo: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        arquivo.inputStream().use { entrada ->
            val bloco = ByteArray(64 * 1024)
            while (true) {
                val lidos = entrada.read(bloco)
                if (lidos < 0) break
                digest.update(bloco, 0, lidos)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

object UpdateValidator {
    fun parse(texto: String): UpdateManifest {
        val raiz = UpdateJson.objeto(UpdateJson.parse(texto))
        val versao = raiz["data_version"] as? String
            ?: throw IllegalArgumentException("data_version ausente")
        require(UpdateVersions.valida(versao)) { "data_version inválida: $versao" }
        val contrato = (raiz["contract_version"] as? Number)?.toInt()
            ?: throw IllegalArgumentException("contract_version ausente")
        require(contrato == 2) { "contract_version inesperado: $contrato" }
        val arquivos = UpdateJson.objeto(raiz["files"])
        val convertidos = arquivos.mapValues { (_, valor) ->
            val item = UpdateJson.objeto(valor)
            UpdateFile(
                sha256 = item["sha256"] as? String ?: throw IllegalArgumentException("sha256 ausente"),
                size = (item["size"] as? Number)?.toLong()
                    ?: throw IllegalArgumentException("size ausente"),
                url = item["url"] as? String ?: throw IllegalArgumentException("url ausente"),
            )
        }
        require(convertidos.isNotEmpty()) { "manifest sem arquivos" }
        val minApp = raiz["min_app_version"] as? String
            ?: throw IllegalArgumentException("min_app_version ausente")
        return UpdateManifest(
            dataVersion = versao,
            contractVersion = contrato,
            minAppVersion = minApp,
            files = convertidos,
        )
    }

    /**
     * Confere byte a byte e o caminho antes de qualquer substituição de arquivo.
     * `locais` permite validar sem download os arquivos já idênticos no aparelho:
     * o job diário só altera `timeline.json`, então os demais assets não precisam
     * ser transferidos nem reprocessados na atualização seguinte.
     */
    fun errosDeDownload(
        manifest: UpdateManifest,
        bytes: Map<String, ByteArray>,
        locais: Map<String, File> = emptyMap(),
    ): List<String> {
        val erros = mutableListOf<String>()
        for ((nome, esperado) in manifest.files) {
            val relativo = File(nome)
            if (relativo.isAbsolute || nome.contains('\\') || nome.split('/').contains("..")) {
                erros.add("caminho inseguro: $nome")
            }
            if (!esperado.sha256.matches(Regex("(?i)^[0-9a-f]{64}$"))) {
                erros.add("sha256 malformado: $nome")
            }
            if (esperado.size < 0) erros.add("tamanho negativo: $nome")
            if (esperado.url != "assets/$nome") {
                erros.add("url não corresponde ao arquivo: $nome -> ${esperado.url}")
            }
            val conteudo = bytes[nome]
            if (conteudo == null) {
                val local = locais[nome]
                val localValido = local != null && local.isFile &&
                    local.length() == esperado.size &&
                    UpdateChecksum.sha256(local) == esperado.sha256.lowercase()
                if (!localValido) erros.add("arquivo ausente: $nome")
                continue
            }
            if (conteudo.size.toLong() != esperado.size) erros.add("tamanho divergente: $nome")
            if (UpdateChecksum.sha256(conteudo) != esperado.sha256.lowercase()) {
                erros.add("sha256 divergente: $nome")
            }
        }
        return erros
    }
}
