# SPDX-License-Identifier: GPL-3.0-or-later
"""Protocolo da impressora PD01 (familia V5G do Fun Print). Detalhes em PROTOCOLO.md."""
import asyncio

from bleak import BleakClient, BleakScanner
from PIL import Image

NOME = "PD01"
ESCRITA = "0000ae01-0000-1000-8000-00805f9b34fb"
AVISOS = "0000ae02-0000-1000-8000-00805f9b34fb"

LARGURA = 384          # pontos por linha
PONTOS_MM = 8          # 203 dpi
ALTURA_MAX = 100 * PONTOS_MM
DENSIDADE_MAX = 130    # "medio" do Fun Print; o app oficial vai ate 150
TEMPERATURA_MAX = 60   # acima disso, melhor esperar esfriar

PAUSAR = bytes.fromhex("5178ae0101001070ff")
CONTINUAR = bytes.fromhex("5178ae0101000000ff")
IMPRIMINDO = 0x80
ESTADOS = {0x00: "pronta", IMPRIMINDO: "imprimindo", 0x01: "sem papel", 0x09: "sem papel",
           0x04: "quente demais", 0xD2: "quente demais", 0x08: "bateria fraca"}


class ErroImpressora(Exception):
    pass


def crc8(dados: bytes) -> int:
    crc = 0
    for b in dados:
        crc ^= b
        for _ in range(8):
            crc = ((crc << 1) ^ 0x07) & 0xFF if crc & 0x80 else crc << 1
    return crc


def pacote(comando: int, dados: bytes) -> bytes:
    return (bytes([0x51, 0x78, comando, 0x00]) + len(dados).to_bytes(2, "little")
            + dados + bytes([crc8(dados), 0xFF]))


def pedir_estado() -> bytes:
    return pacote(0xA3, b"\x00")


def avancar(linhas: int) -> bytes:
    return pacote(0xA1, linhas.to_bytes(2, "little"))


def linhas_de(imagem: Image.Image) -> list[bytes]:
    """Converte para linhas de 48 bytes: bit 1 = preto, bit 0 do byte = ponto mais a esquerda."""
    if imagem.width != LARGURA:
        raise ValueError(f"a imagem precisa ter {LARGURA} pontos de largura")
    if imagem.height > ALTURA_MAX:
        raise ValueError(f"imagem alta demais: {imagem.height} linhas, maximo {ALTURA_MAX}")
    pb = imagem.convert("L").point(lambda v: 255 if v < 128 else 0).convert("1", dither=Image.Dither.NONE)
    bruto = pb.tobytes()
    inverte = bytes(int(f"{i:08b}"[::-1], 2) for i in range(256))
    por_linha = LARGURA // 8
    return [bruto[i:i + por_linha].translate(inverte) for i in range(0, len(bruto), por_linha)]


def montar(imagem: Image.Image, densidade: int = 100, energia: int = 10000,
           avanco_mm: int = 12) -> bytes:
    """Mesma sequencia do Fun Print; os valores padrao sao os do modo 'claro' dele."""
    if not 1 <= densidade <= DENSIDADE_MAX:
        raise ValueError(f"densidade deve ficar entre 1 e {DENSIDADE_MAX}")
    if not 1 <= energia <= 15000:
        raise ValueError("energia deve ficar entre 1 e 15000")
    velocidade = pacote(0xBD, b"\x0a")
    partes = [
        pacote(0xF2, bytes([0x01, densidade])),
        pedir_estado(),
        pacote(0xA4, b"\x33"),                                      # qualidade 3
        pacote(0xA6, bytes.fromhex("aa551738445f5f5f44382c")),      # inicio
        pacote(0xAF, energia.to_bytes(2, "little")),
        pacote(0xBE, b"\x00"),                                      # modo imagem
        velocidade,
        *(pacote(0xA2, linha) for linha in linhas_de(imagem)),
        velocidade,
        avancar(avanco_mm * PONTOS_MM),
        pacote(0xA6, bytes.fromhex("aa55170000000000000017")),      # fim
        pedir_estado(),
    ]
    return b"".join(partes)


class Impressora:
    """Uso: async with Impressora() as p: await p.imprimir(imagem)"""

    def __init__(self, cliente=None):
        self.cliente = cliente
        self.livre = asyncio.Event()
        self.livre.set()
        self.estados: asyncio.Queue[int] = asyncio.Queue()
        self.temperatura: int | None = None
        self.recebidos: list[bytes] = []

    async def __aenter__(self):
        if self.cliente is None:
            aparelho = await BleakScanner.find_device_by_filter(
                lambda d, a: (a.local_name or d.name or "").upper().startswith(NOME), timeout=15)
            if aparelho is None:
                raise ErroImpressora(f"nao achei a {NOME}: esta ligada e desconectada do celular?")
            self.cliente = BleakClient(aparelho)
        await self.cliente.connect()
        try:
            self.escrita = self.canal(ESCRITA, "write-without-response")
            await self.cliente.start_notify(self.canal(AVISOS, "notify", "indicate"), self.ao_avisar)
        except BaseException:
            await self.cliente.disconnect()
            raise
        return self

    async def __aexit__(self, *_):
        await self.cliente.disconnect()

    def canal(self, preferido: str, *propriedades: str) -> str:
        """Usa o canal conhecido da familia; senao, o primeiro que servir, como faz o Fun Print."""
        servem = [c.uuid for s in self.cliente.services for c in s.characteristics
                  if set(propriedades) & set(c.properties)]
        if not servem:
            raise ErroImpressora(f"a impressora nao tem canal com {' ou '.join(propriedades)}")
        return preferido if preferido in servem else servem[0]

    def ao_avisar(self, _, dados: bytearray) -> None:
        d = bytes(dados)
        self.recebidos.append(d)
        if d == PAUSAR:
            self.livre.clear()
        elif d == CONTINUAR:
            self.livre.set()
        elif d[:2] == b"\x51\x78" and len(d) >= 8:
            if d[2] == 0xA3:
                self.estados.put_nowait(d[6])
            elif d[2] == 0xD3 and d[6] not in (0xFE, 0xFF):
                self.temperatura = d[6]

    async def enviar(self, dados: bytes) -> None:
        tamanho = max(20, min(self.cliente.mtu_size - 8, 120))
        for i in range(0, len(dados), tamanho):
            try:
                await asyncio.wait_for(self.livre.wait(), 30)
            except TimeoutError:
                raise ErroImpressora("a impressora pediu pausa e nao voltou") from None
            await self.cliente.write_gatt_char(self.escrita, dados[i:i + tamanho], response=False)
            await asyncio.sleep(0.03)   # mesmo intervalo do Fun Print

    async def estado(self, espera: float = 5) -> int:
        while not self.estados.empty():
            self.estados.get_nowait()
        await self.enviar(pedir_estado())
        try:
            return await asyncio.wait_for(self.estados.get(), espera)
        except TimeoutError:
            raise ErroImpressora("a impressora conectou, mas nao respondeu o estado") from None

    async def conferir(self) -> None:
        codigo = await self.estado()
        if codigo != 0x00:
            raise ErroImpressora(ESTADOS.get(codigo, f"estado desconhecido 0x{codigo:02x}"))
        if self.temperatura is not None and self.temperatura >= TEMPERATURA_MAX:
            raise ErroImpressora(f"cabeca a {self.temperatura} graus, espere esfriar")

    async def imprimir(self, imagem: Image.Image, **opcoes) -> None:
        dados = montar(imagem, **opcoes)
        await self.conferir()
        await self.enviar(dados)
        await self.esperar_fim()

    async def esperar_fim(self, limite: float = 40) -> None:
        """Pergunta o estado ate a impressora parar; desconectar antes pode cortar a etiqueta."""
        for _ in range(int(limite)):
            await asyncio.sleep(1)
            if await self.estado() != IMPRIMINDO:
                return await self.conferir()
        raise ErroImpressora("a impressora nao terminou a tempo")
