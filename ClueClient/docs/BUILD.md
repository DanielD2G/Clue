# Cómo compilar Clue (Windows)

Pasos para preparar la máquina de build. Se probaron en Windows 11 con Git Bash.

1. **JDK 21:**

   ```powershell
   winget install --id EclipseAdoptium.Temurin.21.JDK -e
   ```

   Después, apuntá `JAVA_HOME` a `C:\Program Files\Eclipse Adoptium\jdk-21.*-hotspot`.

2. **Android command-line tools.** Descargá `commandlinetools-win-*_latest.zip` de `https://dl.google.com/android/repository/` y descomprimilo de modo que quede `%LOCALAPPDATA%\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat`.

3. **Licencias del SDK.** Tenés que leerlas y aceptarlas vos:

   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat" --licenses
   ```

4. **Paquetes del SDK:**

   ```powershell
   sdkmanager "platform-tools" "platforms;android-37.0" "build-tools;37.0.0" "ndk;29.0.14206865"
   ```

5. **`ClueClient/local.properties`.** No se versiona. Contiene una sola línea:

   ```
   sdk.dir=C\:\\Users\\<usuario>\\AppData\\Local\\Android\\Sdk
   ```

6. **Build de debug:**

   ```bash
   cd ClueClient && ./gradlew :app:assembleNonRootDebug
   ```

   El APK queda en `app/build/outputs/apk/nonRoot/debug/`.

Los tests de JVM se corren con:

```bash
./gradlew :app:testNonRootDebugUnitTest
```

## Instalar en la tablet

Para compilar e instalar la release en el dispositivo conectado:

```bash
tools/build-install.sh release
```

En HyperOS (Xiaomi/POCO) hay que activar "Instalar vía USB" en las opciones de desarrollador. Además, la primera vez hay que aceptar en la tablet el aviso de instalación; si no se activa esa opción, la instalación falla con `INSTALL_FAILED_USER_RESTRICTED`.

## Variantes: estándar y "game"

- **Estándar** (`./gradlew :app:assembleNonRootRelease`): sin `android:isGame` ni `appCategory="game"`. Es la predeterminada, porque Legion Space de Lenovo limita a 120 Hz a las apps de juego (ver `docs/measurements/2026-11-08-tb323fu-165hz.md`).
- **Game** (`./gradlew :app:assembleNonRootRelease -PclueGameCategory`): suma `src/gameCategory/AndroidManifest.xml` encima del manifest principal y declara la app como juego. Sirve para los modos de juego de otros fabricantes, por ejemplo Game Turbo en Xiaomi.

Las dos tienen el mismo `applicationId`: si están firmadas con la misma clave, una se instala encima de la otra sin perder los datos ni el emparejamiento.

## Versión

La versión vive en un solo lugar: `clueVersion` en `ClueClient/gradle.properties` (hoy `0.1.0`).

- `versionName` es `clueVersion` tal cual, y "Acerca de Clue" (Ajustes → Clue) la muestra.
- `versionCode` se calcula en `app/build.gradle` como `MAYOR*1000000 + MENOR*10000 + PARCHE*100 + N`, donde `N` es el número de candidata (`-rc.N`, de 1 a 98) o 99 para la versión final. Por ejemplo, `0.1.0-rc.1` da 10001 y `0.1.0` da 10099. Cada versión se instala encima de la anterior. Los builds anteriores a 0.1.0 tenían `versionCode` 1.
- Para una candidata no se toca el archivo: CI pasa `-PclueVersion=0.1.0-rc.1`.

## CI (GitHub Actions)

`.github/workflows/build-apk.yml`, en la raíz del repo, corre en cada push a `main`, en cada PR y a mano (`workflow_dispatch`):

1. Corre los tests de JVM.
2. Compila las dos variantes de release.
3. Comprueba cada APK: que solo la "game" declare `isGame`, que el paquete sea `com.clue.client`, la versión y la firma (`apksigner`).
4. Sube `clue-<versión>-standard.apk`, `clue-<versión>-game.apk` y `SHA256SUMS.txt` como artefacto `clue-apks` de la corrida.

## Publicar una versión

1. Si es una versión nueva, subí `clueVersion` en `gradle.properties` y mergealo a `main`.
2. Generá el release, de una de estas dos formas:
   - Pusheá un tag: `git tag v0.1.0 && git push origin v0.1.0` (o `v0.1.0-rc.1` para una candidata).
   - O corré el workflow a mano con la versión, sin crear el tag: `gh workflow run build-apk.yml -R DanielD2G/Clue --ref main -f version=0.1.0`.
3. CI compila con esa versión exacta y crea un release **en borrador** `v<versión>`, con los dos APK, `SHA256SUMS.txt` y notas (qué APK usar, cómo instalar, SHA-256 y los PR desde el release anterior; el primero lista todos los PR mergeados hasta ese momento). Las candidatas `-rc.N` se marcan como prerelease.
4. Revisá el borrador en [Releases](https://github.com/DanielD2G/Clue/releases) y publicalo a mano. Si no había tag, GitHub lo crea al publicar, sobre el commit que se compiló.

La versión del tag tiene que coincidir con `clueVersion` (sin el `-rc.N`); si no, el workflow falla. Si se vuelve a correr para una versión que todavía es borrador, reemplaza ese borrador; si ya está publicada, falla.

**Firma.** Para que los APK de CI se puedan instalar encima de una instalación existente, hacen falta cuatro secrets en el repo (Settings → Secrets and variables → Actions). Ya están cargados desde noviembre de 2026. Si hubiera que volver a cargarlos, lo hace el dueño del repo, con la misma clave de siempre:

```bash
base64 -w0 ClueClient/clue-release.jks | gh secret set CLUE_KEYSTORE_BASE64 -R DanielD2G/Clue
gh secret set CLUE_KEYSTORE_PASSWORD -R DanielD2G/Clue
gh secret set CLUE_KEY_ALIAS -R DanielD2G/Clue
gh secret set CLUE_KEY_PASSWORD -R DanielD2G/Clue
```

(Los tres últimos piden el valor por teclado; son los mismos que están en `keystore.properties`). Sin esos secrets, los builds de ramas se firman con la clave de debug y el nombre del APK termina en `-debugsigned`: se pueden instalar en un equipo limpio, pero no encima de la release. Un release sin esos secrets falla en vez de salir con la firma equivocada.
