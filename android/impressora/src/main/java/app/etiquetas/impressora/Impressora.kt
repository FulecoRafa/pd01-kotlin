// SPDX-License-Identifier: GPL-3.0-or-later
package app.etiquetas.impressora

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ErroImpressora(mensagem: String) : Exception(mensagem)

/** Conexão com a PD01. As permissões de Bluetooth precisam estar concedidas antes de [conectar]. */
@SuppressLint("MissingPermission")
class Impressora(private val contexto: Context) {
    private val _conectada = MutableStateFlow(false)
    val conectada: StateFlow<Boolean> = _conectada

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var escrita: BluetoothGattCharacteristic? = null
    @Volatile private var bloco = 20
    @Volatile private var temperatura: Int? = null
    /** Operação Bluetooth em andamento: o Android só aceita uma de cada vez. */
    @Volatile private var passo: CompletableDeferred<Unit>? = null
    @Volatile private var estadoPedido: CompletableDeferred<Int>? = null
    private val pausada = MutableStateFlow(false)

    suspend fun conectar() {
        if (_conectada.value) return
        val adaptador = contexto.getSystemService(BluetoothManager::class.java)?.adapter
        if (adaptador == null || !adaptador.isEnabled) throw ErroImpressora("Ligue o Bluetooth do celular.")
        val aparelho = withTimeoutOrNull(15_000) { procurar() }
            ?: throw ErroImpressora("Não achei a impressora. Confira se ela está ligada e se nenhum outro aparelho está usando.")
        try {
            executar("conectar") {
                gatt = aparelho.connectGatt(contexto, false, retorno, BluetoothDevice.TRANSPORT_LE)
                gatt != null
            }
            val g = gatt ?: throw ErroImpressora("A conexão caiu.")
            executar("preparar a conexão") { g.requestMtu(247) }
            executar("ler os canais") { g.discoverServices() }
            val servico = g.getService(SERVICO)
            val avisos = servico?.getCharacteristic(AVISOS)
            escrita = servico?.getCharacteristic(ESCRITA)
            if (avisos == null || escrita == null) throw ErroImpressora("Este aparelho não parece ser uma PD01.")
            g.setCharacteristicNotification(avisos, true)
            val descritor = avisos.getDescriptor(CONFIG_AVISOS) ?: throw ErroImpressora("A impressora não envia avisos.")
            executar("ligar os avisos") { ligarAvisos(g, descritor) }
            _conectada.value = true
        } catch (e: Throwable) {
            desconectar()
            throw e
        }
    }

    fun desconectar() {
        val g = gatt
        encerrar()
        g?.disconnect()
        g?.close()
    }

    suspend fun imprimir(pontos: BooleanArray) {
        val dados = Protocolo.montar(pontos)
        conferir()
        enviar(dados)
        repeat(40) {
            delay(1000)
            if (estado() != Protocolo.IMPRIMINDO) return conferir()
        }
        throw ErroImpressora("A impressora não terminou a tempo.")
    }

    private suspend fun conferir() {
        Protocolo.problema(estado())?.let { throw ErroImpressora(it) }
        val graus = temperatura
        if (graus != null && graus >= Protocolo.TEMPERATURA_MAX) {
            throw ErroImpressora("A impressora está a $graus °C. Espere esfriar.")
        }
    }

    private suspend fun estado(): Int {
        val pedido = CompletableDeferred<Int>().also { estadoPedido = it }
        enviar(Protocolo.pedirEstado())
        return withTimeoutOrNull(5_000) { pedido.await() }
            ?: throw ErroImpressora("A impressora não respondeu. Desligue e ligue de novo.")
    }

    private suspend fun enviar(dados: ByteArray) {
        var i = 0
        while (i < dados.size) {
            withTimeoutOrNull(30_000) { pausada.first { !it } }
                ?: throw ErroImpressora("A impressora pausou e não voltou. Desligue e ligue de novo.")
            val g = gatt
            val canal = escrita
            if (g == null || canal == null) throw ErroImpressora("A conexão com a impressora caiu.")
            val parte = dados.copyOfRange(i, minOf(i + bloco, dados.size))
            executar("enviar") { escrever(g, canal, parte) }
            i += parte.size
            delay(30) // mesmo intervalo do Fun Print
        }
    }

    private suspend fun executar(nome: String, inicio: () -> Boolean) {
        val atual = CompletableDeferred<Unit>()
        passo = atual
        if (!inicio()) throw ErroImpressora("O Bluetooth não conseguiu $nome. Tente de novo.")
        withTimeoutOrNull(10_000) { atual.await() } ?: throw ErroImpressora("A impressora demorou demais para $nome.")
    }

    private suspend fun procurar(): BluetoothDevice = suspendCancellableCoroutine { espera ->
        val leitor = contexto.getSystemService(BluetoothManager::class.java).adapter.bluetoothLeScanner
        if (leitor == null) {
            espera.resumeWithException(ErroImpressora("Ligue o Bluetooth do celular."))
            return@suspendCancellableCoroutine
        }
        val achado = object : ScanCallback() {
            override fun onScanResult(tipo: Int, r: ScanResult) {
                val nome = r.scanRecord?.deviceName ?: r.device.name ?: return
                if (nome.startsWith(NOME, ignoreCase = true) && espera.isActive) {
                    leitor.stopScan(this)
                    espera.resume(r.device)
                }
            }

            override fun onScanFailed(erro: Int) {
                if (espera.isActive) espera.resumeWithException(ErroImpressora("A busca Bluetooth falhou ($erro)."))
            }
        }
        espera.invokeOnCancellation { leitor.stopScan(achado) }
        leitor.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), achado)
    }

    @Suppress("DEPRECATION")
    private fun escrever(g: BluetoothGatt, canal: BluetoothGattCharacteristic, dados: ByteArray): Boolean {
        val tipo = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        if (Build.VERSION.SDK_INT >= 33) return g.writeCharacteristic(canal, dados, tipo) == BluetoothStatusCodes.SUCCESS
        canal.writeType = tipo
        canal.value = dados
        return g.writeCharacteristic(canal)
    }

    @Suppress("DEPRECATION")
    private fun ligarAvisos(g: BluetoothGatt, d: BluetoothGattDescriptor): Boolean {
        val valor = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= 33) return g.writeDescriptor(d, valor) == BluetoothStatusCodes.SUCCESS
        d.value = valor
        return g.writeDescriptor(d)
    }

    private fun encerrar() {
        gatt = null
        escrita = null
        temperatura = null
        bloco = 20
        _conectada.value = false
        pausada.value = false
        val erro = ErroImpressora("A conexão com a impressora caiu.")
        passo?.completeExceptionally(erro)
        estadoPedido?.completeExceptionally(erro)
    }

    private fun concluir(status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) passo?.complete(Unit)
        else passo?.completeExceptionally(ErroImpressora("Falha no Bluetooth (código $status). Tente de novo."))
    }

    private val retorno = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, novo: Int) {
            if (novo == BluetoothProfile.STATE_CONNECTED) {
                concluir(status)
            } else if (g === gatt) {
                encerrar()
                g.close()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            // Se a negociação falhar, continua com blocos de 20 bytes.
            if (status == BluetoothGatt.GATT_SUCCESS) bloco = (mtu - 8).coerceIn(20, 120)
            passo?.complete(Unit)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = concluir(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = concluir(status)
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = concluir(status)

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, valor: ByteArray) = receber(valor)

        @Deprecated("Usado até o Android 12")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) c.value?.let(::receber)
        }
    }

    private fun receber(dados: ByteArray) {
        when (val aviso = Protocolo.ler(dados)) {
            Protocolo.Aviso.Pausar -> pausada.value = true
            Protocolo.Aviso.Continuar -> pausada.value = false
            is Protocolo.Aviso.Estado -> estadoPedido?.complete(aviso.codigo)
            is Protocolo.Aviso.Temperatura -> temperatura = aviso.graus
            null -> Unit
        }
    }

    private companion object {
        const val NOME = "PD01"
        fun uuid(curto: String): UUID = UUID.fromString("0000$curto-0000-1000-8000-00805f9b34fb")
        val SERVICO = uuid("ae30")
        val ESCRITA = uuid("ae01")
        val AVISOS = uuid("ae02")
        val CONFIG_AVISOS = uuid("2902")
    }
}
