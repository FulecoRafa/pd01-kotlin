# SPDX-License-Identifier: GPL-3.0-or-later
"""Monta a imagem da etiqueta com as mesmas regras de web/index.html: markdown simples e foto pontilhada."""
import re

from PIL import Image, ImageDraw, ImageFont, ImageOps

from pd01 import LARGURA, PONTOS_MM, ErroImpressora

MARGEM = 12
PARTE_TEXTO = 0.35   # com foto, o texto fica no alto e a foto embaixo
LETRA_BOA = 44       # sem comprimento pedido, cresce a etiqueta ate a letra chegar aqui
TITULO = re.compile(r"^\s*#{1,3}\s+(.*)")
MARCA = re.compile(r"^\s*(?:(?:[-*+]\s*)?\[([ xX])\](?:\s+|$)|([-*+])\s+|(\d+)[.)]\s+)")


def interpretar(texto: str) -> list[tuple[str, str, str]]:
    """Separa cada linha em (tipo, marca, texto)."""
    linhas = []
    for linha in texto.replace("**", "").split("\n"):
        if t := TITULO.match(linha):
            linhas.append(("titulo", "", t[1]))
        elif m := MARCA.match(linha):
            resto = linha[m.end():]
            if m[1]:
                linhas.append(("tarefa", m[1].strip(), resto))
            else:
                linhas.append(("item", "", resto) if m[2] else ("numero", m[3] + ".", resto))
        else:
            linhas.append(("texto", "", linha))
    return linhas


def quebrar(texto, fonte, largura):
    linhas, atual = [], ""
    for palavra in texto.split():
        if fonte.getlength(palavra) > largura:
            return None
        junto = f"{atual} {palavra}".strip()
        if fonte.getlength(junto) <= largura:
            atual = junto
        else:
            linhas.append(atual)
            atual = palavra
    return linhas + [atual]


def dispor(partes, t):
    """Quebra o texto na letra de tamanho t; None se alguma palavra nao cabe."""
    tem_lista = any(p[0] in ("tarefa", "item", "numero") for p in partes)
    prontas = []
    for tipo, marca, texto in partes:
        tam = t * 1.3 if tipo == "titulo" else t
        fonte = ImageFont.truetype("arialbd.ttf", tam)
        recuo = {"tarefa": tam * 1.1, "item": tam * .7, "numero": fonte.getlength(marca) + tam * .3}.get(tipo, 0)
        linhas = quebrar(texto, fonte, LARGURA - 2 * MARGEM - recuo)
        if linhas is None:
            return None
        for i, linha in enumerate(linhas):
            prontas.append((tipo if i == 0 else "", marca, linha, fonte, tam, recuo, tipo == "titulo" or not tem_lista))
    return prontas


def encaixar(texto, altura):
    """Maior letra que cabe: (tamanho, linhas), ou None."""
    partes = interpretar(texto)
    for t in range(160, 17, -2):
        linhas = dispor(partes, t)
        if linhas and sum(l[4] for l in linhas) * 1.15 <= altura - 2 * MARGEM:
            return t, linhas
    return None


def escrever(d, linhas, altura):
    y = (altura - sum(l[4] for l in linhas) * 1.15) / 2
    for tipo, marca, texto, fonte, tam, recuo, centro in linhas:
        meio = y + tam * .575
        base = meio + tam * .36
        x = (LARGURA - fonte.getlength(texto)) / 2 if centro else MARGEM + recuo
        d.text((x, base), texto, font=fonte, fill=0, anchor="ls")
        if tipo == "numero":
            d.text((MARGEM, base), marca, font=fonte, fill=0, anchor="ls")
        elif tipo == "item":
            d.circle((MARGEM + tam * .25, meio), tam * .13, fill=0)
        elif tipo == "tarefa":
            lado, grossura = tam * .72, max(2, round(tam * .08))
            x0, y0 = MARGEM + tam * .06, meio - lado / 2
            d.rounded_rectangle((x0, y0, x0 + lado, y0 + lado), grossura, outline=0, width=grossura)
            if marca:
                d.line([(x0 + lado * a, y0 + lado * b) for a, b in ((.22, .52), (.43, .74), (.8, .26))],
                       fill=0, width=grossura, joint="curve")
        y += tam * 1.15


def pontilhar(foto, largura, altura):
    """Reduz a foto e troca os cinzas por pontinhos (Floyd-Steinberg), clareando um pouco para o papel termico."""
    foto = ImageOps.exif_transpose(foto).convert("RGBA")
    fundo = Image.new("RGBA", foto.size, "white")
    cinza = ImageOps.contain(Image.alpha_composite(fundo, foto).convert("L"), (largura, altura), Image.Resampling.LANCZOS)
    return cinza.point(lambda v: round(35 + 220 * (v / 255) ** .8)).convert("1").convert("L")


def montar_etiqueta(texto: str = "", comprimento_mm: int | None = None, foto: str | None = None) -> Image.Image:
    texto = texto.replace("\r\n", "\n").strip()
    if not texto and not foto:
        raise ErroImpressora("a etiqueta esta vazia: mande um texto, uma foto ou os dois")
    if comprimento_mm is not None and not 10 <= comprimento_mm <= 100:
        raise ErroImpressora("o comprimento deve ficar entre 10 e 100 mm")
    imagem = None
    if foto:
        try:
            imagem = Image.open(foto)
            imagem.load()
        except OSError as e:
            raise ErroImpressora(f"nao consegui abrir a foto {foto}: {e}") from None
    parte = PARTE_TEXTO if imagem and texto else 1
    if comprimento_mm is None and imagem:
        w, h = ImageOps.exif_transpose(imagem).size
        comprimento_mm = min(100, max(10, round(48 * h / w / (1 - PARTE_TEXTO if texto else 1) / 5) * 5))
    opcoes = [comprimento_mm] if comprimento_mm else range(20, 101, 5)
    encaixe = None
    for mm in opcoes:
        altura = mm * PONTOS_MM
        if not texto:
            break
        encaixe = encaixar(texto, round(altura * parte))
        if encaixe and encaixe[0] >= LETRA_BOA:
            break
    if texto and not encaixe:
        raise ErroImpressora("o texto nao cabe: aumente o comprimento ou encurte o texto")
    im = Image.new("L", (LARGURA, altura), 255)
    if encaixe:
        escrever(ImageDraw.Draw(im), encaixe[1], round(altura * parte))
    if imagem:
        topo = round(altura * parte) if texto else 0
        pontos = pontilhar(imagem, LARGURA, altura - topo)
        im.paste(pontos, ((LARGURA - pontos.width) // 2, topo + (altura - topo - pontos.height) // 2))
    return im.point(lambda v: 0 if v < 128 else 255)
