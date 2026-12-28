// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.cozinha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Os mesmos casos de web/testar.mjs. */
class MarkdownTest {
    @Test fun interpreta() {
        val linhas = interpretar("# Compras\n- [ ] leite\n[x] pão\n- ovos\n12) sal\n28/12\n**arroz**\n-5 graus\n- [ ]")
        assertEquals(
            "TITULO||Compras TAREFA||leite TAREFA|x|pão ITEM||ovos NUMERO|12.|sal TEXTO||28/12 TEXTO||arroz TEXTO||-5 graus TAREFA||",
            linhas.joinToString(" ") { "${it.tipo}|${it.marca}|${it.texto}" },
        )
    }

    @Test fun alterna() {
        assertEquals("# T\n- [ ] a\n\n- [ ] b", alternar("# T\na\n\n- b", Tipo.TAREFA))
        assertEquals("1. a\n2. b", alternar("- [x] a\nb", Tipo.NUMERO))
        assertEquals("a\nb", alternar("1. a\n2. b", Tipo.NUMERO))
        assertEquals("- ", alternar("", Tipo.ITEM))
        assertEquals("# T\n1. ", alternar("# T", Tipo.NUMERO))
    }

    @Test fun continua() {
        assertEquals("- [ ] ", continuar("- [x] a"))
        assertEquals("10. ", continuar("9. a"))
        assertEquals("- ", continuar("- a"))
        assertEquals("", continuar("a"))
        assertNull(continuar("- [ ] "))
    }
}
