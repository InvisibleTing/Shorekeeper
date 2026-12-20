# Compilar Shorekeeper

## Con GitHub Actions (recomendado, sin computadora)

### Secretos (una sola vez)
En el repositorio: **Settings → Secrets and variables → Actions → New repository secret**. Crea estos 4:

| Secreto | Contenido |
|---|---|
| `SIGNING_KEY` | La llave de firma en base64 |
| `ALIAS` | Alias de la llave |
| `KEY_STORE_PASSWORD` | Contraseña del almacén |
| `KEY_PASSWORD` | Contraseña de la llave |

La llave **nunca** se regenera: si cambia, Android no deja instalar las versiones nuevas encima de las viejas. Guarda una copia fuera del repositorio.

### Publicar una versión
1. Sube `VERSION` en `version.properties` (por ejemplo `0.1.1`).
2. Crea `novedades/v0.1.1.md` con las novedades (se muestran en el Release y dentro de la app).
3. **Actions → "Publicar Shorekeeper" → Run workflow**.
4. Se crea el Release `v0.1.1` con los APK (`arm64-v8a`, `armeabi-v7a`, `x86_64` y `universal`).

Cada subida a `main` ejecuta además **"Comprobar compilación"** (versión de prueba, sin firmar con la llave final).

## En una computadora

Requisitos: JDK 17, Android SDK 34, Gradle 8.9 y Node 20.

```bash
bash plugin-runtime/build.sh      # empaqueta cheerio/dayjs para los plugins
gradle assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/`.

Para una versión firmada, define `KEYSTORE_FILE`, `KEY_ALIAS`, `KEY_STORE_PASSWORD` y `KEY_PASSWORD` y ejecuta `gradle assembleRelease`.

## Estructura

- `app/src/main/java/.../` — código Kotlin (Compose).
  - `Sources.kt` enlace directo, reglas JSON y registro de fuentes · `Plugins.kt` motor de plugins de LNReader.
  - `Crawler.kt` / `SiteRules.kt` rastreador y reglas de sitios · `Translator.kt` traducción.
  - `ReaderScreen.kt` lector · `Splash.kt` animación de entrada.
- `app/src/main/assets/rules.json` — reglas generadas desde el índice de lightnovel-crawler.
- `app/src/main/assets/runtime/` — entorno JavaScript de los plugins.
- `plugin-runtime/` — bibliotecas que se empaquetan al compilar.
- `tools/splash_preview.html` — vista previa de la animación de entrada en el navegador.
- `novedades/` — notas de cada versión.
