// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.cozinha

// Markdown simples: # título, - item, 1. numerado, - [ ] tarefa. As mesmas regras estão em web/index.html.

enum class Tipo { TEXTO, TITULO, TAREFA, ITEM, NUMERO }

/** Uma linha do texto. [marca] é o número da lista ("1.") ou "x" na tarefa feita. */
data class Linha(val tipo: Tipo, val marca: String, val texto: String)

private val TITULO = Regex("""^\s*#{1,3}\s+(.*)""")
private val MARCA = Regex("""^\s*(?:(?:[-*+]\s*)?\[([ xX])](?:\s+|$)|([-*+])\s+|(\d+)[.)]\s+)""")

fun interpretar(texto: String): List<Linha> = texto.split("\n").map { bruta ->
    val linha = bruta.replace("**", "")
    TITULO.find(linha)?.let { return@map Linha(Tipo.TITULO, "", it.groupValues[1]) }
    val m = MARCA.find(linha) ?: return@map Linha(Tipo.TEXTO, "", linha)
    val (tarefa, item, numero) = m.destructured
    val resto = linha.substring(m.value.length)
    when {
        tarefa.isNotEmpty() -> Linha(Tipo.TAREFA, tarefa.trim(), resto)
        item.isNotEmpty() -> Linha(Tipo.ITEM, "", resto)
        else -> Linha(Tipo.NUMERO, "$numero.", resto)
    }
}

private fun prefixo(tipo: Tipo, n: Int = 1) = when (tipo) {
    Tipo.TAREFA -> "- [ ] "
    Tipo.NUMERO -> "$n. "
    else -> "- "
}

/** Transforma as linhas em lista; se já forem todas desse tipo, volta ao texto simples. Títulos e linhas vazias ficam. */
fun alternar(texto: String, tipo: Tipo): String {
    val linhas = texto.split("\n")
    val tipos = interpretar(texto)
    val muda = linhas.indices.map { linhas[it].isNotBlank() && tipos[it].tipo != Tipo.TITULO }
    if (muda.none { it }) return (if (texto.isBlank()) "" else texto.trimEnd() + "\n") + prefixo(tipo)
    val desfaz = linhas.indices.all { !muda[it] || tipos[it].tipo == tipo }
    var n = 0
    return linhas.indices.joinToString("\n") {
        if (!muda[it]) linhas[it] else (if (desfaz) "" else prefixo(tipo, ++n)) + linhas[it].replace(MARCA, "")
    }
}

/** Enter numa lista: a marca da próxima linha, "" se a linha não é lista, ou nulo se o item está vazio e a lista acabou. */
fun continuar(linha: String): String? {
    val m = MARCA.find(linha) ?: return ""
    if (linha.substring(m.value.length).isBlank()) return null
    val (tarefa, item, numero) = m.destructured
    return when {
        tarefa.isNotEmpty() -> prefixo(Tipo.TAREFA)
        item.isNotEmpty() -> prefixo(Tipo.ITEM)
        else -> prefixo(Tipo.NUMERO, (numero.toIntOrNull() ?: 0) + 1)
    }
}
