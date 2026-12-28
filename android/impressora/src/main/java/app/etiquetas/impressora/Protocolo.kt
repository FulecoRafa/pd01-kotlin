// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.impressora

/** Protocolo da PD01. Detalhes em PROTOCOLO.md; gera os mesmos bytes que scripts/pd01.py. */
object Protocolo {
    const val LARGURA = 384
    const val PONTOS_MM = 8
    const val ALTURA_MAX = 100 * PONTOS_MM
    const val DENSIDADE_MAX = 130
    const val ENERGIA_MAX = 15000
    const val TEMPERATURA_MAX = 60

    const val PRONTA = 0x00
    const val IMPRIMINDO = 0x80

    val PAUSAR = bytes(0x51, 0x78, 0xAE, 0x01, 0x01, 0x00, 0x10, 0x70, 0xFF)
    val CONTINUAR = bytes(0x51, 0x78, 0xAE, 0x01, 0x01, 0x00, 0x00, 0x00, 0xFF)

    fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    fun crc8(dados: ByteArray): Int {
        var crc = 0
        for (b in dados) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) { crc = if (crc and 0x80 != 0) ((crc shl 1) xor 0x07) and 0xFF else crc shl 1 }
        }
        return crc
    }

    fun pacote(comando: Int, dados: ByteArray): ByteArray =
        bytes(0x51, 0x78, comando, 0x00, dados.size and 0xFF, dados.size shr 8) + dados + bytes(crc8(dados), 0xFF)

    fun pedirEstado() = pacote(0xA3, bytes(0))

    /** [pontos]: true = preto, linha a linha, [LARGURA] por linha. */
    fun montar(pontos: BooleanArray, densidade: Int = 100, energia: Int = 10000, avancoMm: Int = 12): ByteArray {
        val altura = pontos.size / LARGURA
        require(pontos.size % LARGURA == 0 && altura in 1..ALTURA_MAX) { "tamanho de etiqueta inválido" }
        require(densidade in 1..DENSIDADE_MAX && energia in 1..ENERGIA_MAX) { "intensidade fora do limite" }
        val avanco = avancoMm * PONTOS_MM
        val velocidade = pacote(0xBD, bytes(0x0A))
        val saida = java.io.ByteArrayOutputStream(altura * 56 + 128)
        fun por(p: ByteArray) = saida.write(p, 0, p.size)
        por(pacote(0xF2, bytes(0x01, densidade)))
        por(pedirEstado())
        por(pacote(0xA4, bytes(0x33)))
        por(pacote(0xA6, bytes(0xAA, 0x55, 0x17, 0x38, 0x44, 0x5F, 0x5F, 0x5F, 0x44, 0x38, 0x2C)))
        por(pacote(0xAF, bytes(energia and 0xFF, energia shr 8)))
        por(pacote(0xBE, bytes(0x00)))
        por(velocidade)
        for (y in 0 until altura) {
            val linha = ByteArray(LARGURA / 8) { b ->
                (0..7).fold(0) { v, bit -> if (pontos[y * LARGURA + b * 8 + bit]) v or (1 shl bit) else v }.toByte()
            }
            por(pacote(0xA2, linha))
        }
        por(velocidade)
        por(pacote(0xA1, bytes(avanco and 0xFF, avanco shr 8)))
        por(pacote(0xA6, bytes(0xAA, 0x55, 0x17, 0, 0, 0, 0, 0, 0, 0, 0x17)))
        por(pedirEstado())
        return saida.toByteArray()
    }

    sealed interface Aviso {
        data object Pausar : Aviso
        data object Continuar : Aviso
        data class Estado(val codigo: Int) : Aviso
        data class Temperatura(val graus: Int) : Aviso
    }

    fun ler(d: ByteArray): Aviso? {
        if (d.contentEquals(PAUSAR)) return Aviso.Pausar
        if (d.contentEquals(CONTINUAR)) return Aviso.Continuar
        if (d.size < 8 || d[0] != 0x51.toByte() || d[1] != 0x78.toByte()) return null
        val valor = d[6].toInt() and 0xFF
        return when (d[2].toInt() and 0xFF) {
            0xA3 -> Aviso.Estado(valor)
            0xD3 -> if (valor < 0xFE) Aviso.Temperatura(valor) else null
            else -> null
        }
    }

    fun problema(codigo: Int): String? = when (codigo) {
        PRONTA -> null
        0x01, 0x09 -> "A impressora está sem papel."
        0x04, 0xD2 -> "A impressora está quente demais. Espere alguns minutos."
        0x08 -> "A bateria da impressora está fraca."
        IMPRIMINDO -> "A impressora ainda está imprimindo."
        else -> "A impressora respondeu um estado desconhecido ($codigo)."
    }
}
