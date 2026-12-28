# SPDX-License-Identifier: GPL-3.0-or-later
"""python -m unittest test_mcp: conversa com o servidor MCP sem usar a impressora."""
import json
import subprocess
import sys
import unittest
from pathlib import Path
from unittest import mock

import mcp_pd01
from etiqueta import interpretar, montar_etiqueta
from pd01 import ErroImpressora


def chamar(nome, **args):
    return mcp_pd01.responder({"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": nome, "arguments": args}})["result"]


class TesteMcp(unittest.TestCase):
    def test_conversa(self):
        pedidos = [{"id": 1, "method": "initialize", "params": {"protocolVersion": "2025-06-18"}},
                   {"method": "notifications/initialized"}, {"id": 2, "method": "tools/list"},
                   {"id": 3, "method": "tools/call", "params": {"name": "ver_previa", "arguments": {"texto": "Pão"}}},
                   {"id": 4, "method": "nada"}]
        entrada = "".join(json.dumps({"jsonrpc": "2.0", **p}, ensure_ascii=False) + "\n" for p in pedidos)
        r = subprocess.run([sys.executable, "-B", str(Path(__file__).with_name("mcp_pd01.py"))],
                           input=entrada.encode(), capture_output=True, timeout=30)
        saida = [json.loads(l) for l in r.stdout.decode().splitlines()]
        self.assertEqual([s["id"] for s in saida], [1, 2, 3, 4], r.stderr.decode())
        self.assertEqual(saida[0]["result"]["protocolVersion"], "2025-06-18")
        self.assertEqual(len(saida[1]["result"]["tools"]), 3)
        self.assertEqual(saida[2]["result"]["content"][0]["type"], "image")
        self.assertEqual(saida[3]["error"]["code"], -32601)

    def test_imprime_uma_vez(self):
        with mock.patch.object(mcp_pd01, "imprimir", mock.AsyncMock()) as falsa:
            self.assertNotIn("isError", chamar("ver_previa", texto="a"))
            falsa.assert_not_called()
            self.assertNotIn("isError", chamar("imprimir_etiqueta", texto="a", comprimento_mm=30))
            falsa.assert_called_once()
            self.assertEqual(falsa.call_args[0][0].size, (384, 240))
            falsa.side_effect = ErroImpressora("sem papel")
            r = chamar("imprimir_etiqueta", texto="a")
            self.assertTrue(r["isError"])
            self.assertIn("sem papel", r["content"][0]["text"])

    def test_erros(self):
        for args in ({}, {"texto": "a", "comprimento_mm": 500}, {"foto": "nao-existe.jpg"}, {"texto": "a" * 200}):
            self.assertTrue(chamar("ver_previa", **args)["isError"], args)

    def test_markdown(self):
        """Os mesmos casos de web/testar.mjs."""
        linhas = interpretar("# Compras\n- [ ] leite\n[x] pão\n- ovos\n12) sal\n28/12\n**arroz**\n-5 graus\n- [ ]")
        self.assertEqual(" ".join("|".join(l) for l in linhas), "titulo||Compras tarefa||leite tarefa|x|pão item||ovos "
                         "numero|12.|sal texto||28/12 texto||arroz texto||-5 graus tarefa||")
        self.assertLessEqual(montar_etiqueta("- [ ] a\n" * 6).height, 800)


if __name__ == "__main__":
    unittest.main()
