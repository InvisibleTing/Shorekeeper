# Shorekeeper

Lector de novelas web para Android: **busca, lee, descarga, traduce y exporta** en un solo lugar.

## Qué hace

- **Biblioteca** con portadas, categorías, filtros y «Continuar leyendo».
- **Tres tipos de fuentes**
  - **Pegar un enlace** de cualquier novela: más de 400 sitios conocidos (reglas de lightnovel-crawler) y detección automática para el resto.
  - **Plugins de LNReader**: se instalan desde su repositorio y permiten buscar en cientos de sitios con portadas.
  - **Reglas JSON**: incluidas (familias Madara, NovelFull, FreeWebNovel y MangaStream) y propias.
- **Búsqueda global** en varias fuentes a la vez.
- **Lector** con temas (Noche, Mar, AMOLED, Papel, Sepia), letra, tamaño, interlineado, márgenes, pantalla completa y teclas de volumen.
- **Traducción** de capítulos (Google, con respaldo de ML Kit en el teléfono) y **lectura en voz alta**.
- **Descargas** en segundo plano con notificación de progreso.
- **Exportar** a EPUB, PDF o DOCX (también traducido) en `Descargas/Shorekeeper`.
- **Importar** EPUB y TXT.
- **Novedades**: revisa capítulos nuevos de tu biblioteca.
- Actualización automática desde GitHub Releases, guía rápida, español e inglés, y botón «Copiar informe de errores».

## Instalar

Descarga el APK de la última versión en [Releases](https://github.com/InvisibleTing/Shorekeeper/releases):
`arm64-v8a` para la mayoría de teléfonos actuales, o `universal` si no estás seguro.
Después, la app avisa sola cuando hay una versión nueva.

## Reglas JSON propias

En Explorar → **Mis reglas** puedes pegar una regla o el enlace a un archivo con varias:

```json
{
  "id": "misitio",
  "name": "Mi sitio",
  "lang": "es",
  "site": "https://misitio.com/",
  "search":  { "url": "{site}?s={q}&page={page}", "item": ".novel-item", "link": "a", "title": ".title", "cover": "img" },
  "popular": { "url": "{site}populares?page={page}", "item": ".novel-item" },
  "chapters": "ul.chapters a",
  "content": "#chapter-content"
}
```

Si el sitio usa una plantilla conocida basta con `"family": "madara"` (o `novelfull`, `freewebnovel`, `mangastream`).

## Créditos

Shorekeeper es software libre bajo **GPL-3.0**.

- [lightnovel-crawler](https://github.com/lncrawl/lightnovel-crawler) (GPL-3.0): selectores de sitios y familias de plantillas.
- [WebToEpub](https://github.com/dteviot/WebToEpub) (GPL-3.0): referencia para detección de contenido y EPUB.
- [LNReader](https://github.com/LNReader/lnreader) (MIT): formato de plugins compatible.
- Quetzal Crawler: rastreador, traductor y generadores de EPUB/PDF/DOCX.
- cheerio, htmlparser2, dayjs, @noble/ciphers (MIT) · OkHttp, Jsoup, Coil, ML Kit, Jetpack Compose · fuente Lora (SIL OFL).

Para compilar, mira [COMPILAR.md](COMPILAR.md).
