# SPDX-License-Identifier: GPL-3.0-or-later
"""Imprime na PD01 pelo PC, sem o Fun Print.

  python imprimir.py estado             conecta e mostra o estado, sem gastar papel
  python imprimir.py teste              imprime o padrao de teste (uns 4 cm)
  python imprimir.py teste --previa x.png   so gera a imagem, sem impressora
"""
import argparse
import asyncio
import sys

from PIL import Image, ImageDraw, ImageFont

from pd01 import ESTADOS, LARGURA, PONTOS_MM, ErroImpressora, Impressora


def padrao_de_teste() -> Image.Image:
    """Moldura, texto com acentos, regua de 1 cm e tons: mostra corte, espelhamento e escala."""
    im = Image.new("L", (LARGURA, 34 * PONTOS_MM), 255)
    d = ImageDraw.Draw(im)
    d.rectangle((0, 0, LARGURA - 1, im.height - 1), outline=0, width=2)
    grande, media = (ImageFont.truetype("arialbd.ttf", t) for t in (52, 26))
    d.text((14, 8), "Feijão", font=grande, fill=0)
    d.text((14, 72), "ESQUERDA", font=media, fill=0)
    d.text((LARGURA - 14, 72), "DIREITA", font=media, fill=0, anchor="ra")
    d.text((14, 106), "áéíóú ãõ ç 0123456789", font=media, fill=0)
    y = 160
    for cm in range(5):
        x = 32 + cm * 10 * PONTOS_MM
        d.line((x, y, x, y + 24), fill=0, width=2)
    d.line((32, y + 12, 32 + 40 * PONTOS_MM, y + 12), fill=0, width=2)
    d.text((14, 190), "4 cm entre as pontas", font=media, fill=0)
    for i, passo in enumerate((8, 4, 2)):
        for px in range(14 + i * 120, 124 + i * 120):
            for py in range(230, 260):
                if px % passo == 0 and py % passo == 0:
                    im.putpixel((px, py), 0)
    return im


async def executar(args) -> None:
    async with Impressora() as p:
        try:
            if args.acao == "estado":
                codigo = await p.estado()
                print("canal:", p.escrita[4:8], "| MTU:", p.cliente.mtu_size)
                print("estado:", ESTADOS.get(codigo, f"desconhecido 0x{codigo:02x}"))
            else:
                await p.imprimir(padrao_de_teste(), densidade=args.densidade)
                print("impressao terminada")
        finally:
            print("temperatura:", p.temperatura if p.temperatura is not None else "nao informada")
            print("respostas:", *(r.hex() for r in p.recebidos), sep="\n  ")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("acao", choices=["estado", "teste"])
    ap.add_argument("--densidade", type=int, default=100)
    ap.add_argument("--previa", metavar="PNG")
    args = ap.parse_args()
    if args.previa:
        padrao_de_teste().save(args.previa)
        return 0
    try:
        asyncio.run(executar(args))
    except ErroImpressora as e:
        print("ERRO:", e, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
