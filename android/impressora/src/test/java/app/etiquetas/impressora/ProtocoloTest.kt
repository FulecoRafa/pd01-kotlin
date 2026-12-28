// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.impressora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.MessageDigest

class ProtocoloTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun `pacotes iguais aos do Fun Print`() {
        assertEquals("5178a30001000000ff", hex(Protocolo.pedirEstado()))
        assertEquals("5178a10002003000f9ff", hex(Protocolo.pacote(0xA1, Protocolo.bytes(48, 0))))
    }

    @Test fun `etiqueta igual a do script Python`() {
        // Mesma imagem de web/testar.mjs; resumo calculado por scripts/pd01.py.
        val pontos = BooleanArray(384 * 40) { (it * 7 + (it shr 5)) % 5 == 0 }
        val resumo = MessageDigest.getInstance("SHA-256").digest(Protocolo.montar(pontos))
        assertEquals("0a609a4c74eb1eecfc1bf43313b4b5d457d3c7a42143e34107a301460de5bbad", hex(resumo))
    }

    @Test fun `limites de seguranca`() {
        val p = BooleanArray(384 * 8)
        assertThrows(IllegalArgumentException::class.java) { Protocolo.montar(p, densidade = 200) }
        assertThrows(IllegalArgumentException::class.java) { Protocolo.montar(p, energia = 60000) }
        assertThrows(IllegalArgumentException::class.java) { Protocolo.montar(BooleanArray(384 * 801)) }
        assertThrows(IllegalArgumentException::class.java) { Protocolo.montar(BooleanArray(100)) }
    }

    @Test fun `le as respostas reais da impressora`() {
        fun de(h: String) = Protocolo.ler(h.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        assertEquals(Protocolo.Aviso.Estado(0x00), de("5178a30103000001ab4dff"))
        assertEquals(Protocolo.Aviso.Estado(0x80), de("5178a30103008001b30eff"))
        assertEquals(Protocolo.Aviso.Pausar, de("5178ae0101001070ff"))
        assertEquals(null, de("0000"))
    }
}
