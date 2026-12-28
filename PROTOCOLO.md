# Protocolo da PD01

Fonte: código do Fun Print 8.12.15 (`com.fun.mxw`), lido em 28/12/2026.
Conexão, estado e envio confirmados na impressora real em 28/12/2026, pelo PC.
Papel conferido por foto: orientação, acentos e largura corretos. O app Android e a página web
também imprimiram na impressora real, com o serviço `ae30`. Itens marcados com (?) são dedução.

## Identificação
- Nome Bluetooth: `PD01`, Bluetooth LE, sem pareamento.
- No app: modelo `V5G`, impressão tratada como `GT02`, densidade tratada como `MX11`.
- 384 pontos por linha, tabela do app diz 200 dpi (8 pontos por mm).

## Conexão
- O app usa o primeiro canal com escrita sem resposta e o primeiro com notificação.
  Na PD01 a escrita é `ae01`, confirmado; o MTU negociado com o PC foi 248.
- Blocos de MTU - 8 bytes, 30 ms entre eles.
- Pausa: `5178ae0101001070ff`. Continuar: `5178ae0101000000ff`.

## Pacote
`51 78 | comando | 00 | tamanho (2 bytes, little endian) | dados | CRC8 dos dados | FF`

CRC8: polinômio 0x07, valor inicial 0.

## Comandos usados
| Comando | Dados | Função |
|---|---|---|
| F2 | `01` + densidade | Densidade. Fun Print: 100 claro, 130 médio, 150 escuro |
| A3 | `00` | Pede o estado |
| A4 | `33` | Qualidade (31 a 35) |
| A6 | `aa551738445f5f5f44382c` | Início |
| AF | energia, 2 bytes LE | Energia. Fun Print: 10000 a 20000 |
| BE | `00` | Modo imagem (`01` = texto) |
| BD | `0a` | Velocidade |
| A2 | 48 bytes | Uma linha; bit 1 = preto, bit 0 = ponto mais à esquerda |
| A1 | linhas, 2 bytes LE | Avança o papel |
| A6 | `aa55170000000000000017` | Fim |

Ordem: F2, A3, A4, A6 início, AF, BE, BD, linhas A2, BD, A1, A6 fim, A3.

## Respostas
- `A3`: 00 pronta, 80 imprimindo (?), 01 ou 09 sem papel, 04 ou D2 quente demais, 08 bateria fraca.
  Vem com 3 bytes, por exemplo `00 01 ab`; os dois últimos variam e parecem ser a leitura do
  sensor de papel (?).
- `D3`: temperatura em graus; FE e FF são erro de leitura. **Não apareceu no primeiro teste**,
  então a trava de 60 graus do script só funciona se a impressora mandar esse aviso.

## Temperatura
O controle de aquecimento está em parte no app: a partir de 50 graus o Fun Print reduz a
densidade, chegando a 80 acima de 75 graus. Nosso script limita a densidade a 130 e a
energia a 15000, e não começa a imprimir a partir de 60 graus. O app Android precisa manter
uma proteção assim.

## Resultado no papel (densidade 100, energia 10000)
- Texto nítido e preto. Pontos isolados aparecem bem.
- **Linhas com muitos pontos pretos saem apagadas na largura toda.** Na régua, com 326 de 384
  pontos acesos, até os trechos verticais que cruzam essa linha falharam. A borda de baixo da
  moldura também saiu fraca. Causa provável: falta de energia para aquecer tantos pontos juntos (?).
- Para o desenho das etiquetas: evitar traços horizontais cheios e fundos pretos, ou usar
  tracejado. Ainda não testado: densidade 130 ou energia maior.
