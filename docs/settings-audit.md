# Auditoría de ajustes: Clue y ClueHost

Inventario de diciembre de 2026 de cada ajuste del cliente Clue y de la app de escritorio de ClueHost: qué hace hoy según el código, si sigue teniendo sentido y qué conviene hacer con él.

- **Cliente:** base `origin/main` en `88e41407`. Las rutas son relativas a `ClueClient/app/src/main/` y los números de línea son los de esa base.
- **Host:** `DanielD2G/ClueHost`, rama `master` en `6d5cef54a`. Las rutas son relativas a la raíz de ese repo.

## Clasificación

| Clase | Qué quiere decir |
|---|---|
| Sin efecto | Se guarda, pero ya nada la lee, o el código que la usaba se quitó o se reemplazó. |
| Fijada | La app fuerza siempre un valor, o la opción está deshabilitada, y no cambia nada. |
| Inaplicable | No funciona o no tiene sentido en las tablets de referencia (Lenovo Legion Tab TB323FU, POCO Pad), depende de algo que ya no existe (GameStream de NVIDIA, Android TV, orientación vertical) o duplica otra opción. |
| Redundante con el host | Lo decide ClueHost (pantalla virtual, HDR, modos de inicio). |
| Vigente | Hace algo real y tiene sentido dejarla. |

## Resumen

- **Cliente:** 53 filas visibles en 11 categorías, más 8 claves ocultas (experimentos que se activan por `adb` y marcas de migración).
- **Quitadas en este cambio:** 7 filas (*Unlock all possible frame rates*, *Use small box art*, *Optimize game settings*, *Video frame pacing*, *Allow refresh rate reduction*, *Enable system equalizer support* y *Show latency message after streaming*), las resoluciones 360p y 480p, el parche de HDR de la SHIELD TV, la categoría Help comentada y los strings que quedaron huérfanos, en todos los idiomas. Quedan 46 filas visibles. Del Quick Menu salieron las siete entradas que solo decían "Coming soon".
- **Decisiones:** Daniel resolvió las 9; el detalle está en [Decisiones tomadas](#decisiones-tomadas). Queda un pendiente para otro cambio.
- **Host:** 131 claves (las 130 del schema más `adapter_pnp_id`, que se guarda sin mostrarse). Son 83 vigentes, 10 redundantes con los modos de inicio, 2 fijadas, 24 inaplicables y 12 sin efecto. Recomiendo quitar 31 y fijar y ocultar otras 3. Detalle en la [segunda parte](#app-de-escritorio-de-cluehost).

## Cliente Clue

La pantalla de ajustes es `StreamSettings`, que infla `res/xml/preferences.xml` y reparte las categorías en pestañas (`StreamSettings.tabFor()`, `java/com/limelight/preferences/StreamSettings.java:214`). Los valores se leen en `PreferenceConfiguration.readPreferences()` (`java/com/limelight/preferences/PreferenceConfiguration.java:642`).

### Video and Audio

| Ajuste (clave) | Qué hace hoy | Clase | Recomendación |
|---|---|---|---|
| Video resolution (`list_resolution`) | Resolución pedida al host, en `Game.java:552` (`setResolution`). La primera vez se fija la nativa del panel (`PreferenceConfiguration.java:371`). La lista agrega la nativa y oculta la 1440p y la 4K si el decodificador no llega (`StreamSettings.java:945`). | Vigente | Dejar. **Sin 360p ni 480p** (decisión 3). |
| Video frame rate (`list_fps`) | fps pedidos al host, en `Game.java:526`. La lista oculta lo que el panel no muestra (`StreamSettings.java:992`). El default es el modo más rápido del panel (`PreferenceConfiguration.java:408`). | Vigente | Dejar. |
| Video bitrate (`seekbar_bitrate_kbps`) | Bitrate pedido al host, en `Game.java:556`. Va de 0,5 a 300 Mbps. | Vigente | Dejar. |
| Video frame pacing (`frame_pacing`) | `clue` activa el presentador propio (`MediaCodecDecoderRenderer.java:1096`). `latency`, `balanced`, `cap-fps` y `smoothness` son los modos de Moonlight, y siguen vivos en `MediaCodecDecoderRenderer.java:1116` y `:1260`. Los usan los scripts de medición (`PreferenceConfiguration.applyCluePacingExtra`) y son la salida de las tablets con API menor a 33 (`Game.java:528`). | Fijada (`clue`) | **Quitada** (decisión 1). Los modos de Moonlight quedan en el código y se fuerzan solo por `adb` para medir (`ClueClient/docs/measurements/README.md`). |
| Stretch video to full-screen (`checkbox_stretch_video`) | Estira el video e ignora los insets, en `Game.java:292` y `:1033`. | Vigente | Dejar. |
| Surround sound configuration (`list_audio_config`) | Canales pedidos al host, en `Game.java:564`. AAudio abre 5.1 y 7.1 solo desde `MIN_SDK_SURROUND` y si no, pasa a AudioTrack (`java/com/clue/audio/ClueAudio.java:55`). | Vigente | Dejar. |
| Enable system equalizer support (`checkbox_enable_audiofx`) | Abre una sesión de efectos de audio, y eso obliga a usar AudioTrack en vez de AAudio (`ClueAudio.java:56`, `AndroidAudioRenderer.java`). O sea que suma latencia de audio. | Vigente, pero contra las reglas | **Quitada** (decisión 2). AAudio queda fijo; AudioTrack sigue como respaldo. |

### Controller

Todas siguen el camino de entrada de Moonlight, que Clue no reemplazó.

| Ajuste (clave) | Qué hace hoy | Clase | Recomendación |
|---|---|---|---|
| Deadzone (`seekbar_deadzone`) | Zona muerta de los sticks, en `ControllerHandler.java:161`. | Vigente | Dejar. |
| Multiple controller support (`checkbox_multi_controller`) | Un número de mando por dispositivo, en `ControllerHandler.java:470`, `:537` y `:1078`, y la máscara de mandos en `Game.java:508`. | Vigente | Dejar. |
| Xbox 360/One USB driver (`checkbox_usb_driver`) | Arranca `UsbDriverService` (`Game.java:594`). Se oculta sin USB host. | Vigente | Dejar. |
| Override native Xbox support (`checkbox_usb_bind_all`) | `UsbDriverService.java:141` y `:305`. | Vigente | Dejar. |
| Mouse emulation via gamepad (`checkbox_mouse_emulation`) | Start largo alterna el modo mouse (`ControllerHandler.java:2403`). | Vigente | Dejar. |
| Analog stick for scrolling (`analog_scrolling`) | `ControllerHandler.java:2937`. | Vigente | Dejar. |
| Emulate rumble with vibration (`checkbox_vibrate_fallback`) | Vibra la tablet si el mando no tiene motor (`ControllerHandler.java:2131`). | Vigente | Dejar. |
| Rumble strength (`seekbar_vibrate_fallback_strength`) | `ControllerHandler.java:2139`. Se oculta sin control de amplitud. | Vigente | Dejar. |
| Swap face buttons (`checkbox_flip_face_buttons`) | `ControllerHandler.java:2361` y `:2607`, y en los controles en pantalla `VirtualControllerConfigurationLoader.java:216`. | Vigente | Dejar. |
| Touchpad as mouse (`checkbox_gamepad_touchpad_as_mouse`) | `ControllerHandler.java:1749` y `:1806`. | Vigente | Dejar. |
| Gamepad motion sensors (`checkbox_gamepad_motion_sensors`) | `ControllerHandler.java:774`. | Vigente | Dejar. |
| Emulate gamepad motion sensors (`checkbox_gamepad_motion_fallback`) | Usa el giroscopio de la tablet como el del mando 1 (`ControllerHandler.java:532`). | Vigente | Dejar. |

### Input

| Ajuste (clave) | Qué hace hoy | Clase | Recomendación |
|---|---|---|---|
| Touchscreen mode (`mouse_mode_list`) | Modos táctiles de Artemis (`java/com/clue/input/TouchMode.java`), leídos en `PreferenceConfiguration.java:793`. Reemplazó a `checkbox_touchscreen_trackpad`. | Vigente | Dejar. |
| Remember mouse mode (`checkbox_remember_mouse_mode`) | `Game.java:2368`. | Vigente | Dejar. |
| Multi-touch gestures (`checkbox_multi_touch_gestures`) | `Game.java:2121`. | Vigente | Dejar. |
| Mouse back/forward buttons (`checkbox_mouse_nav_buttons`) | `Game.java:1455`, `:1537` y `:2045`. | Vigente | Dejar. |
| Remote desktop mouse mode (`checkbox_absolute_mouse_mode`) | `Game.java:1965` y `RelativeTouchContext.java:274`. | Vigente | Dejar. |
| On-screen controls (`checkbox_show_onscreen_controls` y sus 4 opciones: `checkbox_vibrate_osc`, `checkbox_only_show_L3R3`, `checkbox_show_guide_button`, `seekbar_osc_opacity`) | `Game.java:514` y `:585`, `ControllerHandler.java:2128`, `VirtualControllerConfigurationLoader.java:205`, `:340` y `:352`. | Vigente | Dejar. |
| Reset on-screen controls layout (sin clave) | `ConfirmDeleteOscPreference`. | Vigente | Dejar. |

### Host

| Ajuste (clave) | Qué hace hoy | Clase | Recomendación |
|---|---|---|---|
| Optimize game settings (`checkbox_enable_sops`) | Manda `sops=1` en el launch (`nvhttp/NvHTTP.java:905`). En ClueHost solo se copia a las variables `SUNSHINE_CLIENT_ENABLE_SOPS` y `APOLLO_CLIENT_ENABLE_SOPS` de la app lanzada (`src/process.cpp:1869` y `:1886` del host); nada más la lee. Era la optimización de juegos de GeForce Experience. | Sin efecto | **Quitada.** El launch sigue mandando `sops=1`, el default de `StreamConfiguration`. |
| Play audio on PC (`checkbox_host_audio`) | `localAudioPlayMode` en el launch (`Game.java:558`). El host lo respeta (`src/audio.cpp:397`). | Vigente | Dejar. |

### Interface

| Ajuste (clave) | Qué hace hoy | Clase | Recomendación |
|---|---|---|---|
| Picture-in-Picture observer mode (`checkbox_enable_pip`) | `Game.java:741`. | Vigente | Dejar. |
| Language (`list_languages`) | Desde Android 13 abre el idioma por app del sistema (`LanguagePreference.java:31`); el valor guardado se migra al sistema y vuelve a "default" (`UiHelper.java:71`). El summary decía "Language to use for Moonlight". | Vigente | Dejar. **Summary corregido** a "Language to use for Clue" (decisión 6). |
| Use small box art (`checkbox_small_icon_mode`) | La Library siempre usa la tarjeta de portada (`grid/AppGridAdapter.java:80`, con un `if (true)` de Clue), así que el valor no cambiaba nada. | Sin efecto | **Quitada**, junto con `SmallIconCheckboxPreference` y los layouts `app_grid_item*`. |
| Back Menu (`checkbox_enable_quit_dialog`) | El menú del juego de Artemis al apretar atrás (`Game.java:2195`, `:2289` y `:3065`, `ControllerHandler.java:2400`). | Vigente | Dejar. |
| Smart Clipboard Sync (`checkbox_smart_clipboard_sync`) | `Game.java:3114` y `:3156`. El summary decía "(requires Apollo)". | Vigente | Dejar. **Summary corregido**, sin la mención (decisión 9). |
| Clipboard Sync Toast (`checkbox_smart_clipboard_sync_toast`) | `Game.java:3245`. | Vigente | Dejar. |
| Hide clipboard content (`checkbox_hide_clipboard_content`) | `Game.java:3298`. | Vigente | Dejar. |
| Disable default Special Keys (`checkbox_enable_clear_default_special_button`) | `GameMenu.java:167`. | Vigente | Dejar. |
| Import special keys (`import_special_button_file`) | Importa un JSON con atajos para el menú del juego (`StreamSettings.java:1162`). | Vigente | Dejar. |
| Custom Keys help (`option_help_custom_keys`) | Abre la wiki del fork de Artemis (ClassicOldSong). | Vigente, pero externa | Dejar (decisión 7). Pendiente: escribir el formato del JSON en `docs/`. |

### Advanced

| Ajuste (clave) | Qué hace hoy | Clase | Recomendación |
|---|---|---|---|
| Unlock all possible frame rates (`checkbox_unlock_fps`) | Solo cambiaba la lista de fps: con la opción activada mostraba también los valores que el panel no puede mostrar (`StreamSettings.java:992`). Clue ya ofrece 120, 144 y 165 según el panel. | Fijada (apagada) | **Quitada.** Los fps que el panel no muestra quedan siempre ocultos. |
| Allow refresh rate reduction (`checkbox_reduce_refresh_rate`) | Solo cuenta con el pacing `balanced` (`Game.java:867`). Con el presentador de Clue, que es el default, no hace nada. | Sin efecto con el default | **Quitada** (decisión 1). Al forzar por `adb` Balanced with FPS limit o Prefer smoothest video, la tablet puede bajar la frecuencia del panel, como hacían esos modos con la opción activada. |
| Disable warning messages (`checkbox_disable_warnings`) | `Game.java:2704` y `:2795`. | Vigente | Dejar. |
| Change codec settings (`video_format`) | Fuerza AV1, HEVC o H.264 (`MediaCodecDecoderRenderer.java:250`, `:265` y `:293`). Los scripts de medición lo cambian por `adb`. | Vigente | Dejar, con "Always H.264" incluido (decisión 5). |
| Enable HDR (`checkbox_enable_hdr`) | `Game.java:426`. Se oculta en pantallas sin HDR10: en la POCO Pad, que solo tiene Dolby Vision, no aparece; en la Legion sí. | Vigente | Dejar (decisión 8). |
| Force full range video (`checkbox_full_range`) | `MediaCodecDecoderRenderer.java:479`. | Vigente | Dejar. |
| Show performance stats (`checkbox_enable_perf_overlay`) | El medidor de frames de Clue (`Game.java:3326` y `:3353`) y el overlay de texto (`MediaCodecDecoderRenderer.java:1615`). | Vigente | Dejar. |
| Show latency message after streaming (`checkbox_enable_post_stream_toast`) | Toast con los promedios de latencia de Moonlight (`Game.java:1175`). Según `AGENTS.md`, esos números no son confiables. | Vigente, pero engañosa | **Quitada** (decisión 4). El overlay y las trazas de Clue ya muestran la latencia; los promedios siguen en el detalle de los reportes de crash. |
| Parche de HDR de la SHIELD TV (sin clave) | Deshabilitaba el toggle de HDR en un firmware de la SHIELD Android TV (`StreamSettings.java:1093`, `PreferenceConfiguration.java:635`). | Inaplicable | **Quitado.** |

### Clue

| Ajuste (clave) | Qué hace hoy | Clase | Recomendación |
|---|---|---|---|
| Clue performance traces (`clue_trace_enabled`) | `Game.java:2867`. | Vigente | Dejar. |
| About Clue (`clue_about`) | Link al README. El summary tiene la versión escrita a mano ("Clue 0.1.0"). | Vigente | Más adelante, tomar la versión de `BuildConfig`. |
| Privacy policy (`clue_privacy`) | Link a `docs/privacy.md`. | Vigente | Dejar. |

### Categorías, valores y strings

| Ítem | Estado | Recomendación |
|---|---|---|
| Categoría Help comentada en `preferences.xml:329` (setup guide, troubleshooting, privacy) y su chequeo de Fire TV comentado en `StreamSettings.java:798` | Sin efecto | **Quitados.** La guía se abre desde el Help del riel y la privacidad está en la pestaña Clue. |
| Strings huérfanos: `title_/summary_checkbox_touchscreen_trackpad`, `title_/summary_disable_frame_drop`, `title_osc_opacity`, `category_help`, `title_/summary_setup_guide`, `title_/summary_troubleshooting`, `summary_privacy_policy`, más los de las 3 filas quitadas | Sin efecto | **Quitados** de los 26 idiomas. |
| Resoluciones 360p y 480p (`resolution_values`) | Vigentes, pero inútiles en paneles de 1600p o más | **Quitadas** (decisión 3). Una instalación que tenía una guardada pasa a la resolución nativa al arrancar (`ClueDefaults.isRemovedResolution`). |
| Textos que nombraban a Moonlight, Apollo o Sunshine como el producto: summary de Language, Smart Clipboard Sync, prueba de red, emparejamiento, búsqueda de PCs, error del decodificador, permisos, "Server Command", sincronización del portapapeles y ayuda para agregar una PC | Vigentes | **Corregidos** en inglés y español (decisión 9): ahora dicen Clue o ClueHost. La atribución, los créditos y la licencia no se tocaron. En los otros 24 idiomas, "Moonlight" pasó a "Clue" donde nombraba a la app. |
| Entrada nativa vertical en pantallas casi cuadradas (`StreamSettings.addNativeResolutionEntries`) | Inaplicable | La quita `DanielD2G/Clue#11`; acá no se toca. |
| Otros strings huérfanos fuera de ajustes: `applist_details_id`, `applist_menu_cancel`, `applist_menu_tv_channel`, `applist_refresh_error_*`, `clue_qm_advanced_summary`, `clue_qm_end_session_title`, `launcher_tab_computers`, `local_network_rationale`, `pcview_menu_unpair_pc`, `wol_waking_pc` | Sin efecto | Otro cambio. Este solo cubre los de ajustes. |

### Claves ocultas

No tienen fila en la pantalla. Quedan como están.

| Clave | Para qué sirve |
|---|---|
| `clue_async_decode` | Experimento A/B del decode asíncrono (`PreferenceConfiguration.java:471`). Se activa con un extra de `adb`. |
| `clue_aaudio` | A/B entre AAudio y AudioTrack (`ClueAudio.PREF`). |
| `clue_present`, `clue_drop_every` | Variante del presentador y descarte forzado para medir (`Game.java:2858` y `:2861`, `MediaCodecDecoderRenderer.java:338`). |
| `clue_photon_test` | Prueba de botón a fotón (`PcView.java:169`). |
| `clue_pacing_v3`, `clue_fps_native_v1`, `clue_touch_mode_v1` | Marcas de migraciones que corren una sola vez (`PreferenceConfiguration.applyClueFirstRunDefaults`). `clue_pacing_v3` reemplaza a `clue_pacing_v2`, que queda guardada y nadie la lee. |
| `frame_pacing` | Sin fila desde este cambio. Vale `clue` salvo que un script de medición pase otro modo con `--es clue_pacing`. |

## Qué cambió en este PR

Un commit por grupo:

1. **Unlock all possible frame rates.** Quitada. Su valor por defecto (apagada) queda como comportamiento fijo: la lista de fps oculta lo que el panel no puede mostrar.
2. **Use small box art.** Quitada, con su preferencia propia y los dos layouts de grilla de Moonlight que solo ella elegía.
3. **Optimize game settings (SOPS).** Quitada. El launch sigue mandando `sops=1`, así que el host ve lo mismo que antes.
4. **Parche de HDR de la SHIELD TV.** Quitado.
5. **Categoría Help comentada y strings huérfanos.** Quitados.
6. **Video frame pacing y Allow refresh rate reduction.** Quitadas. El pacing queda fijo en el presentador de Clue. Los modos de Moonlight se fuerzan solo por `adb` para medir; cómo hacerlo está en `ClueClient/docs/measurements/README.md`.
7. **Enable system equalizer support.** Quitada. AAudio queda fijo, con AudioTrack como respaldo cuando AAudio no abre.
8. **Resoluciones 360p y 480p.** Quitadas de la lista.
9. **Show latency message after streaming.** Quitada, con su toast y sus strings.
10. **Textos.** Inglés y español nombran a Clue o ClueHost donde decían Moonlight, Apollo o Sunshine como producto. Los otros 24 idiomas dicen Clue donde decían Moonlight. El aviso de la prueba de red sobre servidores inalcanzables sigue nombrando a Moonlight, porque esos servidores son de Moonlight, y se quitó el párrafo que recomendaba el Moonlight Internet Hosting Tool. El summary de la política de privacidad pasó a ser traducible, con versión en español.
11. **Quick Menu.** Quitadas las siete entradas que solo mostraban "Coming soon": pan/zoom, rotar pantalla, sensibilidad táctil, teclas especiales en pantalla, teclado completo en pantalla, botón flotante y la tarjeta de pan/zoom con su pestaña Display, que quedaba vacía. Los stubs de `Game.java` y sus strings también se fueron. El toque con cuatro dedos, que abría el stub del teclado completo, se sigue consumiendo pero no hace nada.

Nada de esto toca el pipeline de video, audio o entrada. Una instalación que tenía guardada alguna de las claves quitadas arranca igual: la clave queda en el archivo de preferencias y nadie la lee. *Reset streaming settings* sigue borrando `checkbox_unlock_fps`.

Casos borde:

- **Unlock FPS:** si alguien lo tenía activado y eligió, por ejemplo, 165 fps en un panel de 120 Hz, el valor guardado se mantiene hasta que abra Ajustes. Ahí la lista lo baja al más alto que el panel admite, como ya pasaba con la opción apagada.
- **Pacing:** la migración `clue_pacing_v3` pasa a `clue` a todas las instalaciones una vez, incluso a quien había elegido a mano un modo de Moonlight. Desde ahí solo lo cambian los scripts de medición, y su elección dura hasta la próxima corrida.
- **Resolución:** una instalación con 360p o 480p guardada pasa a la resolución nativa del panel en el siguiente arranque. Probado en la Legion: `854x480` pasó a `3040x1904`.
- **Ecualizador y aviso de latencia:** quien los tenía activados pierde el efecto; no hay nada que migrar.

**Probado:** compila, pasan los 108 tests de JVM y la Legion TB323FU muestra bien las pestañas Video & Audio, Interface, Advanced y Clue, sin crashes, también con la app en español y en alemán. El Quick Menu se revisó con la vista previa de depuración (`UiPreviewActivity`), que arma el mismo panel. **Sin probar:** la POCO Pad, un stream real y el Quick Menu dentro de un stream.

## Decisiones tomadas

Daniel resolvió las 9 decisiones de la auditoría el 2026-12-04.

| # | Ítem | Decisión | Estado |
|---|---|---|---|
| 1 | Modos de frame pacing de Moonlight y *Allow refresh rate reduction* | Quitarlos de la pantalla. El presentador de Clue queda fijo y los modos se fuerzan por `adb` para medir. | Hecho. |
| 2 | *Enable system equalizer support* | Quitarla; AAudio queda fijo. | Hecho. |
| 3 | Resoluciones 360p y 480p | Quitarlas. Una guardada cae en la resolución por defecto. | Hecho; cae en la nativa del panel. |
| 4 | *Show latency message after streaming* | Quitarla. | Hecho. |
| 5 | Codec "Always H.264" | Dejarlo. | Sin cambios. |
| 6 | Language | Dejarla y corregir el "for Moonlight". | Hecho. |
| 7 | Custom Keys help | Dejar el link a la wiki de Artemis. | Sin cambios. **Pendiente:** escribir el formato del JSON en `docs/`. |
| 8 | Enable HDR | Dejarlo. | Sin cambios. |
| 9 | Textos con Moonlight o Apollo | Corregirlos en inglés y español, sin tocar atribución, créditos ni licencia. | Hecho, en inglés y español; en los otros 24 idiomas, "Moonlight" pasó a "Clue". |

## App de escritorio de ClueHost

Solo inventario: este cambio no toca el repo del host. Base: `origin/master` de `DanielD2G/ClueHost` en `6d5cef54a`. Las rutas son relativas a la raíz de ese repo.

**De dónde salen los ajustes.** La app no define ningún ajuste propio. Cada campo sale del schema que sirve el host (`settings.schema`), que se lee de `src_assets/common/assets/clue/settings_schema.json` (`src/control/control_host_backend.cpp:111`). Ese archivo no venía en el snapshot extraído y lo leí de `origin/master` con `git show`. Son 130 claves: Video 3, Display 9, Input 8, Audio 5 y Advanced 105. `settings.set` rechaza cualquier clave que no esté en el schema (`src/control/control_settings.cpp:83`), y ninguna otra página escribe `sunshine.conf`: Apps escribe `apps.json`, mientras que Pairing, Logs y Maintenance solo leen. La única clave que la app escribe sin mostrarla es `adapter_pnp_id`: el host la agrega cada vez que se guarda `adapter_name` (`src/control/control_host_backend.cpp:123-127`).

**Sobre los launch modes.** El código de Desktop, Second screen, Mirror y Xbox mode **no está en `origin/master`**. Vive en la rama `feat/wonderful-napier-76784f` (commits `1a162093d`, `42e12a593` y `1e1aa1b86`, función `apply_builtin_virtual_display` en `src/session_display_policy.h` de esa rama). Lo que esta auditoría marca como "Redundante con Clue/launch modes" vale una vez que esa rama entre a master. En el snapshot, `apply_builtin_virtual_display` (`src/session_display_policy.h:18-29`) solo maneja la vieja entrada "Virtual Display".

**Valores que ClueHost ya fija y la app no muestra**, como contexto (`src/config.cpp`):
- `capture = ddx` (`:934`).
- `nvenc_twopass = disabled` y `nvenc_split_encode = enabled` (`:868-869`).
- `dd_use_sunshine_virtual_display_driver = true` (`:973`).
- `frame_limiter_enable = false` (`:1074`).

### Video

| Ajuste | Clave | Qué hace hoy (archivo:línea) | Clasificación | Recomendación |
|---|---|---|---|---|
| HEVC support | `hevc_mode` | Se lee en `src/config.cpp:1810`. Decide qué perfiles HEVC (8 bits o 10 bits HDR) se prueban y se anuncian al cliente (`src/video.cpp:7826-7830`, `src/nvhttp.cpp:4661-4673`). | Vigente | dejar |
| AV1 support | `av1_mode` | Se lee en `src/config.cpp:1811`. Lo mismo para AV1 (`src/video.cpp:7827-7832`, `src/nvhttp.cpp:4679-4685`). | Vigente | dejar |
| Maximum bitrate | `max_bitrate` | Se lee en `src/config.cpp:2086`. Pone un techo al bitrate que pide el cliente (`src/rtsp.cpp:2480-2483`). | Vigente | dejar |

### Display

| Ajuste | Clave | Qué hace hoy (archivo:línea) | Clasificación | Recomendación |
|---|---|---|---|---|
| Device configuration | `dd_configuration_option` | Se lee en `src/config.cpp:2000`. Prepara la pantalla física (activarla, hacerla primaria o dejarla como única) en `src/display_device_policy.cpp:177`. Con pantalla virtual, la preparación la decide el layout y pisa este valor (`src/platform/windows/display_helper_request_helpers.cpp:486` y `:559-563`; `src/session_display_policy.h:156-161` sube `verify_only` a `ensure_active`). En la rama de launch modes, Desktop, Second screen y Xbox mode lo fuerzan. Solo queda con efecto en Mirror y con la pantalla física. | Redundante con Clue/launch modes | fijar y ocultar (`verify_only`) |
| Display ID | `output_name` | Se lee en `src/config.cpp:1967`. Elige qué monitor físico se captura (`src/nvhttp.cpp:2259-2262`, `src/display_device_policy.cpp:179`). Las pantallas virtuales lo ignoran porque usan `sunshine:virtual_display`. Sirve para Mirror. | Vigente | dejar (podría llamarse "Monitor for Mirror") |
| Adapter name | `adapter_name` | Se lee en `src/config.cpp:1961`. Elige la GPU de captura y encode (`src/platform/windows/display_base.cpp:854-863`, `src/main.cpp:936`). Importa en notebooks con iGPU y NVIDIA. | Vigente | dejar |
| (oculto) | `adapter_pnp_id` | Lo escribe el host al guardar `adapter_name` (`src/control/control_host_backend.cpp:123-127`). Se lee en `src/config.cpp:1962` y se usa junto con el nombre (`src/platform/windows/display_base.cpp:860`, `src/nvhttp.cpp:1088`). | Vigente | dejar oculto |
| Screen resolution | `dd_resolution_option` | Se lee en `src/config.cpp:2001`. Cambia la resolución del destino (`src/display_device_policy.cpp:95`, `src/platform/windows/display_helper_request_helpers.cpp:495`). En Mirror también cambia la del monitor físico. | Vigente | dejar |
| Manual resolution | `dd_manual_resolution` | Se lee en `src/config.cpp:2002`. Se usa con `manual` (`src/display_device_policy.cpp:101`). | Vigente | dejar |
| Screen refresh rate | `dd_refresh_rate_option` | Se lee en `src/config.cpp:2003`. Cambia la frecuencia del destino (`src/display_device_policy.cpp:118`, `src/platform/windows/display_helper_request_helpers.cpp:496`). | Vigente | dejar |
| Manual refresh rate | `dd_manual_refresh_rate` | Se lee en `src/config.cpp:2004`. Se usa con `manual` (`src/display_device_policy.cpp:128`). | Vigente | dejar |
| HDR | `dd_hdr_option` | Se lee en `src/config.cpp:2005`. Prende o apaga el HDR del destino según lo que pida el cliente (`src/display_device_policy.cpp:182`). | Vigente | dejar |
| Restore as soon as the client disconnects | `dd_config_revert_on_disconnect` | Se lee en `src/config.cpp:2015`. Restaura las pantallas apenas se corta el cliente, sin esperar el timeout de pausa (`src/nvhttp.cpp:1173`, `src/stream.cpp:4009`). | Vigente | dejar |

### Input

| Ajuste | Clave | Qué hace hoy (archivo:línea) | Clasificación | Recomendación |
|---|---|---|---|---|
| Enable keyboard input | `keyboard` | Se lee en `src/config.cpp:2310`. Descarta las teclas que llegan (`src/input.cpp:1131`, `:1237`). | Vigente | dejar |
| Enable mouse input | `mouse` | Se lee en `src/config.cpp:2309`. Descarta el mouse (`src/input.cpp:669`, `:823`). | Vigente | dejar |
| Enable gamepad input | `controller` | Se lee en `src/config.cpp:2312`. Descarta los joysticks (`src/input.cpp:1266`, `:1347`). | Vigente | dejar |
| Emulated gamepad type | `gamepad` | Se lee en `src/config.cpp:2302`. Elige el backend y el modelo del joystick virtual (ViGEm o VHF) en `src/platform/windows/input.cpp:537-543` y `:1577-1582`. La opción `usbip_ds5` ("DualSense with waveform haptics") existe para los hápticos PCM, y Clue no los negocia (ver la fila siguiente). | Vigente | dejar, sacando la opción `usbip_ds5` |
| Forward controller rumble | `forward_rumble` | Se lee en `src/config.cpp:2328`. Corta o reenvía la vibración (`src/platform/windows/input.cpp:387`, `src/platform/windows/vhf_gamepad.cpp:621`). | Vigente | dejar |
| DualSense haptics strength | `dualsense_haptics_gain` | Se lee en `src/config.cpp:2306`. Escala los hápticos PCM (`src/stream.cpp:1448`), pero solo si el cliente negoció `ML_FF_HAPTICS_PCM`. Si no, el paquete se descarta (`src/stream.cpp:1427-1433`). El `moonlight-common-c` de Clue no declara ese flag: solo `ML_FF_FEC_STATUS` y `ML_FF_SESSION_ID_V1`. | Inaplicable | quitar |
| Native pen/touch support | `native_pen_touch` | Se lee en `src/config.cpp:2317`. Anuncia lápiz y touch nativos (`src/platform/windows/input.cpp:2328`). | Vigente | dejar |
| High resolution scrolling support | `high_resolution_scrolling` | Se lee en `src/config.cpp:2316`. Permite scroll fino en lugar de pasos completos (`src/input.cpp:1200`, `:1223`). | Vigente | dejar |

### Audio

| Ajuste | Clave | Qué hace hoy (archivo:línea) | Clasificación | Recomendación |
|---|---|---|---|---|
| Stream audio | `stream_audio` | Se lee en `src/config.cpp:2184`. Si está apagado no se captura audio (`src/audio.cpp:337`). | Vigente | dejar |
| Audio sink | `audio_sink` | Se lee en `src/config.cpp:2182`. Es el dispositivo que se captura (`src/audio.cpp:382`, `:563`). | Vigente | dejar |
| Virtual sink | `virtual_sink` | Se lee en `src/config.cpp:2183`. Es el sink virtual al que se redirige el audio. Si se deja vacío usa Steam Streaming Speakers (`src/platform/windows/audio.cpp:1166-1185`). | Vigente | dejar |
| Keep audio sink as default | `keep_sink_default` | Se lee en `src/config.cpp:2189`. Si Windows cambia el dispositivo por defecto, lo vuelve a poner en el sink virtual (`src/platform/windows/audio.cpp:1230-1238`). | Vigente | dejar |
| High quality audio | `high_quality_audio` | Se lee en `src/config.cpp:2186`. Solo sube el bitrate de AC-3 y E-AC-3: "ignored for Opus" (`src/audio.h:70`, `src/audio.cpp:509-543`, `src/rtsp.cpp:2559`). Clue solo usa Opus (ver `audio_format`). | Inaplicable | quitar |

### Advanced

| Ajuste | Clave | Qué hace hoy (archivo:línea) | Clasificación | Recomendación |
|---|---|---|---|---|
| Streaming display | `virtual_display_mode` | Se lee en `src/config.cpp:1972`. Elige entre pantalla física, una virtual por cliente o una virtual compartida (`src/nvhttp.cpp:1640`, `:1659`, `src/main.cpp:934`). En Windows 10 se fuerza a `disabled` si no está configurado (`src/config.cpp:1977`). En la rama de launch modes, Mirror fuerza `disabled` y los modos virtuales fuerzan `per_client`. Solo sigue decidiendo para las apps comunes. | Redundante con Clue/launch modes | fijar y ocultar (`per_client`), ver dudas |
| How it joins the desktop | `virtual_display_layout` | Se lee en `src/config.cpp:1991`. Define el layout de la pantalla virtual: exclusive, extended y variantes (`src/nvhttp.cpp:2061`). En la rama de launch modes se pisa siempre: las apps y Desktop quedan en `exclusive`, Second screen en `extended` y Mirror sin pantalla virtual. | Redundante con Clue/launch modes | quitar (cuando entre la rama) |
| Virtual display scale | `dd_virtual_display_scale` | Se lee en `src/config.cpp:2027`. Es la escala de Windows en la pantalla virtual (`src/platform/windows/virtual_display_sunshine.cpp:7234`). | Vigente | dejar |
| HDR requested by the client | `dd_hdr_request_override` | Se lee en `src/config.cpp:2006`. Fuerza HDR prendido o apagado sin importar lo que pida el cliente (`src/nvhttp.cpp:3726`, `src/hdr_request_policy.h:32-43`). | Vigente | dejar |
| Virtual screen limit | `virtual_display_max_clients` | Se lee en `src/config.cpp:1993`. Es el cupo de pantallas virtuales (`src/nvhttp.cpp:644`). Solo importa con varias ventanas o clientes de Remote Monitor (`docs/configuration.md:1600-1606`). | Redundante con Clue/launch modes | quitar (dudoso) |
| Confirm before replacing a running app | `remote_monitor_confirm_app_replacement` | Se lee en `src/config.cpp:1998`. Pide confirmación antes de reemplazar una app que está corriendo (`src/nvhttp.cpp:4734`, `:5744`). | Redundante con Clue/launch modes | quitar (dudoso) |
| Mute audio on Remote Monitor | `remote_monitor_mute_audio` | Se lee en `src/config.cpp:1994`. Silencia el stream de Remote Monitor (`src/stream.cpp:4768`). Remote Monitor sirve para abrir varias ventanas de Moonlight en una PC (`docs/configuration.md:1645-1656`). En Clue, ese caso lo cubre Second screen. | Redundante con Clue/launch modes | quitar (dudoso) |
| Remove it when the Remote Monitor stream ends | `remote_monitor_disconnect_on_stream_end` | Se lee en `src/config.cpp:1995`. Libera la pantalla de Remote Monitor (`src/stream.cpp:4314`). | Redundante con Clue/launch modes | quitar (dudoso) |
| Remove it when the client disconnects | `remote_monitor_disconnect_on_client_disconnect` | Se lee en `src/config.cpp:1996`. Igual que la anterior, pero al desconectarse el cliente (`src/nvhttp.cpp:8213`, `src/stream.cpp:4315`). | Redundante con Clue/launch modes | quitar (dudoso) |
| Terminate on the first request | `remote_monitor_terminate_on_first_request` | Se lee en `src/config.cpp:1997`. Cambia cómo se cierra Remote Monitor (`src/nvhttp.cpp:5249`). | Redundante con Clue/launch modes | quitar (dudoso) |
| Auto-activate ClueHost virtual display | `dd_activate_virtual_display` | Se lee en `src/config.cpp:2024`. Solo se mira si `virtual_display_mode` no es `per_client` ni `shared` (`src/video.cpp:194-197`). Duplica a `virtual_display_mode`. | Inaplicable (duplica otra opción) | quitar |
| Always-available virtual displays | `dd_virtual_display_permanent_count` | Se lee en `src/config.cpp:2038-2047`. Deja pantallas virtuales fijas aunque no haya stream (`src/platform/windows/virtual_display_sunshine.cpp:5823`, `:9047`). | Vigente | dudoso (quitar) |
| Display restore engine | `dd_display_helper_engine` | Se lee en `src/config.cpp:2022`. Con `auto` usa v2 en pre-release y legacy en release (`src/platform/windows/display_helper_integration.cpp:903-913`). Es un detalle técnico. | Vigente | fijar y ocultar (`auto`) |
| Vulkan HDR layer for virtual displays | `vulkan_hdr_layer` | Se lee en `src/config.cpp:2035`. Registra la capa Vulkan de HDR (`src/main.cpp:884`, `src/config_store.cpp:80-92`). | Vigente | fijar y ocultar (`enabled`) |
| HDR 10-bit workaround for physical dummy plugs | `dd_wa_dummy_plug_hdr10` | Se lee en `src/config.cpp:2084`. Es para dummy plugs físicos (`src/display_device_policy.cpp:181`, `src/platform/windows/display_helper_request_helpers.cpp:531`) y además fuerza `frame_limiter_disable_vsync` (`src/config.cpp:2156-2158`). Clue usa la pantalla virtual. | Inaplicable | quitar |
| Fallback display mode | `fallback_mode` | Se lee en `src/config.cpp:2089`. Solo se usa si el `/launch` llega sin `mode` (`src/nvhttp.cpp:3537`). Clue siempre lo manda (`ClueClient/.../NvHTTP.java:904`). | Redundante con Clue/launch modes | quitar |
| Remove virtual display after final restore | `dd_remove_virtual_display_after_restore` | Se lee en `src/config.cpp:2014`. Decide si la pantalla virtual se borra o se conserva al restaurar (`src/stream.cpp:4045`). Es un detalle técnico. | Vigente | fijar y ocultar |
| Display restore delay | `dd_config_revert_delay` | Se lee en `src/config.cpp:2009`. Espera antes de restaurar las pantallas (`src/process.cpp:3589`, `src/stream.cpp:4087`). | Vigente | dejar |
| Always restore from snapshot | `dd_always_restore_from_golden` | Se lee en `src/config.cpp:2021`. Usa la estrategia golden-first al restaurar (`src/platform/windows/display_helper_integration.cpp:2237`, `src/platform/windows/display_helper_v2/operations.cpp:1040`). Es un detalle técnico. | Vigente | fijar y ocultar (`enabled`) |
| Keep a disconnected virtual display for | `dd_paused_virtual_display_timeout_secs` | Se lee en `src/config.cpp:2018`. Mantiene la pantalla en pausa (`src/stream.cpp:4012`) y además **termina la sesión que quedó sin stream** (`src/clue_idle_session.cpp:26`). El default del host es **600** (`src/config.cpp:962`), pero el schema dice **7200** (`settings_schema.json:743`). La app muestra 7200 cuando la clave no está, y "volver al default" borra la clave, con lo que queda en 600. | Vigente | renombrar ("End an abandoned session after") y corregir el default del schema a 600 |
| Restore snapshot hotkey | `dd_snapshot_restore_hotkey` | Se lee en `src/config.cpp:2052-2056` y se registra en `src/config.cpp:2474` y `src/platform/windows/hotkey_manager.cpp:121`. | Vigente | dejar |
| Restore hotkey modifiers | `dd_snapshot_restore_hotkey_modifiers` | Se lee en `src/config.cpp:2059-2063`. Usa el mismo consumidor que la anterior. | Vigente | dejar |
| End all streams hotkey | `end_stream_hotkey` | Se lee en `src/config.cpp:2065` y se registra en `src/config.cpp:2470` y `src/platform/windows/end_stream_hotkey.cpp:278`. | Vigente | dejar |
| End all streams hotkey modifiers | `end_stream_hotkey_modifiers` | Se lee en `src/config.cpp:2067-2071`. Usa el mismo consumidor que la anterior. | Vigente | dejar |
| Smooth Windows capture cadence | `wgc_pacing_smoothing` | Se lee en `src/config.cpp:1951`. Lo usa el loop común `display_base_t::capture` (`src/platform/windows/display_base.cpp:405`, `:605`), así que **también aplica a DDA**, que es la captura fija. El nombre "WGC" engaña. | Vigente | renombrar ("Smooth capture cadence") |
| Direct Windows capture input | `wgc_direct_encoder_input` | Se lee en `src/config.cpp:1952`. Solo existe en WGC (`src/platform/windows/display_wgc.cpp:293`). La captura está fijada en `ddx` (`src/config.cpp:934`) y con `ddx` nunca se elige WGC (`src/platform/windows/display_base.cpp:1681`, `:1716`, `src/framegen_policy.h:182-187`). | Fijada | quitar |
| Frame limiter provider | `frame_limiter_provider` | Se lee en `src/config.cpp:2094`. Elige RTSS o el Panel de control de NVIDIA para el tope automático en pantallas virtuales (`src/platform/windows/frame_limiter.cpp:363-374`). | Vigente | dejar |
| Frame limiter FPS limit | `frame_limiter_fps_limit` | Se lee en `src/config.cpp:2098`. Reemplaza el tope por defecto (`src/platform/windows/frame_limiter.cpp:335-337`). | Vigente | dejar |
| Capture timing (virtual screen refresh) | `frame_limiter_auto_virtual_framegen` | Se lee en `src/config.cpp:2123-2151`. Define la frecuencia de la pantalla virtual (4x, 2x o 1000 Hz) y el tope automático (`src/nvhttp.cpp:1291-1292`, `src/config.h:405-418`). | Vigente | dejar |
| Disable VSYNC during streams | `frame_limiter_disable_vsync` | Se lee en `src/config.cpp:2121`. Apaga el VSYNC por NVCP (`src/platform/windows/frame_limiter.cpp:322`, `src/platform/windows/display_helper_request_helpers.cpp:540`). | Vigente | dejar |
| Limit frame rate | `limit_framerate` | Se lee en `src/config.cpp:1808`. Usa los fps de `/launch` como fps de encode y, si hay "warp" (2x o más), multiplica el bitrate (`src/rtsp.cpp:2450-2452`, `:2490-2493`). Solo cambia algo cuando los fps de `/launch` y `maxFPS` difieren, y Clue puede mandarlos distintos (`ClueClient/.../Game.java:553-554`). | Vigente | dudoso (dejar) |
| Allow non-Reflex RTSS modes on virtual displays | `rtss_allow_virtual_display_override` | Se lee en `src/config.cpp:2155`. Si está apagado, en pantalla virtual con GPU NVIDIA se fuerza Reflex (`src/platform/windows/frame_limiter.cpp:258-266`, `src/framegen_policy.h:80-101`). | Vigente | fijar y ocultar junto con la siguiente (dudoso) |
| RTSS SyncLimiter mode | `rtss_frame_limit_type` | Se lee en `src/config.cpp:2154` y se usa en `src/platform/windows/rtss_integration.cpp:2398`. En pantalla virtual con NVIDIA se pisa con `"nvidia reflex"` en cada stream (`src/platform/windows/frame_limiter.cpp:191-192`, `:295`), salvo que la opción anterior esté prendida. Con la pantalla física no hay limitador, porque `frame_limiter_enable` está fijado en `false` (`src/config.cpp:1074`). | Fijada | fijar y ocultar |
| Use legacy Lossless Scaling detection | `lossless_scaling_legacy_auto_detect` | Se lee en `src/config.cpp:2161`. Solo aplica a apps con Lossless Scaling activado (`src/process.cpp:1235`), y la app nativa no edita esa opción por app. | Inaplicable | quitar |
| Keyboard and mouse input backend | `keyboard_mouse_backend` | Se lee en `src/config.cpp:2311`. Elige entre VHF y SendInput (`src/platform/windows/input.cpp:583-585`, `src/platform/windows/vhf_gamepad.cpp:992`). | Vigente | dejar |
| Enable input-only mode | `enable_input_only_mode` | Se lee en `src/config.cpp:2318`. Habilita la app de sistema Remote Input, que da entrada sin video (`src/nvhttp.cpp:5685`, `src/process.cpp:5069`). | Vigente | dudoso |
| App ordering for legacy clients | `legacy_ordering` | Se lee en `src/config.cpp:2327`. Antepone padding invisible para que un cliente que ordena por nombre respete el orden del host (`src/nvhttp.cpp:5034-5038`). Clue ordena alfabéticamente (`ClueClient/.../AppGridAdapter.java:156-160`), así que le aplica. | Vigente | renombrar ("Keep the host's app order in Clue") |
| Emulate a DS4 gamepad if motion sensors… | `motion_as_ds4` | Se lee en `src/config.cpp:2304`. Solo con `gamepad=auto` (`src/platform/windows/input.cpp:1589`, `src/platform/windows/vhf_gamepad_policy.cpp:113`). | Vigente | dejar (mostrar solo con `gamepad=auto`) |
| Emulate a DS4 gamepad if a touchpad… | `touchpad_as_ds4` | Se lee en `src/config.cpp:2307`. Solo con `gamepad=auto` (`src/platform/windows/input.cpp:1592`, `src/platform/windows/vhf_gamepad_policy.cpp:116`). | Vigente | dejar (mostrar solo con `gamepad=auto`) |
| Map Back/Select to touchpad click | `ds4_back_as_touchpad_click` | Se lee en `src/config.cpp:2303`. Solo con `gamepad == "ds4"` (`src/platform/windows/input.cpp:1829`). | Vigente | dejar (mostrar solo con `gamepad=ds4`) |
| Always send scancodes | `always_send_scancodes` | Se lee en `src/config.cpp:2314`. Solo en el camino SendInput (`src/platform/windows/input.cpp:848`). Con VHF, la tecla se resuelve antes (`:803-829`). | Vigente | dudoso |
| Home/Guide button emulation timeout | `back_button_timeout` | Se lee en `src/config.cpp:2283`. Mantener Back emula Guide (`src/input.cpp:1743-1771`). | Vigente | dejar |
| Keyboard key for Home/Guide | `guide_button_key` | Se lee en `src/config.cpp:2270`. Usa una tecla como Guide (`src/input.cpp:1083`). | Vigente | dejar |
| Home/Guide target controller slot | `guide_button_controller` | Se lee en `src/config.cpp:2271`. Elige el joystick que recibe ese Guide (`src/input.cpp:1092-1095`). | Vigente | dejar |
| Map right Alt key to Windows key | `key_rightalt_to_key_win` | Se lee en `src/config.cpp:2276-2280`. Agrega un keybinding (`src/input.cpp:945`). | Vigente | dejar |
| Key repeat delay | `key_repeat_delay` | Se lee en `src/config.cpp:2297`. Lo usa la autorrepetición del host (`src/input.cpp:1185`), que no corre con teclado VHF porque Windows ya repite (`src/input.cpp:1178-1185`, `src/platform/windows/input.cpp:789-796`). | Vigente | dudoso |
| Key repeat frequency | `key_repeat_frequency` | Se lee en `src/config.cpp:2290`. Igual que la anterior (`src/input.cpp:1079`). | Vigente | dudoso |
| Automatically select audio capture sink | `auto_capture_sink` | Se lee en `src/config.cpp:2190`. Reinicia la captura si cambia el dispositivo (`src/audio.cpp:442`). | Vigente | fijar y ocultar (`enabled`) |
| Audio stream format | `audio_format` | Se lee en `src/config.cpp:2185`. Ofrece AC-3 o E-AC-3 con `x-ss-audio-codec-offer` (`src/rtsp.cpp:2158-2164`). Si el cliente no lo acepta se vuelve a Opus (`src/rtsp.cpp:2561-2566`), y el `moonlight-common-c` de Clue no lo acepta. | Inaplicable | quitar |
| Capture audio sink only | `audio_sink_capture_only` | Se lee en `src/config.cpp:2187`. Captura el sink sin redirigir el audio (`src/audio.cpp:392`). | Vigente | dejar |
| Install Steam audio drivers | `install_steam_audio_drivers` | Se lee en `src/config.cpp:2188`. Instala Steam Streaming Speakers si faltan (`src/platform/windows/audio.cpp:3236-3239`). | Vigente | fijar y ocultar (`enabled`) |
| RTX HDR | `rtx_hdr` | Se lee en `src/config.cpp:1942`. Solo se activa si **además** una app tiene el override `rtx_hdr` (`src/rtsp.h:246-249`, `src/rtsp.cpp:191-192`, `src/platform/windows/rtx_hdr_policy.cpp:44`). La app nativa no edita overrides por app: solo nombre, comando, carpeta y portada. | Inaplicable | quitar (o pasarlo a un ajuste por app) |
| Force SDR source for RTX HDR | `rtx_hdr_force_sdr` | Se lee en `src/config.cpp:1943` y nadie lo usa ("Legacy compatibility setting", `src/config.h:150`). | Sin efecto | quitar |
| Peak brightness (nits) | `rtx_hdr_peak_brightness` | Se lee en `src/config.cpp:1948`. Además del RTX HDR, define el **brillo máximo HDR (EDID) de toda pantalla virtual** (`src/platform/windows/virtual_display_sunshine.cpp:7258-7260`) y el pico del stream (`src/rtsp.cpp:199`). | Vigente | renombrar y mover ("Virtual display HDR peak brightness") |
| SDR brightness | `rtx_hdr_sdr_brightness` | Se lee en `src/config.cpp:1944`. Solo cuenta con RTX HDR activo (`src/platform/windows/rtx_hdr_runtime.cpp:55`). | Inaplicable | quitar |
| Middle gray | `rtx_hdr_middle_gray` | Se lee en `src/config.cpp:1947`. Igual que la anterior (`src/platform/windows/rtx_hdr_runtime.cpp:54`). | Inaplicable | quitar |
| Contrast | `rtx_hdr_contrast` | Se lee en `src/config.cpp:1945`. Igual que la anterior (`src/platform/windows/rtx_hdr_runtime.cpp:52`). | Inaplicable | quitar |
| Saturation | `rtx_hdr_saturation` | Se lee en `src/config.cpp:1946`. Igual que la anterior (`src/platform/windows/rtx_hdr_runtime.cpp:53`). | Inaplicable | quitar |
| Video encoder | `encoder` | Se lee en `src/config.cpp:1953`. Elige el encoder (`src/video.cpp:7865-7871`, lista en `src/video.cpp:2754-2779`). Con NVIDIA, `Automatic` ya elige NVENC. QuickSync, AMF, Media Foundation y Software no aplican. | Inaplicable | fijar y ocultar (`""`, o `nvenc`) |
| Ignore encoder probe failure | `ignore_encoder_probe_failure` | Se lee en `src/config.cpp:2090` y no tiene ningún consumidor. | Sin efecto | quitar |
| PyroWave support | `pyrowave` | Se lee en `src/config.cpp:1812`. Prueba el códec PyroWave al arrancar (`src/video.cpp:7748`). Clue no tiene PyroWave (no aparece en `ClueClient`). | Inaplicable | fijar en `disabled` y ocultar (ahorra la prueba) |
| Minimum FPS target | `minimum_fps_target` | Se lee en `src/config.cpp:2087`. Reenvía frames cuando la imagen está quieta (`src/video.cpp:5541-5545`). | Vigente | dejar |
| Minimum CPU thread count | `min_threads` | Se lee en `src/config.cpp:1813`. Solo lo usan el escalador por software y los slices del encoder por software (`src/video.cpp:1137`, `:4512`). | Inaplicable | quitar |
| Quantization parameter | `qp` | Se lee en `src/config.cpp:1809` y no tiene ningún consumidor (solo `src/config.h:65`). | Sin efecto | quitar |
| Network recovery (FEC) | `fec_percentage` | Se lee en `src/config.cpp:2253`. Porcentaje de FEC (`src/stream.cpp:2600`, `src/rtsp.cpp:2693-2694`). | Vigente | dejar |
| Max video batch size | `video_max_batch_size_kb` | Se lee en `src/config.cpp:2258`. Tamaño del lote de envío (`src/stream.cpp:2949`). | Vigente | dejar |
| PyroWave critical FEC percentage | `pyrowave_critical_fec_percentage` | Se lee en `src/config.cpp:2257`. Solo para PyroWave (`src/stream.cpp:901`, `:2638`). | Inaplicable | quitar |
| Performance preset | `nvenc_preset` | Se lee en `src/config.cpp:1820`. Preset de NVENC (`src/nvenc/nvenc_base.cpp:390`). | Vigente | dejar |
| Intra refresh | `nvenc_intra_refresh` | Se lee en `src/config.cpp:1827` y nadie lo usa. NVENC usa lo que pide el cliente (`client_config.enableIntraRefresh`, `src/nvenc/nvenc_base.cpp:618`, `src/rtsp.cpp:2447`). | Sin efecto | quitar |
| Spatial AQ | `nvenc_spatial_aq` | Se lee en `src/config.cpp:1822`. Activa `enableAQ` (`src/nvenc/nvenc_base.cpp:499`). | Vigente | dejar |
| Single-frame VBV/HRD percentage increase | `nvenc_vbv_increase` | Se lee en `src/config.cpp:1821`. Agranda el VBV (`src/nvenc/nvenc_base.cpp:505-506`). | Vigente | dejar |
| Use realtime priority in HAGS | `nvenc_realtime_hags` | Se lee en `src/config.cpp:1843`. Pone prioridad de GPU REALTIME o HIGH con HAGS (`src/platform/windows/display_base.cpp:1186`). | Vigente | dejar |
| Prefer lower encoding latency over power savings | `nvenc_latency_over_power` | Se lee en `src/config.cpp:1845`. Se aplica en el perfil del driver NVIDIA (`src/platform/windows/nvprefs/nvprefs_common.cpp:33`). | Vigente | fijar y ocultar (`enabled`) |
| Present OpenGL/Vulkan on top of DXGI | `nvenc_opengl_vulkan_on_dxgi` | Se lee en `src/config.cpp:1844`. También va al perfil del driver NVIDIA (`src/platform/windows/nvprefs/nvprefs_common.cpp:32`). DDA lo necesita para juegos OpenGL o Vulkan. | Vigente | fijar y ocultar (`enabled`) |
| Prefer CAVLC over CABAC in H.264 | `nvenc_h264_cavlc` | Se lee en `src/config.cpp:1826`. Solo aplica a H.264 (`src/nvenc/nvenc_base.cpp:604`). | Vigente | fijar y ocultar (`disabled`) |
| Software preset | `sw_preset` | Se lee en `src/config.cpp:1814`. Solo para x264, x265 y SVT-AV1 (`src/video.cpp:2487`, `:2512`, `:2525`). | Inaplicable | quitar |
| Software tune | `sw_tune` | Se lee en `src/config.cpp:1818`. Solo para encoders por software (`src/video.cpp:2513`, `:2526`). | Inaplicable | quitar |
| UPnP | `upnp` | Se lee en `src/config.cpp:2338-2342`. Abre los puertos en el router (`src/upnp.cpp:394`). | Vigente | dejar |
| Enable network discovery | `enable_discovery` | Se lee en `src/config.cpp:2324`. Publica el host por mDNS para que Clue lo encuentre (`src/main.cpp:1124`). | Vigente | dejar |
| Address family | `address_family` | Se lee en `src/config.cpp:2334`. Elige entre IPv4 e IPv4+IPv6 (`src/nvhttp.cpp:7642`, `src/rtsp.cpp:2938`). | Vigente | dejar |
| Port | `port` | Se lee en `src/config.cpp:2331`. Es el puerto base (`src/network.cpp:185`). | Vigente | dejar |
| Bind address | `bind_address` | Se lee en `src/config.cpp:2335`. Es la IP en la que escucha el host (`src/network.cpp:97`). | Vigente | dejar |
| External IP | `external_ip` | Se lee en `src/config.cpp:2174` y nadie lo usa (solo `src/config.h:324`). | Sin efecto | quitar |
| Ping timeout | `ping_timeout` | Se lee en `src/config.cpp:2221`. Es lo que se espera al cliente al arrancar (`src/rtsp.cpp:964`, `src/stream.cpp:1226`, `:3725`). | Vigente | dejar |
| Control peer timeout | `control_peer_timeout` | Se lee en `src/config.cpp:2228`. Es el timeout del canal de control (`src/stream.cpp:1251`). | Vigente | dejar |
| Enable client pairing | `enable_pairing` | Se lee en `src/config.cpp:2323`. Bloquea los emparejamientos nuevos (`src/nvhttp.cpp:4295`). | Vigente | dejar |
| LAN encryption mode | `lan_encryption_mode` | Se lee en `src/config.cpp:2237`. Cifrado en la LAN (`src/network.cpp:138`). | Vigente | dejar |
| WAN encryption mode | `wan_encryption_mode` | Se lee en `src/config.cpp:2238`. Cifrado en la WAN (`src/network.cpp:140`). | Vigente | dejar |
| ClueHost name | `sunshine_name` | Se lee en `src/config.cpp:2165`. Es el nombre que ve Clue (`src/nvhttp.cpp:1271`, `src/control/control_host_backend.cpp:40`). | Vigente | dejar |
| Environment variable compatibility mode | `envvar_compatibility_mode` | Se lee en `src/config.cpp:2325`. Define el formato de `SUNSHINE_CLIENT_FPS` para los comandos de las apps (`src/process.cpp:1826`). | Vigente | dejar |
| Log level | `min_log_level` | Se lee en `src/config.cpp:2370-2393`. Es el nivel de log (`src/main.cpp:411`, `:435-436`). | Vigente | dejar |
| Enable realtime stats | `realtime_stats_enabled` | Se lee en `src/config.cpp:2452`. Muestrea CPU y GPU "for the web UI" (`src/config.h:534`, `src/host_stats.cpp:38-41`). La app nativa no lo muestra. | Inaplicable | quitar (dudoso: web UI) |
| Update frequency (ms) | `realtime_stats_poll_interval_ms` | Se lee en `src/config.cpp:2453`. Es el intervalo de ese muestreo (`src/host_stats.cpp:44`, `:51`). | Inaplicable | quitar (dudoso: web UI) |
| Chart retention | `realtime_stats_history_retention_seconds` | El host la borra sin leerla porque es una preferencia de la web UI (`src/config.cpp:2455-2467`). | Sin efecto | quitar |
| Max chart points | `realtime_stats_max_history_points` | Igual que la anterior (`src/config.cpp:2459`). | Sin efecto | quitar |
| Pause when tab hidden | `realtime_stats_pause_when_hidden` | Igual que la anterior (`src/config.cpp:2460`). | Sin efecto | quitar |
| Show active sessions card | `realtime_stats_show_active_sessions` | Igual que la anterior (`src/config.cpp:2461`). | Sin efecto | quitar |
| Show host stats card | `realtime_stats_show_host_stats` | Igual que la anterior (`src/config.cpp:2462`). | Sin efecto | quitar |
| Show history charts card | `realtime_stats_show_host_charts` | Igual que la anterior (`src/config.cpp:2463`). | Sin efecto | quitar |
| Show session history card | `realtime_stats_show_session_history` | Igual que la anterior (`src/config.cpp:2464`). | Sin efecto | quitar |
| Persist session history | `session_history_enabled` | Se lee en `src/config.cpp:2180`. Guarda las sesiones en una base de datos (`src/session_history.cpp:36`) que solo lee la web UI (`src/confighttp.cpp`). | Inaplicable | quitar (dudoso: web UI) |
| Session history retention (days) | `session_history_ttl_days` | Se lee en `src/config.cpp:2437`. Igual que la anterior (`src/session_history.cpp:37`). | Inaplicable | quitar (dudoso: web UI) |
| Session history DB size limit (MiB) | `session_history_db_size_limit_mb` | Se lee en `src/config.cpp:2444`. Igual que la anterior (`src/session_history.cpp:39`). | Inaplicable | quitar (dudoso: web UI) |
| Send hardware metrics to streaming clients | `hardware_metrics` | Se lee en `src/config.cpp:2450`. Abre `GET /api/hardware-metrics` (`src/nvhttp.cpp:4093`, `docs/hardware-metrics.md`). Clue no consulta esa ruta: no aparece en `ClueClient`. | Inaplicable | quitar |
| Client hardware metrics interval | `hardware_metrics_interval` | Se lee en `src/config.cpp:2451`. Igual que la anterior. | Inaplicable | quitar |

### Opciones de enums que no aplican

- `encoder`: `quicksync`, `amdvce_ffmpeg`, `amdvce_experimental`, `mediafoundation` y `software`. Solo sirven `""` (Automatic) y `nvenc`.
- `gamepad`: `usbip_ds5`, porque Clue no negocia hápticos PCM. `x360` y `ds4` dependen de que ViGEm esté instalado, mientras que la familia `vhf_*` usa el driver propio.
- `audio_format`: `ac3` y `eac3`, porque Clue no acepta la oferta Dolby.
- `virtual_display_layout`: con la rama de launch modes se ignoran todos los valores. Sin esa rama, `extended_isolated` y `extended_primary_isolated` son variantes que Clue no ofrece.
- `virtual_display_mode`: `disabled` solo tiene sentido para las apps comunes, porque Mirror ya lo hace por su cuenta.
- `rtss_frame_limit_type`: en pantalla virtual con NVIDIA siempre termina en `nvidia reflex`, salvo que el override esté prendido.
- `sw_preset` y `sw_tune`: no aplica ninguna de sus opciones.
- `dd_display_helper_engine`: `legacy` y `v2` son opciones de depuración.
- Captura: la clave `capture` no está en la app, y está bien así porque queda fija en `ddx`. Lo que sí está en la app y es solo de WGC es `wgc_direct_encoder_input`.

### Secciones vacías o que quedan vacías

- Ningún grupo del schema actual está vacío.
- Si se aplican las recomendaciones, quedan vacíos estos grupos de Advanced:
  - "Software encoding"
  - "Encoder selection"
  - "Codec capability"
  - "Pacing integrations"
  - "Remote Monitor"
  - casi todo "History and live diagnostics"
- "RTX HDR" queda con un solo ajuste, que conviene mover a Display.
- "Capture method" queda solo con `wgc_pacing_smoothing`.
- El grupo "Keyboard repeat" mezcla las teclas de Guide con la repetición: conviene renombrarlo o partirlo.
- Video queda con 3 ajustes y Advanced con unos 55.

### Recomiendo quitar de la app de ClueHost

- **Sin efecto:** `qp`, `ignore_encoder_probe_failure`, `nvenc_intra_refresh`, `external_ip`, `rtx_hdr_force_sdr`, `realtime_stats_history_retention_seconds`, `realtime_stats_max_history_points`, `realtime_stats_pause_when_hidden`, `realtime_stats_show_active_sessions`, `realtime_stats_show_host_stats`, `realtime_stats_show_host_charts` y `realtime_stats_show_session_history`.
- **Fijada:** `wgc_direct_encoder_input`.
- **Software, PyroWave o Dolby:** `sw_preset`, `sw_tune`, `min_threads`, `pyrowave_critical_fec_percentage`, `audio_format` y `high_quality_audio`. A `pyrowave` conviene fijarlo en `disabled` y ocultarlo.
- **Funciones que Clue no usa:** `dualsense_haptics_gain`, `hardware_metrics` y `hardware_metrics_interval`.
- **Pantallas:** `dd_wa_dummy_plug_hdr10`, `dd_activate_virtual_display` y `fallback_mode`.
- **Integraciones no expuestas:** `lossless_scaling_legacy_auto_detect`, `rtx_hdr`, `rtx_hdr_sdr_brightness`, `rtx_hdr_middle_gray`, `rtx_hdr_contrast` y `rtx_hdr_saturation`, salvo que se agregue RTX HDR como ajuste por app.
- **Fijar y ocultar:** `encoder` (Automatic) y `rtss_frame_limit_type`.
- **Cuando entre la rama de launch modes:** `virtual_display_layout`.
- **Arreglo aparte, que no es quitar:** corregir el default de `dd_paused_virtual_display_timeout_secs` en el schema de 7200 a 600 y renombrarlo, renombrar `wgc_pacing_smoothing`, y mover y renombrar `rtx_hdr_peak_brightness`.

### Dudosos

- `dd_configuration_option`: ¿en Mirror querés que el host pueda activar el monitor, hacerlo primario o dejarlo como único, o siempre `verify_only` ("como está")?
- `dd_resolution_option`, `dd_refresh_rate_option` y `dd_hdr_option`: ¿Mirror debería forzar "mantener la resolución, la frecuencia y el HDR actuales" en lugar de seguir al cliente?
- `virtual_display_mode`: ¿las apps comunes tienen que poder ir alguna vez a la pantalla física? Si no, fijar `per_client` y ocultarlo.
- `virtual_display_max_clients` y los cinco `remote_monitor_*`: ¿se mantiene la app de sistema Remote Monitor ahora que existe Second screen?
- `enable_input_only_mode`: ¿se usa Remote Input (entrada sin video) desde Clue?
- `dd_virtual_display_permanent_count`: ¿hace falta tener pantallas virtuales fijas aunque no haya stream?
- `key_repeat_delay`, `key_repeat_frequency` y `always_send_scancodes`: ¿VHF viene siempre instalado con ClueHost? Si es así, estos ajustes solo cuentan en el fallback a SendInput.
- `limit_framerate`: ¿Clue manda alguna vez fps distintos en `/launch` y en `maxFPS` (`Game.java:553-554`)? Si nunca pasa, se puede quitar.
- `rtss_allow_virtual_display_override` y `rtss_frame_limit_type`: ¿querés poder salir de Reflex en pantallas virtuales? Si no, fijar las dos y ocultarlas.
- `realtime_stats_enabled`, `realtime_stats_poll_interval_ms` y los tres `session_history_*`: ¿la web UI sigue siendo una superficie soportada de ClueHost? Si no, quitarlos y apagar el historial.
- `legacy_ordering`: ¿en Clue querés el orden del host o el alfabético? Si es el del host, conviene fijarlo en `enabled`.
- Opción `usbip_ds5` de `gamepad`: ¿Clue va a negociar hápticos PCM en algún momento? Si no, sacar la opción.
