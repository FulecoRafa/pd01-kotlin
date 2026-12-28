# pd01-kotlin

Biblioteca Kotlin para imprimir na **PD01**, uma impressora térmica Bluetooth do tipo "cat printer",
sem o app Fun Print. Vem com um app de etiquetas de cozinha para Android e outro para Windows.

Projeto pessoal, pequeno e sem vínculo com o fabricante. Testado em uma única PD01.

## Baixar o app de etiquetas

- **Android 8 ou mais novo:** [Etiquetas.apk](https://github.com/FulecoRafa/pd01-kotlin/releases/latest/download/Etiquetas.apk)
- **Windows 10 ou 11:** [Etiquetas.exe](https://github.com/FulecoRafa/pd01-kotlin/releases/latest/download/Etiquetas.exe)

Digite o texto, ponha uma foto ou desenhe por cima se quiser, escolha o comprimento e imprima. A
impressora atende um aparelho por vez: se ela não aparecer, feche o app nos outros.

O texto aceita um markdown bem simples: `# título`, `- item`, `1. numerado`, `- [ ] tarefa` e
`- [x] tarefa feita`. As fotos saem em preto e branco, com os cinzas feitos de pontinhos.

O Android e o Windows avisam que o app é de um desenvolvedor desconhecido, porque ele não passou por
loja nem tem certificado pago. No Windows: *Mais informações* → *Executar assim mesmo*. No Android,
permita a instalação pelo navegador; em alguns celulares é preciso antes liberar apps não verificados
nas opções do desenvolvedor, o que pode levar um dia.

## Usar a biblioteca

Baixe `pd01.aar` na [página de versões](https://github.com/FulecoRafa/pd01-kotlin/releases) ou copie o
módulo [`android/impressora`](android/impressora). Ela precisa de `kotlinx-coroutines-android`.

```kotlin
val impressora = Impressora(context)   // peça antes BLUETOOTH_SCAN e BLUETOOTH_CONNECT

impressora.conectar()
impressora.imprimir(pontos)            // BooleanArray, 384 pontos por linha, true = preto
impressora.desconectar()
```

As funções são `suspend` e lançam `ErroImpressora` com uma mensagem pronta para mostrar: sem papel,
quente demais, bateria fraca, conexão perdida. O protocolo está em [PROTOCOLO.md](PROTOCOLO.md).

## Imprimir pelo Claude (MCP)

`scripts/mcp_pd01.py` é um servidor MCP local, só para Windows com Bluetooth. Ele oferece três ações:
`ver_previa`, `imprimir_etiqueta` e `estado_impressora`. Não abre porta de rede. Com `bleak` e
`pillow` instalados:

```
claude mcp add --scope user pd01 -- python C:\caminho\scripts\mcp_pd01.py
```

## Compilar

- Android: `./gradlew :app:assembleDebug` dentro de `android/`, com JDK 17+ e o Android SDK 37.
- Windows: `windows/compilar.ps1`, que usa o compilador já incluído no Windows.
- Web: `web/index.html` é a mesma página usada pelo programa do Windows; abra no Chrome ou no Edge.

Testes sem impressora: `./gradlew testDebugUnitTest`, `python -m unittest` em
`scripts/` (com `bleak` e `pillow`) e `node web/testar.mjs`.

## Limitações

- Traços horizontais longos e áreas muito pretas saem apagados.
- A impressora nem sempre informa a temperatura; evite imprimir muitas etiquetas seguidas.

## Projetos parecidos

[yeicor/pd01printer](https://github.com/yeicor/pd01printer) (web),
[TiMini-Print](https://github.com/Dejniel/TiMini-Print) (Python, muitos modelos) e
[OpenThermalPrint](https://github.com/OLEGator-Screb/OpenThermalPrint) (app Android).

## Licença

[GPL-3.0-or-later](LICENSE)
