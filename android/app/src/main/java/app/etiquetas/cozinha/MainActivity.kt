// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.cozinha

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.etiquetas.impressora.ErroImpressora
import app.etiquetas.impressora.Impressora
import app.etiquetas.impressora.Protocolo.LARGURA
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt

private val Vinho = Color(0xFF7A2440)
private val Fundo = Color(0xFFDFE6EA)
private val Papel = Color(0xFFFFFEFB)
private val Cores = lightColorScheme(
    primary = Vinho, onPrimary = Color.White, background = Fundo, onBackground = Color(0xFF2B2226),
    surface = Papel, onSurface = Color(0xFF2B2226), onSurfaceVariant = Color(0xFF675A5F),
    secondaryContainer = Color(0xFFEDA9B8), outline = Color(0xFF8A7B80), error = Color(0xFFA3132B),
)

class Modelo(app: Application) : AndroidViewModel(app) {
    val impressora = Impressora(app)
    var campo by mutableStateOf(TextFieldValue("Feijão\n28/12"))
        private set
    val texto get() = campo.text
    var foto by mutableStateOf<Bitmap?>(null)
        private set
    var comprimento by mutableStateOf(30)
    val tracos = mutableStateListOf<List<Ponto>>()
    var ocupada by mutableStateOf(false)
        private set
    var aviso by mutableStateOf("")
        private set
    var erro by mutableStateOf(false)
        private set
    private var naTela = true
    private var textoAnterior = texto // texto antes da última tecla

    fun avisar(mensagem: String, ehErro: Boolean = false) {
        aviso = mensagem
        erro = ehErro
    }

    /** Enter dentro de uma lista já começa o próximo item. */
    fun digitar(novo: TextFieldValue) {
        val cursor = novo.selection.start
        campo = novo
        if (novo.text.length != textoAnterior.length + 1 || cursor < 1 || novo.text[cursor - 1] != '\n') {
            textoAnterior = novo.text
            return
        }
        val antes = novo.text.take(cursor - 1)
        val comeco = antes.lastIndexOf('\n') + 1
        val marca = continuar(antes.substring(comeco))
        val inicio = if (marca == null) novo.text.take(comeco) else novo.text.take(cursor) + marca
        campo = TextFieldValue(inicio + novo.text.drop(cursor), TextRange(inicio.length))
        textoAnterior = campo.text
    }

    fun virarLista(tipo: Tipo) {
        val novo = alternar(texto, tipo)
        campo = TextFieldValue(novo, TextRange(novo.length))
        textoAnterior = novo
    }

    fun escolherFoto(uri: Uri) {
        viewModelScope.launch {
            try {
                val nova = withContext(Dispatchers.IO) { abrirFoto(getApplication<Application>().contentResolver, uri) }
                foto = nova
                // Comprimento em que a foto ocupa a largura toda do papel.
                val mm = 48f * nova.height / nova.width / (if (texto.isBlank()) 1f else 1 - PARTE_TEXTO)
                comprimento = ((mm / 5).roundToInt() * 5).coerceIn(10, 100)
                if (!ocupada) avisar("")
            } catch (e: IOException) {
                avisar("Não consegui abrir essa imagem. Tente outra foto.", true)
            }
        }
    }

    fun removerFoto() {
        foto = null
    }

    fun conectar() = fazer("Procurando a impressora…", "Impressora conectada.") { impressora.conectar() }

    fun imprimir(pontos: BooleanArray) = fazer("Imprimindo…", "Etiqueta impressa.") {
        impressora.conectar()
        impressora.imprimir(pontos)
    }

    fun desconectar() {
        impressora.desconectar()
        avisar("Impressora desconectada.")
    }

    /** Libera a impressora para outros aparelhos quando o app sai da tela. */
    fun aoSair() {
        naTela = false
        if (!ocupada && impressora.conectada.value) desconectar()
    }

    fun aoVoltar() {
        naTela = true
    }

    private fun fazer(inicio: String, fim: String, acao: suspend () -> Unit) {
        if (ocupada) return
        ocupada = true
        avisar(inicio)
        viewModelScope.launch {
            try {
                acao()
                avisar(fim)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ErroImpressora) {
                avisar(e.message.orEmpty(), true)
            } catch (e: SecurityException) {
                avisar("O Android bloqueou o Bluetooth para este app. Libere em Configurações.", true)
            } finally {
                ocupada = false
                // Saiu do app no meio da impressão: solta a impressora agora que terminou.
                if (!naTela) impressora.desconectar()
            }
        }
    }

    override fun onCleared() = impressora.desconectar()
}

class MainActivity : ComponentActivity() {
    private val modelo: Modelo by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val barras = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(barras, barras)
        setContent { MaterialTheme(colorScheme = Cores) { Tela(modelo) } }
    }

    override fun onStart() {
        super.onStart()
        modelo.aoVoltar()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) modelo.aoSair()
    }
}

private val Permissoes =
    if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

/** Desenho com o dedo: mostra o traço na hora e o entrega inteiro ao soltar. */
@Composable
private fun Modifier.riscavel(aoSoltar: (List<Ponto>) -> Unit): Modifier {
    val atual = remember { mutableStateListOf<Offset>() }
    return pointerInput(Unit) {
        awaitEachGesture {
            val inicio = awaitFirstDown()
            inicio.consume()
            atual.clear()
            atual.add(inicio.position)
            while (true) {
                val toque = awaitPointerEvent().changes.firstOrNull { it.id == inicio.id } ?: break
                toque.consume() // impede a tela de rolar enquanto desenha
                if (!toque.pressed) break
                atual.add(toque.position)
            }
            val escala = LARGURA / size.width.toFloat()
            aoSoltar(atual.map { Ponto(it.x * escala, it.y * escala) })
            atual.clear()
        }
    }.drawWithContent {
        drawContent()
        val grossura = TRACO * size.width / LARGURA
        if (atual.size == 1) drawCircle(Color.Black, grossura / 2, atual[0])
        for (i in 1 until atual.size) drawLine(Color.Black, atual[i - 1], atual[i], grossura, StrokeCap.Round)
    }
}

@Composable
private fun BotaoMenor(texto: String, aoTocar: () -> Unit) = OutlinedButton(
    onClick = aoTocar,
    shape = RoundedCornerShape(10.dp),
    border = BorderStroke(1.5.dp, Vinho),
    contentPadding = PaddingValues(horizontal = 14.dp),
) { Text(texto) }

@Composable
private fun Tela(m: Modelo) {
    val contexto = LocalContext.current
    val conectada by m.impressora.conectada.collectAsState()
    val (_, altoFoto) = dividir(m.texto.isNotBlank(), m.foto != null, m.comprimento)
    val foto = remember(m.foto, altoFoto) { m.foto?.let { pontilhar(it, LARGURA, altoFoto) } }
    val etiqueta = remember(m.texto, m.comprimento, m.tracos.size, m.tracos.lastOrNull(), foto) {
        desenhar(m.texto, m.comprimento, m.tracos.toList(), foto)
    }
    val naoCabe = !etiqueta.textoCabe
    val galeria = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(m::escolherFoto) }

    var aoPermitir by remember { mutableStateOf<(() -> Unit)?>(null) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { respostas ->
        if (respostas.values.all { it }) aoPermitir?.invoke()
        else m.avisar("Sem a permissão de Bluetooth não dá para imprimir.", true)
        aoPermitir = null
    }
    fun comPermissao(acao: () -> Unit) {
        if (Permissoes.all { contexto.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) acao()
        else {
            aoPermitir = acao
            pedir.launch(Permissoes)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Fundo).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Etiquetas da cozinha", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Vinho)

            Image(
                etiqueta.previa.asImageBitmap(),
                contentDescription = "Prévia da etiqueta: ${m.texto}",
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 300.dp).fillMaxWidth()
                    .shadow(6.dp, RoundedCornerShape(3.dp))
                    .background(Color.White)
                    .aspectRatio(etiqueta.previa.width.toFloat() / etiqueta.previa.height)
                    .riscavel { m.tracos.add(it) },
            )
            Row(
                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 400.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (m.tracos.isEmpty()) Text("Desenhe com o dedo direto na etiqueta", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    TextButton(onClick = { m.tracos.removeAt(m.tracos.lastIndex) }) { Text("Desfazer traço") }
                    TextButton(onClick = { m.tracos.clear() }) { Text("Apagar desenho") }
                }
            }

            OutlinedTextField(
                value = m.campo,
                onValueChange = m::digitar,
                label = { Text("Texto da etiqueta") },
                isError = naoCabe,
                supportingText = if (naoCabe) ({ Text("O texto não cabe. Aumente o comprimento ou encurte o texto.") }) else null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, errorContainerColor = Color.White,
                ),
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotaoMenor("☐ Tarefas") { m.virarLista(Tipo.TAREFA) }
                BotaoMenor("1. Numerada") { m.virarLista(Tipo.NUMERO) }
                BotaoMenor("• Itens") { m.virarLista(Tipo.ITEM) }
                BotaoMenor(if (m.foto == null) "Escolher foto" else "Trocar foto") {
                    galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (m.foto != null) BotaoMenor("Remover foto") { m.removerFoto() }
            }
            Text("Para um título maior, comece a linha com #.", color = MaterialTheme.colorScheme.onSurfaceVariant)

            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Comprimento", fontWeight = FontWeight.SemiBold)
                    Text("${m.comprimento} mm", fontWeight = FontWeight.SemiBold, color = Vinho)
                }
                Slider(
                    value = m.comprimento.toFloat(),
                    onValueChange = { m.comprimento = (it / 5).roundToInt() * 5 },
                    valueRange = 10f..100f,
                    steps = 17,
                    modifier = Modifier.semantics { contentDescription = "Comprimento da etiqueta em milímetros" },
                )
            }

            Button(
                onClick = { etiqueta.pontos?.let { p -> comPermissao { m.imprimir(p) } } },
                enabled = !m.ocupada && etiqueta.pontos != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Imprimir etiqueta", style = MaterialTheme.typography.titleMedium) }

            OutlinedButton(
                onClick = { if (conectada) m.desconectar() else comPermissao { m.conectar() } },
                enabled = !m.ocupada,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.5.dp, if (m.ocupada) Vinho.copy(alpha = .3f) else Vinho),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Vinho),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (conectada) "Desconectar da impressora" else "Conectar à impressora") }

            Text(
                m.aviso,
                color = if (m.erro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
