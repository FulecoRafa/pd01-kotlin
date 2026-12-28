// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.cozinha

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.etiquetas.impressora.Protocolo.LARGURA
import app.etiquetas.impressora.Protocolo.PONTOS_MM

/** Etiqueta pronta: a prévia mostra exatamente os pontos que vão para a impressora. */
class Etiqueta(val previa: Bitmap, val pontos: BooleanArray?)

private const val MARGEM = 12
const val TRACO = 6f

/** Ponto de um traço à mão livre, em pontos da impressora. */
data class Ponto(val x: Float, val y: Float)

/** Texto com a maior letra que cabe e o desenho por cima. Vazia, ou se o texto não couber, [Etiqueta.pontos] é nulo. */
fun desenhar(texto: String, comprimentoMm: Int, tracos: List<List<Ponto>> = emptyList()): Etiqueta {
    val altura = comprimentoMm * PONTOS_MM
    val previa = Bitmap.createBitmap(LARGURA, altura, Bitmap.Config.ARGB_8888)
    previa.eraseColor(Color.WHITE)
    val limpo = texto.trim()
    val layout = if (limpo.isEmpty()) null else encaixar(limpo, LARGURA - 2 * MARGEM, altura - 2 * MARGEM)
    val tela = Canvas(previa)
    if (layout != null) {
        tela.save()
        tela.translate(MARGEM.toFloat(), (altura - layout.height) / 2f)
        layout.draw(tela)
        tela.restore()
    }
    val caneta = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = TRACO
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    for (traco in tracos) {
        val caminho = Path()
        caminho.moveTo(traco.first().x, traco.first().y)
        caminho.lineTo(traco.first().x + .1f, traco.first().y)
        traco.forEach { caminho.lineTo(it.x, it.y) }
        tela.drawPath(caminho, caneta)
    }
    val naoCoube = limpo.isNotEmpty() && layout == null
    if (naoCoube || (limpo.isEmpty() && tracos.isEmpty())) return Etiqueta(previa, null)

    val cores = IntArray(LARGURA * altura)
    previa.getPixels(cores, 0, LARGURA, 0, 0, LARGURA, altura)
    val pontos = BooleanArray(cores.size) { Color.green(cores[it]) < 128 }
    for (i in cores.indices) cores[i] = if (pontos[i]) Color.BLACK else Color.WHITE
    previa.setPixels(cores, 0, LARGURA, 0, 0, LARGURA, altura)
    return Etiqueta(previa, pontos)
}

private fun encaixar(texto: String, largura: Int, altura: Int): StaticLayout? {
    val palavras = texto.split(Regex("\\s+"))
    for (tamanho in 160 downTo 18 step 2) {
        val pincel = TextPaint().apply {
            textSize = tamanho.toFloat()
            typeface = Typeface.DEFAULT_BOLD
            color = Color.BLACK
        }
        if (palavras.any { pincel.measureText(it) > largura }) continue
        val layout = StaticLayout.Builder.obtain(texto, 0, texto.length, pincel, largura)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()
        if (layout.height <= altura) return layout
    }
    return null
}
