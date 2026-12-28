# SPDX-License-Identifier: GPL-3.0-or-later
"""Servidor MCP local (stdio): deixa o Claude deste computador imprimir na PD01. Nao abre porta de rede."""
import asyncio
import base64
import io
import json
import sys

from etiqueta import montar_etiqueta
from pd01 import ESTADOS, PONTOS_MM, ErroImpressora, Impressora

VERSOES = ("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05")
ETIQUETA = {
    "type": "object",
    "properties": {
        "texto": {"type": "string", "description": "Texto da etiqueta. Aceita markdown simples, uma marca por linha: "
                  "'# titulo', '- item', '1. numerado', '- [ ] tarefa', '- [x] feita'. A letra se ajusta sozinha."},
        "comprimento_mm": {"type": "integer", "minimum": 10, "maximum": 100,
                           "description": "Comprimento do papel. Sem ele, escolhe um que deixe a letra legivel."},
        "foto": {"type": "string", "description": "Caminho completo de uma imagem neste computador, impressa em preto e branco."},
    },
}
FERRAMENTAS = [
    {"name": "imprimir_etiqueta", "description": "Imprime UMA etiqueta de verdade na impressora termica PD01 (papel de 48 mm). "
     "Use so quando a pessoa pedir para imprimir. Se der erro, nao repita sem avisar: parte pode ter saido no papel.",
     "inputSchema": ETIQUETA, "annotations": {"readOnlyHint": False, "destructiveHint": False, "idempotentHint": False}},
    {"name": "ver_previa", "description": "Mostra como a etiqueta vai sair, sem imprimir nem usar a impressora.",
     "inputSchema": ETIQUETA, "annotations": {"readOnlyHint": True}},
    {"name": "estado_impressora", "description": "Diz se a PD01 esta ligada, livre e com papel, sem imprimir.",
     "inputSchema": {"type": "object", "properties": {}}, "annotations": {"readOnlyHint": True}},
]


async def imprimir(imagem) -> None:
    async with Impressora() as p:
        await p.imprimir(imagem)


async def estado() -> str:
    async with Impressora() as p:
        codigo = await p.estado()
        return ESTADOS.get(codigo, f"estado desconhecido 0x{codigo:02x}")


def chamar(nome: str, args: dict) -> list[dict]:
    if nome == "estado_impressora":
        return [{"type": "text", "text": "Impressora: " + asyncio.run(estado())}]
    imagem = montar_etiqueta(args.get("texto") or "", args.get("comprimento_mm"), args.get("foto"))
    tamanho = f"48 x {imagem.height // PONTOS_MM} mm"
    if nome == "ver_previa":
        png = io.BytesIO()
        imagem.save(png, "PNG")
        return [{"type": "image", "data": base64.b64encode(png.getvalue()).decode(), "mimeType": "image/png"},
                {"type": "text", "text": f"Previa de {tamanho}. Nada foi impresso."}]
    asyncio.run(imprimir(imagem))
    return [{"type": "text", "text": f"Etiqueta de {tamanho} impressa."}]


def responder(pedido: dict) -> dict | None:
    """Devolve a resposta, ou None para avisos, que nao tem resposta."""
    if "id" not in pedido or "method" not in pedido:
        return None
    metodo, params = pedido["method"], pedido.get("params") or {}
    if metodo == "initialize":
        versao = params.get("protocolVersion")
        resultado = {"protocolVersion": versao if versao in VERSOES else VERSOES[0], "capabilities": {"tools": {}},
                     "serverInfo": {"name": "pd01", "title": "Impressora de etiquetas", "version": "0.1"}}
    elif metodo == "ping":
        resultado = {}
    elif metodo == "tools/list":
        resultado = {"tools": FERRAMENTAS}
    elif metodo == "tools/call" and params.get("name") in [f["name"] for f in FERRAMENTAS]:
        try:
            resultado = {"content": chamar(params["name"], params.get("arguments") or {})}
        except Exception as e:   # o Claude precisa ler o motivo; o servidor continua de pe
            motivo = str(e) if isinstance(e, ErroImpressora) else f"{type(e).__name__}: {e}"
            resultado = {"content": [{"type": "text", "text": "Nao deu certo: " + motivo}], "isError": True}
    else:
        return {"jsonrpc": "2.0", "id": pedido["id"], "error": {"code": -32601, "message": f"desconhecido: {metodo}"}}
    return {"jsonrpc": "2.0", "id": pedido["id"], "result": resultado}


def main() -> None:
    sys.stdin.reconfigure(encoding="utf-8")
    sys.stdout.reconfigure(encoding="utf-8", newline="\n")
    for linha in sys.stdin:
        if not linha.strip():
            continue
        try:
            resposta = responder(json.loads(linha))
        except json.JSONDecodeError:
            resposta = {"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": "JSON invalido"}}
        if resposta:
            print(json.dumps(resposta, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    main()
