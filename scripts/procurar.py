"""Lista os aparelhos Bluetooth LE por perto. Só escuta: não conecta em nada."""
import asyncio
import sys

from bleak import BleakScanner

SEGUNDOS = 8


async def main() -> None:
    achados = await BleakScanner.discover(timeout=SEGUNDOS, return_adv=True)
    print(f"{len(achados)} aparelhos em {SEGUNDOS}s")
    for aparelho, anuncio in sorted(achados.values(), key=lambda x: -x[1].rssi):
        nome = anuncio.local_name or aparelho.name
        if not nome and "--todos" not in sys.argv:
            continue
        servicos = ", ".join(u[4:8] if u.endswith("-0000-1000-8000-00805f9b34fb") else u
                             for u in anuncio.service_uuids)
        print(f"{anuncio.rssi:>4} dBm  {aparelho.address}  {nome or '(sem nome)'}  [{servicos}]")


asyncio.run(main())
