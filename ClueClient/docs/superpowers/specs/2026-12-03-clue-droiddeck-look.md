# Clue con el lenguaje visual de DroidDeck

Fecha: 2026-12-03. Alcance: solo el cliente Android (`ClueClient/`).

Tomamos de DroidDeck la estructura, el movimiento y el lenguaje visual: superficies azul marino y grafito, acento azul, tarjetas redondeadas, pestañas en píldora, paneles con brillo, el medidor de frames en vivo y las microanimaciones. No tomamos su nombre, logo ni textos: Clue conserva su nombre, ícono y copy (en inglés en la app).

## Reglas

- **Nada de esto puede costar frames.** El overlay no asigna memoria por frame, actualiza texto a 5 Hz, dibuja la sparkline con `drawLines` sobre un `float[]` preasignado y cachea el marco con brillo en un bitmap que se regenera solo al cambiar de tamaño.
- **Las estadísticas salen del hilo del decodificador.** Hoy `clueFlipStatsWindowIfDue()` arma el texto del overlay (formateo, percentiles, drenado JNI) en el hilo de entrada del decodificador una vez por segundo. El medidor nuevo lee el `FrameTrace` desde un `HandlerThread` de prioridad baja; el decodificador solo copia números a un snapshot preasignado. El texto detallado viejo se arma únicamente si está visible.
- **Animaciones cortas:** 90–220 ms, interpolador desacelerado; nada anima durante el stream salvo el medidor (que se redibuja a 5 Hz) y los paneles que el usuario abre.
- No se toca el pipeline de color ni la configuración del decodificador (lo investiga otra sesión).

## Tokens

Fuente: el código de DroidDeck (https://github.com/Droid-Deck/DroidDeck, tema Graphite en `ui/Theme.kt`, `Motion` en `ui/FrontEndScreen.kt`, widgets en `ui/SettingsWidgets.kt`, HUD en `hud/DroidDeckHudView.kt`, carga en `ui/SessionLoading.kt`, menú de sesión en `ui/SessionOverlay.kt`). Se toman valores y comportamiento, no código ni marca.

| Token | Valor | Uso |
|---|---|---|
| `clue_bg` | `#0A0B0D` | fondo de pantallas |
| `clue_surface` | `#121417` | tarjetas, paneles |
| `clue_surface_raised` | `#1A1D22` | filas enfocadas, botones |
| `clue_stroke` | `#262A31` | bordes de tarjeta y divisores |
| `clue_accent` | `#1A9FFF` | acento (toggles, foco, botón primario) |
| `clue_accent_fill` | `#241A9FFF` (14 %) | relleno de píldora seleccionada |
| `clue_danger` | `#FF8A80` | detener sesión |
| medidor: gráfico | `#5CB8FF` | sparkline (1,6 dp + halo de 4,5 dp al 22 %) y brillo del FPS |
| medidor: HDR | `#FFD54F` | etiqueta amarilla |
| medidor: DISP | `#4DD0E1` | etiqueta cian |

Tipografía: `sans-serif-medium` para títulos, encabezados de sección en mayúsculas con `letterSpacing` 0.18 y una línea fina a la derecha.

## Mapa patrón → pantalla de Clue

| Patrón de DroidDeck (capturas) | Pantalla de Clue | Implementación |
|---|---|---|
| Medidor de frames: panel con borde azul brillante, marca + reloj, FPS grande, sparkline de frametime, dos columnas de stats con etiquetas de color (1–3) | Overlay de rendimiento en `Game` (`performanceOverlay`) | `com.clue.ui.FrameMeterView` (dibujo propio) + `com.clue.ui.FrameMeterStats` (cálculo puro, con tests). FPS presentados, lows de 1 % y 0,1 %, frametime medio, red+ensamblado, latencia del host, decode p50, completo→pantalla p50 (DISP), códec, HDR, pérdida. El HUD cicla: apagado → medidor → medidor + detalle. |
| Menú rápido lateral: botones redondos (cerrar, más, power con anillo rojo), tarjetas de sección colapsables con título en mayúsculas, resumen y chevron, popover "Stop session?" (1–2) | Menú del juego (`GameMenu`, hoy un `AlertDialog` con lista) | `com.clue.ui.QuickMenuPanel`: panel a la derecha que entra deslizándose; las acciones de primer nivel como tarjetas, "Advanced" y "Send keys" como secciones colapsables con chevron que rota; power abre un popover con Disconnect / Quit. Mismas `MenuOption` y la misma lógica de foco del juego. |
| Pantalla de carga: logo centrado, título y subtítulo, barra de progreso segmentada, pistas abajo (4) | Conexión al host (`SpinnerDialog` en `Game`) | Capa `connectingOverlay` en `activity_game`: logo de Clue, "Connecting to <PC>", etapa actual, `SegmentedProgressView` que avanza con `stageStarting`, pista "B Cancel". Se desvanece al empezar el stream. |
| Ajustes: riel de íconos con píldora seleccionada, título grande, pestañas en píldora con subrayado, encabezados de sección con línea, tarjetas agrupadas con divisores, toggles azules, buscador con anillo de foco azul (5–11, 14) | `StreamSettings` (riel de categorías + `clue_preference*`) | Se cambian los tokens y los drawables: riel con píldora azul marino, filas con borde y foco azul, encabezados en mayúsculas con línea, switch azul con pulgar oscuro. |
| Inicio/biblioteca: wordmark grande, botón primario azul con brillo, chips de filtro con puntos de color, grilla "More" (12, 15, 16, 13) | Launcher (`PcView`/`AppView`, `LauncherUi`) | Botón primario azul con brillo, pestañas en píldora con contorno azul al enfocar, tarjetas de PC con borde fino y foco azul. Sin rediseño de estructura en esta pasada. |

## Microanimaciones

| Animación | Dónde | Cómo |
|---|---|---|
| Escala al presionar (0,97) y al enfocar (1,02); botón primario 0,955 / 1,02 con sombra azul que sube | botones, tarjetas, píldoras | `res/animator/clue_press*.xml` con la curva `Motion.Ease` de DroidDeck, cubic-bezier(0.2, 0.8, 0.2, 1) (`res/interpolator/clue_ease.xml`) |
| Foco | tarjetas, filas, píldoras | como el `glideBorder` de DroidDeck: anillo nítido de 2 dp en acento sobre un lavado de acento al 14 %, sin halo extra |
| Panel desliza/aparece | menú rápido, diálogos | `windowAnimationStyle`: el menú entra desde el borde derecho (380 ms, Ease) y sale en 240 ms, como el drawer de sesión; diálogos escala 0,94→1 + alpha |
| Chevron rota | secciones del menú rápido | 260 ms con leve rebote (DroidDeck usa un spring de amortiguación 0,6); el cuerpo entra con fade + slide de 260 ms |
| Pulgar del toggle | ajustes | `Switch` del framework con colores nuevos (la animación del pulgar ya existe) |
| Barra de progreso | pantalla de conexión | `SegmentedProgressView` copia `LoadSegments`: 4 segmentos de 44×3 dp, separados 6 dp; el activo lleva un tramo del 40 % que lo recorre en 1300 ms |
| Medidor entra | overlay | alpha + traslación 160 ms al mostrarse |

## Orden

1. Medidor de frames (más prioridad).
2. Tokens + microanimaciones.
3. Menú rápido, pantalla de conexión, ajustes y listas.

## Verificación

- `./gradlew :app:testNonRootDebugUnitTest` (incluye tests de `FrameMeterStats`).
- Con la tablet conectada: `tools/sweep.sh` con el overlay prendido y apagado, comparando decode y completo→pantalla p50/p99 contra la línea base. Capturas de cada pantalla junto a las de referencia.
