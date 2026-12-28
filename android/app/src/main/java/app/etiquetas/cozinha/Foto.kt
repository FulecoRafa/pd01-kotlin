// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.cozinha

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private const val LADO_MAX = 1600

/** Abre a foto já reduzida, para não gastar memória à toa. */
fun abrirFoto(arquivos: ContentResolver, uri: Uri): Bitmap {
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(arquivos, uri)) { decodificador, info, _ ->
            decodificador.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decodificador.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / LADO_MAX))
        }
    }
    // Android 8: não gira sozinho as fotos tiradas de lado.
    val opcoes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    arquivos.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opcoes) }
    opcoes.inSampleSize = max(1, max(opcoes.outWidth, opcoes.outHeight) / LADO_MAX)
    opcoes.inJustDecodeBounds = false
    return arquivos.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opcoes) }
        ?: throw IOException("imagem não reconhecida")
}

/** Reduz a foto para caber em [largura] × [altura] e troca os cinzas por pontinhos (Floyd-Steinberg). */
fun pontilhar(foto: Bitmap, largura: Int, altura: Int): Bitmap {
    val f = min(largura.toFloat() / foto.width, altura.toFloat() / foto.height)
    val w = max(1, (foto.width * f).roundToInt())
    val h = max(1, (foto.height * f).roundToInt())
    // Reduz pela metade até chegar perto, senão a foto fica serrilhada.
    var menor = foto
    while (menor.width >= w * 2 && menor.height >= h * 2) {
        menor = Bitmap.createScaledBitmap(menor, menor.width / 2, menor.height / 2, true)
    }
    val saida = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    saida.eraseColor(Color.WHITE)
    Canvas(saida).drawBitmap(menor, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))

    val cores = IntArray(w * h)
    saida.getPixels(cores, 0, w, 0, 0, w, h)
    // Clareia: no papel térmico cada ponto borra um pouco, e linhas quase todas pretas saem apagadas.
    val luz = FloatArray(cores.size) {
        val c = cores[it]
        35 + 220 * ((Color.red(c) * .299f + Color.green(c) * .587f + Color.blue(c) * .114f) / 255).pow(.8f)
    }
    for (i in luz.indices) {
        val v = if (luz[i] < 128) 0 else 255
        val erro = luz[i] - v
        val col = i % w
        cores[i] = if (v == 0) Color.BLACK else Color.WHITE
        if (col < w - 1) luz[i + 1] += erro * 7 / 16
        if (i + w < luz.size) {
            if (col > 0) luz[i + w - 1] += erro * 3 / 16
            luz[i + w] += erro * 5 / 16
            if (col < w - 1) luz[i + w + 1] += erro / 16
        }
    }
    saida.setPixels(cores, 0, w, 0, 0, w, h)
    return saida
}
