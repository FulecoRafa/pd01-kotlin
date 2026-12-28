# SPDX-License-Identifier: GPL-3.0-or-later
"""Testes sem impressora: python -m unittest test_pd01"""
import unittest
from types import SimpleNamespace as N

from PIL import Image

import pd01
from imprimir import padrao_de_teste


def separar(dados: bytes) -> list[tuple[int, bytes]]:
    """Le os pacotes de volta, conferindo cabecalho, CRC e rodape."""
    saida, i = [], 0
    while i < len(dados):
        assert dados[i:i + 2] == b"\x51\x78", f"cabecalho errado em {i}"
        n = int.from_bytes(dados[i + 4:i + 6], "little")
        corpo = dados[i + 6:i + 6 + n]
        assert dados[i + 6 + n] == pd01.crc8(corpo) and dados[i + 7 + n] == 0xFF
        saida.append((dados[i + 2], corpo))
        i += 8 + n
    return saida


class ClienteFalso:
    mtu_size = 185
    services = [N(characteristics=[N(uuid="outro", properties=["read", "write-without-response"])]),
                N(characteristics=[N(uuid=pd01.ESCRITA, properties=["write-without-response"]),
                                   N(uuid=pd01.AVISOS, properties=["notify"])])]

    def __init__(self, estado=0x00, pausar_apos=None, ocupada_por=0):
        self.ocupada_por = ocupada_por
        self.estado, self.pausar_apos, self.escritos, self.ligado = estado, pausar_apos, [], False
        self.escritas_na_pausa = 0
        self.pausado = False

    async def connect(self): self.ligado = True
    async def disconnect(self): self.ligado = False
    async def start_notify(self, _, f): self.avisar = lambda h: f(None, bytearray.fromhex(h))

    async def write_gatt_char(self, canal, dados, response):
        assert canal == pd01.ESCRITA
        import asyncio
        self.escritas_na_pausa += self.pausado
        self.escritos.append(bytes(dados))
        if bytes(dados) == pd01.pedir_estado():
            imprimiu, estado = len(self.escritos) > 2, self.estado
            if imprimiu and self.ocupada_por:
                self.ocupada_por, estado = self.ocupada_por - 1, pd01.IMPRIMINDO
            self.avisar(pd01.pacote(0xA3, bytes([estado, 0x01, 0xAB])).hex())
        if self.pausar_apos and len(self.escritos) == self.pausar_apos:
            self.pausado = True
            self.avisar(pd01.PAUSAR.hex())

            def voltar():
                self.pausado = False
                self.avisar(pd01.CONTINUAR.hex())
            asyncio.get_running_loop().call_later(0.2, voltar)


class Pacotes(unittest.TestCase):
    def test_iguais_aos_do_fun_print(self):
        for feito, do_app in [
            (pd01.pedir_estado(), "5178a30001000000ff"),
            (pd01.avancar(48), "5178a10002003000f9ff"),
            (pd01.avancar(16), "5178a1000200100057ff"),
            (pd01.pacote(0xA4, b"\x33"), "5178a400010033" + "99ff"),
            (pd01.pacote(0xA4, b"\x34"), "5178a4000100348cff"),
            (pd01.pacote(0xBD, b"\x19"), "5178bd000100194fff"),
            (pd01.pacote(0xA6, bytes.fromhex("aa551738445f5f5f44382c")), "5178a6000b00aa551738445f5f5f44382ca1ff"),
            (pd01.pacote(0xA6, bytes.fromhex("aa55170000000000000017")), "5178a6000b00aa5517000000000000001711ff"),
        ]:
            self.assertEqual(feito.hex(), do_app)

    def test_imagem_ida_e_volta(self):
        im = padrao_de_teste()
        linhas = [c for cmd, c in separar(pd01.montar(im)) if cmd == 0xA2]
        self.assertEqual(len(linhas), im.height)
        for y, linha in enumerate(linhas):
            for x in range(pd01.LARGURA):
                preto = bool(linha[x // 8] >> (x % 8) & 1)
                self.assertEqual(preto, im.getpixel((x, y)) < 128, (x, y))

    def test_limites(self):
        branca = Image.new("L", (384, 8), 255)
        for ruim in (dict(densidade=200), dict(densidade=0), dict(energia=60000)):
            with self.assertRaises(ValueError):
                pd01.montar(branca, **ruim)
        for tam in ((300, 8), (384, 5000)):
            with self.assertRaises(ValueError):
                pd01.montar(Image.new("L", tam, 255))


class Conexao(unittest.IsolatedAsyncioTestCase):
    im = Image.new("L", (384, 40), 0)

    async def test_envia_tudo_e_respeita_pausa(self):
        c = ClienteFalso(pausar_apos=5)
        async with pd01.Impressora(c) as p:
            await p.imprimir(self.im)
        self.assertFalse(c.ligado)
        self.assertEqual(c.escritas_na_pausa, 0)
        self.assertIn(pd01.montar(self.im), b"".join(c.escritos))
        self.assertLessEqual(max(map(len, c.escritos)), 120)

    async def test_espera_terminar(self):
        c = ClienteFalso(ocupada_por=2)
        async with pd01.Impressora(c) as p:
            await p.imprimir(self.im)
        self.assertEqual(c.ocupada_por, 0)

    async def test_sem_papel_nao_imprime(self):
        c = ClienteFalso(estado=0x01)
        with self.assertRaisesRegex(pd01.ErroImpressora, "sem papel"):
            async with pd01.Impressora(c) as p:
                await p.imprimir(self.im)
        self.assertEqual(c.escritos, [pd01.pedir_estado()])
        self.assertFalse(c.ligado)


if __name__ == "__main__":
    unittest.main()
