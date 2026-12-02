# 2026-12-02 — De dónde sale `queue->present` en la Legion TB323FU a 165 Hz

**Cliente:** Lenovo Legion Tab TB323FU, panel a 165 Hz. **Host:** ClueHost (display virtual a 660 Hz, sin limitador RTSS, HEVC P1 con split forzado), app "Clue Noise": ruido nativo a 165 fps exactos que cambia todos los pixels en cada frame. HEVC a 150 Mbps.
**Protocolo:** `tools/sweep.sh 120 "forceh265 150000 165"` con `CLUE_PRESENT=<variante>`, corridas alternadas. Datos en `traces/present-q2p/` (`results.txt` y una carpeta de traza por corrida).
**Estado:** investigación cerrada por decisión del usuario. El presentador queda en `default` (`ready-margin`) y no hay cambios de código. Se cortó a mitad de la tercera ronda: hay 2 corridas por variante.

## Qué se midió

Además de las métricas de siempre, cada corrida separó `queue->present` en tres partes, cruzando cada frame de la capa de video con el display frame en que se presentó (`dumpsys SurfaceFlinger --frametimeline -all`):

- **espera a SF:** desde que el buffer entra a la cola hasta que SF despierta para el display frame que lo presenta;
- **pipeline de SF:** desde que SF despierta hasta la presentación que planificó;
- **atraso contra el plan:** presentación real menos presentación planificada.

La variante `asap` es solo de diagnóstico y no quedó en el código. Cada frame va al primer vsync que todavía alcanza, sin margen ni seguimiento de la cadencia del host. Sirve para ver el piso de la espera y cuánto cuesta la política. Los parches quedaron en la carpeta de notas de la sesión.

## Resultados

| Corrida | Intervalos de 1 vsync (SF) | sd | queue→present p50 / p99 | Espera a SF p50 | Pipeline de SF | Completo→pantalla p50 / p99 | Captura→pantalla (prog.) p50 |
|---|---|---|---|---|---|---|---|
| default-1 | 99,7% | 0,32 ms | 17,13 / 22,28 | 6,66 | 10,50 | 19,76 / 23,63 | 25,60 |
| default-2 | 99,6% | 0,41 ms | 17,18 / 22,93 | 6,62 | 10,50 | 19,90 / 23,59 | 27,97 |
| ready-1 | 99,1% | 1,10 ms | 16,07 / 69,23 | 5,54 | 10,50 | 18,31 / 22,16 | 25,98 |
| ready-2 | 99,6% | 1,08 ms | 16,20 / 21,39 | 5,74 | 10,50 | 18,27 / 21,87 | 24,68 |
| asap-1 | 86,4% | 2,14 ms | 13,91 / 420* | 3,76 | 10,50 | 16,36 / 20,16 | 23,21 |
| asap-2 | 86,0% | 2,39 ms | 14,01 / 424* | 3,82 | 10,50 | 16,11 / 20,47 | 25,79 |

(ms. En las 6 corridas el atraso contra el plan fue 0,00 ms en p50 y p99, y SF clasificó el 100% de los frames de video como `Jank Type: None`. \*El p99 de `asap` sale de unos pocos frames que la herramienta asocia con un display frame equivocado cuando un buffer reemplaza a otro en el mismo vsync. No se investigó más.)

| Variante | queue→present p50 (media) | Espera a SF p50 | Intervalos irregulares |
|---|---|---|---|
| default (`ready-margin`) | 17,2 ms | 6,6 ms | 0,3–0,4% |
| ready | 16,1 ms | 5,6 ms | 0,4–0,9%, sd ~1,1 ms |
| asap | 14,0 ms | 3,8 ms | **~14%** |

## Lectura

- **El pipeline de SF es fijo: 10,50 ms.** Es `debug.sf.late.sf.duration` = 10500000. La app no lo puede cambiar: es una propiedad del sistema que SF lee al arrancar. Las duraciones *early* y *earlyGl* también son de 10,5 ms, así que tampoco cambiaría si hubiera composición por GPU.
- **SF nunca presenta tarde.** El atraso contra el plan es 0 en todas las corridas: no hay frames perdidos por SF ni por HWC.
- **La capa de video ya va por overlay de HWC** (`composition=DEVICE` en SDM): no hay composición por GPU que evitar.
- **Lo único variable es la espera antes de que SF despierte.** Con `default`, el presentador retiene el frame unos 6,6 ms en p50.
  - El piso es `asap`, ~3,8 ms. Es media vsync en promedio, por el batido entre la fase de captura del host y el vsync del panel.
  - `default` agrega ~2,8 ms sobre ese piso (margen p99 + 1,5 ms de seguridad). Se ve en `queue->present` (17,2 contra 14,0) y en completo→pantalla (19,8 contra 16,2).
- **`asap` baja ~3 ms, pero rompe la cadencia:** ~14% de intervalos de 2 vsyncs, contra 0,3–0,4%. No sirve como default.
- **`ready` baja ~1 ms** contra `default`, con más irregularidad (sd ~1,1 ms contra 0,3–0,4 ms). Coincide con lo medido el 2026-11-13.
- **captura→pantalla varía mucho entre corridas de la misma variante** (25,6 contra 28,0 en `default`), porque captura→completo cambió de 5,4 a 9,9 ms de p50 entre corridas (host/red). Para comparar presentadores, `queue->present` y completo→pantalla son métricas más limpias.

## Qué queda para bajar este tramo

- **~3,8 ms de batido:** solo se elimina si el host captura en fase con el vsync del panel. Eso es una extensión del host (el reporte de la fase de vsync), no algo del cliente.
- **10,5 ms de SF:** es configuración del sistema. Un playback tunelizado lo saltearía, pero los decoders de la tablet no declaran `tunneled-playback` (`/vendor/etc/media_codecs*.xml`).
- **~2,8 ms de margen del presentador:** es el precio de la cadencia limpia de `ready-margin`, y el usuario decidió mantenerlo.
- **No se probaron**, por el cierre de la investigación: categoría de frame rate, `GameManager` y modos de juego de Lenovo, menos buffers en la `BufferQueue`, ni ajustes finos de seguridad o percentil del presentador. El decoder ya tiene `KEY_LOW_LATENCY`, operating-rate máximo, prioridad realtime y las claves de baja latencia de Qualcomm.

## Límites

- Dos corridas de 120 s por variante, una red y un contenido.
- La separación de `queue->present` usa el "Expected start" del display frame como hora en que SF despierta. El "Last latch time" de las capas cae ~0,5 ms después.
