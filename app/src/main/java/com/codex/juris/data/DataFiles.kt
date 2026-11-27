package com.codex.juris.data

import android.content.Context
import java.io.File

/**
 * Resolução única de arquivos de dados: `filesDir/data` (atualização OTA) tem
 * precedência sobre os assets embutidos (fábrica/rollback). Usado tanto pela
 * ingestão quanto pelos caches de history/timeline, para que a UI não continue
 * servindo a versão antiga depois de uma atualização.
 */
object DataFiles {

    fun read(context: Context, caminho: String): String? {
        val interno = File(context.filesDir, "data/$caminho")
        if (interno.isFile) {
            return try {
                interno.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (_: Exception) {
                null
            }
        }
        return try {
            context.assets.open(caminho).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    fun list(context: Context, diretorio: String): List<String> {
        val internos = File(context.filesDir, "data/$diretorio")
            .listFiles { it.isFile }?.map { it.name }.orEmpty()
        val embutidos = context.assets.list(diretorio).orEmpty()
        return (internos + embutidos).distinct().sorted()
    }
}
