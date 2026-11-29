package com.codex.juris.data

import java.security.MessageDigest

/** Hash determinístico usado em IDs de remissão e no controle de ingestão incremental. */
internal object LegalHash {
    fun sha256(texto: String): String = sha256(texto.toByteArray(Charsets.UTF_8))

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * UID canônico da última divisão de um caminho hierárquico.
     *
     * A função é compartilhada pela ingestão (que cria `legal_division`) e pelo
     * resolvedor (que grava `target_division_uid`): derivações paralelas já
     * produziram FK órfã. Nenhum UID é inventado — o caminho precisa existir no
     * catálogo local.
     */
    fun divisaoUid(normUid: String, divisionPath: String): String? {
        val porRotulo = LinkedHashMap<String, String>()
        var ultimo: String? = null
        divisionPath.split(" › ").filter { it.isNotBlank() }.forEach { parte ->
            val pai = porRotulo[divisionPath.substringBefore(" › $parte")]
            val uid = sha256("$normUid|$parte|${pai.orEmpty()}").take(16)
            porRotulo.putIfAbsent(parte, uid)
            ultimo = uid
        }
        return ultimo
    }
}
