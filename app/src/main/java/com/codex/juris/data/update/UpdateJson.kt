package com.codex.juris.data.update

/** Leitor JSON mínimo e determinístico para o manifest de dados (sem dependências Android). */
object UpdateJson {

    fun parse(texto: String): Any? = Parser(texto).run {
        val valor = valor()
        ignorarEspacos()
        require(posicao >= texto.length) { "JSON com conteúdo após o valor raiz" }
        valor
    }

    @Suppress("UNCHECKED_CAST")
    fun objeto(valor: Any?): Map<String, Any?> = valor as? Map<String, Any?>
        ?: throw IllegalArgumentException("esperado objeto JSON")

    private class Parser(private val texto: String) {
        var posicao: Int = 0
            private set

        fun ignorarEspacos() {
            while (posicao < texto.length && texto[posicao].isWhitespace()) posicao++
        }

        fun valor(): Any? {
            ignorarEspacos()
            require(posicao < texto.length) { "JSON inesperadamente terminado" }
            return when (texto[posicao]) {
                '{' -> objeto()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> numero()
            }
        }

        private fun literal(palavra: String, valor: Any?): Any? {
            require(texto.startsWith(palavra, posicao)) { "literal inválido em $posicao" }
            posicao += palavra.length
            return valor
        }

        private fun objeto(): Map<String, Any?> {
            posicao++ // {
            val resultado = linkedMapOf<String, Any?>()
            while (true) {
                ignorarEspacos()
                if (posicao < texto.length && texto[posicao] == '}') {
                    posicao++
                    return resultado
                }
                val chave = string()
                ignorarEspacos()
                require(posicao < texto.length && texto[posicao] == ':') { "':' esperado" }
                posicao++
                resultado[chave] = valor()
                ignorarEspacos()
                if (posicao < texto.length && texto[posicao] == ',') {
                    posicao++
                    continue
                }
                require(posicao < texto.length && texto[posicao] == '}') { "',' ou '}' esperado" }
                posicao++
                return resultado
            }
        }

        private fun array(): List<Any?> {
            posicao++ // [
            val resultado = mutableListOf<Any?>()
            while (true) {
                ignorarEspacos()
                if (posicao < texto.length && texto[posicao] == ']') {
                    posicao++
                    return resultado
                }
                resultado.add(valor())
                ignorarEspacos()
                if (posicao < texto.length && texto[posicao] == ',') {
                    posicao++
                    continue
                }
                require(posicao < texto.length && texto[posicao] == ']') { "',' ou ']' esperado" }
                posicao++
                return resultado
            }
        }

        private fun string(): String {
            require(posicao < texto.length && texto[posicao] == '"') { "string esperada em $posicao" }
            posicao++
            val sb = StringBuilder()
            while (posicao < texto.length) {
                when (val c = texto[posicao++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(posicao < texto.length) { "escape incompleto" }
                        when (val e = texto[posicao++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(posicao + 4 <= texto.length) { "unicode incompleto" }
                                sb.append(texto.substring(posicao, posicao + 4).toInt(16).toChar())
                                posicao += 4
                            }
                            else -> throw IllegalArgumentException("escape desconhecido: $e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("string não terminada")
        }

        private fun numero(): Any {
            val inicio = posicao
            while (posicao < texto.length && texto[posicao] in "-+.0123456789eE") posicao++
            val bruto = texto.substring(inicio, posicao)
            require(bruto.isNotBlank()) { "número esperado em $inicio" }
            return if (bruto.contains('.') || bruto.contains('e') || bruto.contains('E')) {
                bruto.toDouble()
            } else {
                bruto.toLong()
            }
        }
    }
}
