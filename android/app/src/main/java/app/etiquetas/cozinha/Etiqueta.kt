// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.cozinha

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import app.etiquetas.impressora.Protocolo.LARGURA
import app.etiquetas.impressora.Protocolo.PONTOS_MM
import kotlin.math.max
import kotlin.math.roundToInt

/** Etiqueta pronta: a prévia mostra exatamente os pontos que vão para a impressora. */
class Etiqueta(val previa: Bitmap, val pontos: BooleanArray?, val textoCabe: Boolean)

private const val MARGEM = 12f
const val TRACO = 6f

/** Com foto, o texto fica no alto e a foto embaixo. */
const val PARTE_TEXTO = .35f

/** Ponto de um traço à mão livre, em pontos da impressora. */
data class Ponto(val x: Float, val y: Float)

/** Altura do texto e da foto, em pontos. */
fun dividir(temTexto: Boolean, temFoto: Boolean, comprimentoMm: Int): Pair<Int, Int> {
    val altura = comprimentoMm * PONTOS_MM
    val texto = if (!temFoto) altura else if (temTexto) (altura * PARTE_TEXTO).roundToInt() else 0
    return texto to altura - texto
}

/** Monta a etiqueta: [foto] já pontilhada, texto com a maior letra que cabe e o desenho por cima. */
fun desenhar(texto: String, comprimentoMm: Int, tracos: List<List<Ponto>>, foto: Bitmap?): Etiqueta {
    val altura = comprimentoMm * PONTOS_MM
    val previa = Bitmap.createBitmap(LARGURA, altura, Bitmap.Config.ARGB_8888)
    previa.eraseColor(Color.WHITE)
    val tela = Canvas(previa)
    val limpo = texto.trim()
    val (altoTexto, altoFoto) = dividir(limpo.isNotEmpty(), foto != null, comprimentoMm)
    if (foto != null) {
        val topo = altoTexto + (altoFoto - foto.height) / 2
        tela.drawBitmap(foto, ((LARGURA - foto.width) / 2).toFloat(), topo.toFloat(), null)
    }
    val cabe = limpo.isEmpty() || escrever(tela, limpo, altoTexto)
    val caneta = traco(TRACO)
    for (t in tracos) {
        val caminho = Path()
        caminho.moveTo(t.first().x, t.first().y)
        caminho.lineTo(t.first().x + .1f, t.first().y)
        t.forEach { caminho.lineTo(it.x, it.y) }
        tela.drawPath(caminho, caneta)
    }
    if (!cabe || (limpo.isEmpty() && tracos.isEmpty() && foto == null)) return Etiqueta(previa, null, cabe)

    val cores = IntArray(LARGURA * altura)
    previa.getPixels(cores, 0, LARGURA, 0, 0, LARGURA, altura)
    val pontos = BooleanArray(cores.size) { Color.green(cores[it]) < 128 }
    for (i in cores.indices) cores[i] = if (pontos[i]) Color.BLACK else Color.WHITE
    previa.setPixels(cores, 0, LARGURA, 0, 0, LARGURA, altura)
    return Etiqueta(previa, pontos, true)
}

private fun traco(grossura: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = grossura
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

private fun letra(tamanho: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = tamanho
    typeface = Typeface.DEFAULT_BOLD
}

/** Linha já quebrada, pronta para pintar. */
private class Pronta(val linha: Linha, val texto: String, val pincel: Paint, val recuo: Float, val primeira: Boolean, val centro: Boolean)

private fun quebrar(texto: String, pincel: Paint, largura: Float): List<String>? {
    val linhas = mutableListOf<String>()
    var atual = ""
    for (palavra in texto.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
        if (pincel.measureText(palavra) > largura) return null
        val junto = if (atual.isEmpty()) palavra else "$atual $palavra"
        if (pincel.measureText(junto) <= largura) atual = junto
        else {
            linhas += atual
            atual = palavra
        }
    }
    return linhas + atual
}

/** Quebra o texto na letra de tamanho [t]. Nulo se alguma palavra não cabe. */
private fun dispor(partes: List<Linha>, t: Float): List<Pronta>? {
    val temLista = partes.any { it.tipo != Tipo.TEXTO && it.tipo != Tipo.TITULO }
    return partes.flatMap { p ->
        val pincel = letra(if (p.tipo == Tipo.TITULO) t * 1.3f else t)
        val recuo = when (p.tipo) {
            Tipo.TAREFA -> t * 1.1f
            Tipo.ITEM -> t * .7f
            Tipo.NUMERO -> pincel.measureText(p.marca) + t * .3f
            else -> 0f
        }
        val linhas = quebrar(p.texto, pincel, LARGURA - 2 * MARGEM - recuo) ?: return null
        linhas.mapIndexed { i, texto -> Pronta(p, texto, pincel, recuo, i == 0, p.tipo == Tipo.TITULO || !temLista) }
    }
}

private fun escrever(tela: Canvas, texto: String, altura: Int): Boolean {
    val partes = interpretar(texto)
    for (t in 160 downTo 18 step 2) {
        val linhas = dispor(partes, t.toFloat()) ?: continue
        val total = linhas.sumOf { it.pincel.textSize * 1.15 }.toFloat()
        if (total > altura - 2 * MARGEM) continue
        var y = (altura - total) / 2
        for (l in linhas) {
            val tam = l.pincel.textSize
            val meio = y + tam * .575f
            val base = meio + tam * .36f // metade da altura das maiúsculas
            val x = if (l.centro) (LARGURA - l.pincel.measureText(l.texto)) / 2 else MARGEM + l.recuo
            tela.drawText(l.texto, x, base, l.pincel)
            if (l.primeira) marcar(tela, l, tam, meio, base)
            y += tam * 1.15f
        }
        return true
    }
    return false
}

private fun marcar(tela: Canvas, l: Pronta, tam: Float, meio: Float, base: Float) {
    when (l.linha.tipo) {
        Tipo.NUMERO -> tela.drawText(l.linha.marca, MARGEM, base, l.pincel)
        Tipo.ITEM -> tela.drawCircle(MARGEM + tam * .25f, meio, tam * .13f, l.pincel)
        Tipo.TAREFA -> {
            val caneta = traco(max(2f, tam * .08f))
            val lado = tam * .72f
            val x = MARGEM + tam * .06f
            val y = meio - lado / 2
            tela.drawRect(x, y, x + lado, y + lado, caneta)
            if (l.linha.marca.isNotEmpty()) {
                val visto = Path()
                visto.moveTo(x + lado * .22f, y + lado * .52f)
                visto.lineTo(x + lado * .43f, y + lado * .74f)
                visto.lineTo(x + lado * .8f, y + lado * .26f)
                tela.drawPath(visto, caneta)
            }
        }
        else -> Unit
    }
}
