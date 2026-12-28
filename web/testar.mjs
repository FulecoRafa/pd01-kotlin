// SPDX-License-Identifier: GPL-3.0-or-later
// node testar.mjs: confere o protocolo e a conexao da pagina contra scripts/pd01.py, sem impressora.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const raiz = fileURLToPath(new URL('..', import.meta.url));
const html = readFileSync(new URL('index.html', import.meta.url), 'utf8');
const bloco = id => html.match(new RegExp(`<script id="${id}">([\\s\\S]*?)</script>`))[1];
const { montar, pedirEstado, pacote, Impressora, hex } =
  new Function(bloco('protocolo') + bloco('conexao') + 'return { montar, pedirEstado, pacote, Impressora, hex };')();

// Mesma imagem nos dois lados: tem que dar os mesmos bytes.
const pontos = Uint8Array.from({ length: 384 * 40 }, (_, i) => (i * 7 + (i >> 5)) % 5 === 0 ? 1 : 0);
const py = execFileSync(`${raiz}.venv/Scripts/python.exe`, ['-B', '-c', `
import sys; sys.path.insert(0, 'scripts')
from PIL import Image; import pd01
im = Image.new('L', (384, 40)); im.putdata([0 if (i*7+(i>>5))%5==0 else 255 for i in range(384*40)])
print(pd01.montar(im).hex())`], { cwd: raiz, encoding: 'utf8' }).trim();
assert.equal(hex(montar(pontos)), py);
assert.throws(() => montar(pontos, 200));

function falsa(estados) {
  const p = new Impressora(() => {}), escritos = [];
  p.escrita = { async writeValueWithoutResponse(d) {
    escritos.push(...d);
    if (hex(d) === hex(pedirEstado())) p.receber(Uint8Array.from(pacote(0xA3, [estados.length > 1 ? estados.shift() : estados[0], 1, 0xAB])));
    if (escritos.length === 129) { p.receber(Uint8Array.from(Buffer.from('5178ae0101001070ff', 'hex')));
      setTimeout(() => p.receber(Uint8Array.from(Buffer.from('5178ae0101000000ff', 'hex'))), 100); }
    else assert.equal(p.pausada, false);
  } };
  return { p, escritos };
}
await Promise.all([
  (async () => { const { p, escritos } = falsa([0, 0x80, 0]); await p.imprimir(pontos); assert.ok(hex(escritos).includes(py)); })(),
  (async () => { const { p, escritos } = falsa([1]); await assert.rejects(p.imprimir(pontos), /sem papel/); assert.equal(escritos.length, 9); })(),
]);
console.log('ok: bytes iguais aos do Python, pausa, espera e falta de papel');
