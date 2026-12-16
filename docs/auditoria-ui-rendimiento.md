# Auditoría UI · rendimiento · código — Xuper (KMP)

Fecha: 2026-12-15 · Alcance: `core`, `app-mobile`, `app-tv`, `desktop` (23.025 líneas Kotlin)
Método: checklist de las 12 skills instaladas (`adaptive`, `jetpack-compose-performance`,
`compose-performance`, `compose-animations`, `compose-focus-navigation`,
`compose-component-design`, `compose-multiplatform-patterns`, `kotlin-patterns`,
`android-clean-architecture`, `frontend-design`, `ui-ux-pro-max`, `emil-design-eng`),
con sus referencias internas de performance (estado/estabilidad, layouts, lazy layouts,
animación, efectos/hilos, gráficos) y búsquedas de `ui-ux-pro-max` (sistema de diseño
«streaming dark/OLED», foco TV, contraste). Todo hallazgo cita archivo; lo no verificado
en dispositivo se marca como *verificar*.

Medido en esta auditoría:

- `:app-tv:assembleRelease` y `:app-mobile:assembleRelease` OK (R8 + shrink): **2,8 MB** cada APK (dex 4,1–4,2 MB).
- `:desktop:test` en verde. `:core:jvmTest`: 117 tests, **9 fallos**, todos de red contra el portal real (`IntegrationTest`, `PortalMovilTest`, `ReproduccionTest`, `RealVersionRecoveryTest`, `DebugTest`): el portal responde «versión dejó de usarse» y uno agota el timeout de 1 min.
- CI (`.github/workflows/ci.yml`) solo ejecuta `--tests "com.xuperclean.core.update.*"` + `assembleDebug` + `desktop:compileKotlin`.

## Lo que ya está bien (no tocar sin medir)

- **Imágenes en gama baja**: Coil con `allowRgb565`, memoria 25 %, disco 128 MB, fetch=IO×4 / decode=IO×2,
  `crossfade(false)`, pósters «icon» 262×370 en tarjetas y pinceles precalculados
  (`XuperTvApp.kt`, `PosterImage.kt` en las 3 apps).
- **Foco TV**: tokens propios `tvFocusBorder`/`tvCardColors`/`tvChipColors` que evitan el destello
  blanco de tv-material y garantizan contraste al enfocar (`ui/theme/TvColors.kt`).
- **Legibilidad TV**: lienzo virtual de 1024 dp con densidad escalada (`AppRoot.kt` TV) y
  tipografía sin fuentes descargadas; menú lateral con icono+texto+contenedor (no solo color).
- **Listas**: `key` estable (`contentId`/`channelCode`/`assetId`) en todos los `items()` de lazy layouts.
- **Red**: un solo `OkHttpClient` compartido (portal+Coil+Media3), DNS DoH con caché, caché en memoria
  del portal y recuperación de kick con `Mutex` (`SessionManager`); episodios de copias en paralelo.
- **Progreso**: guardado cada 15 s durante la reproducción y reanudación por episodio real (#8).
- **Build release**: R8 + `isShrinkResources` + reglas de serialización correctas; APK pequeño pese a
  `material-icons-extended`. Sin colores hex fuera de temas salvo 3 casos en reproductores.

## Hallazgos

Severidad: **P0** = afecta fluidez/uso en TV gama baja o corrección · **P1** = degrada UX o
mantenibilidad de forma medible · **P2** = polish/higiene.

### P0 — Rendimiento y uso en TV gama baja

| # | Hallazgo | Evidencia |
|---|---|---|
| 1 | **Se pierde scroll y foco al navegar.** No hay ni un `rememberSaveable` ni `rememberLazyListState/GridState` en todo el proyecto. Cambiar de pestaña o abrir un detalle desmonta la pantalla (`when(tab/overlay)` en `AppRoot` TV y `AnimatedContent` en móvil) y al volver la lista empieza de cero. | `grep rememberSaveable` = 0; `app-tv/ui/AppRoot.kt`, `app-mobile/ui/AppRoot.kt` |
| 2 | **El reproductor recompone entero 2 veces/s.** Un `LaunchedEffect` con `while(true)+delay(500)` escribe `positionMs`, `durationMs`, `bufferedMs`, `isPlaying` leídos en composición: recompone el `PlayerScreen` completo (1.207 líneas TV, 2 bucles en móvil de 1.783, 1 en desktop de 1.307) aunque el overlay esté oculto. Las lecturas deben diferirse a la barra de progreso (Draw/Layout). | `app-tv/ui/player/PlayerScreen.kt:481`, `app-mobile/.../PlayerScreen.kt:668,900` |
| 3 | **Sin foco inicial/restaurado en TV.** Solo hay `FocusRequester` en `LiveScreen` (chips/grid, sin petición inicial en `LaunchedEffect`) y en el reproductor. Al entrar en un detalle o volver de él, el foco no se coloca ni se restaura por id; depende del orden de composición. | `grep FocusRequester` = solo Live/Player; `DetailScreen`, `DestacadosScreen`, `CatalogScreen`, `SearchScreen` TV |
| 4 | **Búfer de 120 s sin techo de resolución.** `DefaultLoadControl` 15 s/120 s/2,5 s/5 s en TV sin `TrackSelectionParameters` que limite vídeo al tamaño del panel: en un TV de 1 GB con HLS de bitrate alto el búfer solo ya son decenas de MB. En móvil hay otro ajuste distinto y desktop usa mpv: tres políticas sin criterio único. | `app-tv/.../PlayerScreen.kt:347-350`, `app-mobile/.../PlayerScreen.kt:416` |
| 5 | **Arranque de reproducción en serie.** `sano()` prueba las fuentes VOD una a una (`indexOfFirst` secuencial, timeout 5 s por fuente) antes de reordenar: con CDN muertos, «Conectando…» puede tardar N×5 s. | `XuperRepository.kt` (×3): `vodStreams()`/`sano()` |
| 6 | **Capa de datos triplicada y divergente.** `XuperRepository` existe en las 3 apps con similitud 89 % (móvil–TV), 81 % (móvil–desktop), 76 % (TV–desktop); igual `WatchStore`, `NetProvider`, `DohDns` (86 líneas ×3), `OkHttpEngine`, `AppUpdates`, `UiState`, `PosterImage`. Las copias ya divergen: solo TV cachea categorías/columnas live; desktop tiene métodos propios. Cada arreglo hay que hacerlo 3 veces y ya no coincide. | `diff` entre `app-*/data/XuperRepository.kt`, `net/`, `update/` |

### P1 — Rendimiento, UX e/a11y y mantenibilidad

| # | Hallazgo | Evidencia |
|---|---|---|
| 7 | **`contentType` ausente en todos los lazy layouts** (solo existe el campo del modelo). Compose no puede reutilizar slots al reciclar en scroll rápido; en TV gama baja es jank directo. | `grep contentType` en UI = 0 usos en layouts |
| 8 | **Cálculos sin `remember` en composición**: `filter` de filas en `Destacados/HomeContent`, `state.value.filter(kind.matches)` por recomposición en `CatalogScreen`, `flatMap+map+SeriesGrouping` en `SearchScreen`, `toVodAsset()` crea instancia nueva en cada recomposición del detalle (rompe el skipping de `DetailContent`), `episodios.chunked()` repetido, y en `LiveScreen` se normaliza (NFD + regex) cada canal en cada tecla. | `DestacadosScreen.kt:65`, `CatalogScreen.kt:53`, `DetailScreen.kt:90,175`, `LiveScreen.kt:123` |
| 9 | **`BoxWithConstraints` + troceado manual de episodios.** El detalle calcula columnas, trocea episodios en filas (`itemsIndexed` con **claves por índice** `"ep-row-$fila"`) y compensa con `bringIntoViewRequester`. Debe ser un grid lazy (`GridCells.Adaptive`) con claves de episodio. | `app-tv/ui/detail/DetailScreen.kt:175-280` (igual en móvil) |
| 10 | **Grids fijos no adaptativos** en Android: `Fixed(4)` TV, `Fixed(3)/Fixed(2)` móvil, `Fixed(3)` búsqueda, frente a `Adaptive` en Live TV y todo desktop. En tablet/plegable/ventana pequeña las tarjetas no respiran; contradice `adaptive`. El escalado de densidad TV mitiga en TV, no en móvil. | `CatalogScreen.kt` (móvil/TV), `SearchScreen.kt` |
| 11 | **Errores sin salida**: ~20 `EmptyState` muestran el mensaje técnico (`state.message`) sin botón de reintentar ni acción; no hay stale-data mientras se recarga. Patrones de `frontend-design`/`ui-ux-pro-max`: el error debe indicar qué hacer. | `EmptyState(...)` en las 3 apps; `UiState.kt` |
| 12 | **Sin `collectAsStateWithLifecycle`** (6 sitios) y pila de navegación manual con `remember` (sin `rememberSaveable`): en segundo plano se sigue colectando y la muerte de proceso pierde pestaña/pila/posición del reproductor (el manifiesto lo enmascara con `configChanges`, que `adaptive` prohíbe). | `AppRoot`/`SettingsScreen` ×3; manifiestos |
| 13 | **Logs de red en release**: `OkHttpEngine` hace `Log.d` de URL, cabeceras truncadas y 240 chars del cuerpo en **cada** petición, sin guarda `BuildConfig.DEBUG` (allocations + fuga de licencias a logcat). `DohDns` crea un `OkHttpClient` nuevo por lookup DoH (hilos/pools sin cerrar) y su caché no expira nunca. | `net/OkHttpEngine.kt`, `net/DohDns.kt` |
| 14 | **Cachés sin límites ni TTL**: `liveColumnCache` (mapa por categoría) y `homeCache` viven para siempre; `homeAssets()`/`assetsByProgramType()` recalcan `distinctBy` completo en cada llamada. El `Mutex` de repositorio se mantiene durante la red, serializando peticiones lentas. `Regex` se recompila por POST en `portalPost`. | `XuperRepository.kt` (×3) |
| 15 | **Sin baseline profile de la app** ni benchmark: solo existen los art-profile de librerías. El primer scroll/arranque en frío en gama baja paga JIT completo en las rutas de navegación. `minSdk=23` además amplía la matriz. | `build.gradle.kts` ×3, sin `profileinstaller` |
| 16 | **CI no valida lo que importa**: solo tests de update + `assembleDebug`. Un roto de R8/release, un test de parsing o el código de desktop pasan en verde. No hay lint ni detekt ni `.editorconfig`. | `.github/workflows/ci.yml` |
| 17 | **Tests live mezclados con unitarios**: 9 tests pegan al portal real (fallan hoy por build retirado; uno tarda 1 min y agota el timeout). Deben vivir en un sourceSet/tarea separada, fuera de la suite por defecto. | `core/src/jvmTest` (`IntegrationTest`, `DebugTest`,…) |
| 18 | **Temas/tokens triplicados con deriva**: el mismo esquema de color se copia en 3 `Theme.kt` (la tipografía ya difiere entre móvil y desktop). Oscuro fijo en las tres plataformas (sin modo claro ni dinámico: decisión a confirmar). Colores sueltos en reproductores (`0xE6100B19`, `0xFFB3B3B3`) y radios `8.dp` hardcodeados en `PosterImage`. | `ui/theme/Theme.kt` ×3, `PlayerScreen.kt` ×3 |
| 19 | **SN de dispositivo hardcodeado** y `var sn` público mutable en el repositorio (×3). Si rota la cuenta, hay que tocar código en 3 sitios. | `XuperRepository.kt:40` |
| 20 | **Hero arbitrario y doble foco**: el hero es «el primer asset de la primera fila» sin criterio editorial; y contiene un `Surface` clicable **y** un `Button` con la misma acción (dos paradas de foco para lo mismo). | `DestacadosScreen.kt:66-152` |
| 21 | **Detalle: la sinopsis va después de episodios**, bajo el fold; `EpisodeCard` solo muestra «Episodio N» sin título, progreso, visto ni «siguiente» — `WatchStore.findEpisode` existe pero la UI no lo usa. | `DetailScreen.kt` TV/móvil/desktop |
| 22 | **Accesibilidad**: `PosterImage` pone `contentDescription = asset.name` en cada tarjeta aunque el título ya está como texto (TalkBack lo duplica todo); el reproductor TV usa zonas manuales sin semántica (invisible para lectores y para el foco real); textos de 11–12 sp en TV (etiquetas, tiempos del reproductor) quedan pequeños a 3 m. | `PosterImage.kt`, `PlayerScreen.kt` (TV), `Theme.kt` |
| 23 | **Ajustes vacíos en TV**: solo actualizaciones y «acerca de». No hay UI para idioma de audio/subtamaño por defecto (preferencias que sí existen en `WatchStore`), calidad máxima, ni limpiar la caché de imágenes (128 MB de disco sin válvula). | `app-tv/ui/settings/SettingsScreen.kt` |

### P2 — Higiene y polish

| # | Hallazgo | Evidencia |
|---|---|---|
| 24 | **Animaciones que fuerzan layout**: `BotonOverlay`/`BarraProgreso` animan altura/grosor con `animateDpAsState` (re-mide cada frame); debe ser `graphicsLayer.scale` (solo Draw). La animación de carga lee `alpha` en composición. | `PlayerScreen.kt:1038,1080`, `UiState.kt:69` |
| 25 | **Motion casi inexistente** (TV: ninguna transición entre pantallas —decisión documentada y defendible en 1 GB, pero un fade corto en overlay de detalle daría continuidad—; móvil: `AnimatedContent` compone entrante+saliente 180 ms). Sin transiciones de póster compartido: correcto no ponerlas en TV; valorar solo en móvil. | `AppRoot.kt` ×3 |
| 26 | **Build duplicado sin catálogo de versiones**: `app-tv` y `app-mobile` repiten ~120 líneas de versión/firma; versiones de dependencias escritas a mano en cada módulo. | `app-tv/build.gradle.kts`, `app-mobile/build.gradle.kts` |
| 27 | **`material-icons-extended` completo** para ~24 iconos usados. R8 lo recorta en release (APK 2,8 MB ✓) pero infla debug y tiempos de build en gama baja de desarrollo. | `build.gradle.kts` ×3 |
| 28 | **Desktop: 5 pantallas en un archivo** (`AppRoot.kt`, 700 líneas) y código de diagnóstico/pruebas (`TestMpv.kt`, `tools/Diagnose.kt`, `PlayerProbe.kt`…) compilado en el `main` que se empaqueta en el MSI. En TV, `EmptyState` vive en un archivo llamado `AssetCard.kt`. | `desktop/ui/AppRoot.kt`, `desktop/TestMpv.kt`, `app-tv/ui/common/AssetCard.kt` |
| 29 | **`Thread.sleep(30)` en ruta de comandos mpv** (hasta 90 ms) ejecutado desde quien llama —si es el hilo UI, micro-congelamiento— y `WatchStore.save()` decodifica/recodifica todo el historial en cada guardado (cada 15 s al reproducir). | `MpvPlayer.kt:226`, `WatchStore.kt` |
| 30 | **Búsqueda TV sin botón de borrar** y sin foco inicial en el campo; el comentario de `LiveScreen` menciona un icono de limpiar que el código ya no tiene. Pico de latencia al escribir con mando sin el umbral/debounce consistente entre pantallas (Live filtra en local, Explorar busca al servidor con 600 ms). | `SearchScreen.kt` TV, `LiveScreen.kt` |

## Plan de implementación (por fases, ordenadas por ROI/riesgo)

Cada fase es entregable por separado y verificable; no se toca la del `main` visible
ni se hace commit (lo dejas tú, ver `AGENTS.md`).

### Fase 0 — Medir antes de tocar (S)
1. Activar informes del compilador Compose (`classes.txt`/`composables.txt`) como tarea de verificación y guardar la línea base: estabilidad de `VodAsset`/modelos y params de pantallas calientes. Criterio: informe accesible desde Gradle sin ensuciar el build normal.
2. Generar un *baseline profile* de la app recorriendo inicio→scroll→detalle→reproductor en emulador TV 720p, e instalarlo con `profileinstaller`. Criterio: `compileReleaseArtProfile` incluye rutas propias; arranque en frío medido antes/después.
3. Congelar línea base: tamaño APK release (hoy 2,8 MB), tiempo de primer frame y test de scroll en el perfil de emulador anterior. Todo cambio posterior se compara contra esto.

### Fase 1 — Rendimiento visible en TV gama baja (M)
1. **Reproductor: lecturas diferidas.** La posición se lee solo donde se pinta (barra/times con lambda a Draw o `snapshotFlow` acotado al subárbol), sin escribir estado cada 500 ms en la pantalla completa. Guardar progreso con el mismo muestreo (15 s) pero fuera del camino de composición. Aplicar a TV, móvil (quitar el doble bucle) y desktop.
2. **`contentType`** en todos los `items()`/`item()` de lazy (card, hero, fila, episodio, canal, chip) con claves ya existentes.
3. **Derivaciones cacheadas**: `remember` para filas filtradas, filtro de catálogo, resultado de búsqueda y agrupación de series, índice normalizado de canales en vivo (precalcular nombre sin tildes una vez por lista), `toVodAsset()` del detalle memorizado y episodios en `LazyVerticalGrid` con `GridCells.Adaptive(130.dp)` y claves por episodio — fuera `chunked`/`BoxWithConstraints`/`bringIntoViewRequester`.
4. **`sano()` en paralelo con presupuesto**: sondear fuentes con `async` y quedarse con la primera sana con timeout total (~2 s); si ninguna responde, orden por defecto y que ExoPlayer reintente.
5. **Búfer y resolución por dispositivo**: bajar el máximo de búfer en TV (p. ej. 60 s) y limitar la pista de vídeo con `TrackSelectionParameters` al menor entre resolución del panel y un tope configurable; unificar criterio TV/móvil (desktop/mpv: `cache-secs` equivalente).
6. **Limpieza de red**: guardar `Log.d` tras `BuildConfig.DEBUG` (y no volcar cabeceras/cuerpos nunca), `OkHttpClient` único y perezoso en `DohDns` con caché DNS con TTL, y `Regex` precompilados en `portalPost`.

### Fase 2 — Estado, navegación y foco TV (M)
1. **Estado guardable**: `rememberSaveable` para pestaña, pila (Saver por `contentId` + re-resolución), consultas y filtros; `rememberLazyListState/GridState` elevado por pantalla para conservar scroll al volver de detalle y al cambiar de pestaña.
2. **Foco explícito** (skill `compose-focus-navigation`): `LaunchedEffect` con `FocusRequester` al entrar en Detalle (botón Reproducir) y al volver (restaurar por `contentId` con mapa de requesters por id en grids); foco inicial en campos de búsqueda; `focusProperties` solo para excepciones reales (salir del teclado a chips, como ya hace Live). Sin requesters en cuerpo de composición.
3. **Tests de foco**: los primeros tests de UI Android (`androidTest` con `createComposeRule`): recorrer con `performKeyInput` Destacados→Detalle→Reproducir→Atrás y afirmar foco/scroll restaurados; Live: chips→grid. Esos tests no existían (0 en el proyecto).

### Fase 3 — Una sola capa de datos y UI compartida (L)
1. Mover a `core/src/jvmMain` (ya es JVM en Android y desktop) lo idéntico: `OkHttpEngine`, `DohDns`, `NetProvider`, y un `XuperRepository` común parametrizado por motor HTTP y por un puerto de persistencia (`WatchProgressStore`). La caché en memoria pasa a tener TTL y límite (p. ej. LRU de columnas live); `homeAssets()` se calcula una vez y se cachea. Las tres apps conservan solo su `WatchStore` concreto (SharedPreferences/archivo) tras la interfaz — desaparece la divergencia TV/móvil en `liveCategories`.
2. Mover a `core/commonMain` con Compose Multiplatform: tokens de tema (color/tipografía/formas; TV conserva `TvColors` tv-material encima), `UiState`+`rememberAsync`, `LoadingState`, `EmptyState`, `PosterImage`, y navegación «pestañas+pila» común. Los `Theme.kt` por app solo fijan tipografía/escala y el tema TV.
3. Sustituir el SN hardcodeado por el del `identityStore` (con el valor actual solo como semilla de migración si la auditoría de cuenta lo exige) y encapsular `sn`.
4. Criterio: -60 % de líneas duplicadas en data/ui-common; un arreglo en repositorio aplica a las tres plataformas; tests existentes verdes sin tocar asserts.

> **Estado (0.2.10)**: hecho 3.1 y 3.3, y la parte segura de 3.2. El código común vive en una fuente intermedia nueva `core/src/sharedJvmMain` (los targets `jvm()` y `androidTarget()` no comparten `jvmMain`: cada uno tiene sus propios actuals; OkHttp entra ahí con `api 4.12.0`, la versión que ya resolvía Android vía media3/Coil, y desktop conserva su 5.2.1 directa). Movidos: `LegacyTls`, `DohDns(useLegacyTls)`, `OkHttpEngine(cliente, debugLog)`, fábrica `NetClient.create(...)` con los perfiles de timeouts de cada app, y `XuperRepository` común parametrizado por `(httpEngine, probeClient, PortalStore)` con cachés LIVE con TTL (10 min) y LRU acotado (24 columnas) para las tres apps. Cada app conserva un objeto `XuperRepository` delegante de ~100 líneas y adaptadores `PortalStore` de 4 métodos sobre su `WatchStore`; `VodStream`/`LiveStream` se aliasan desde el core para no tocar imports. El `var sn` público y el SN fijo desaparecen de producción: la única fuente es el `IdentityStore` persistido (el literal histórico queda solo en fixtures de test). De UI común se movieron `UiState`+`rememberAsync` y `PosterImage` (con `preferPosterFirst` para la divergencia TV de calidad de imagen); quedan por app, a propósito, `LoadingState` (tamaños y material distintos: `tv-material3` en TV), `EmptyState` (cada app lo define en un archivo distinto) y los `Theme.kt` (escala/tipografía propias): moverlos exigiría unificar tv-material3 con material3 y tocar hero/detalle sin poder verificar en TV real. Duplicación de lógica en estas capas: ~2170 → ~1290 líneas totales (-40 %) y la lógica repetida en ≥2 copias cae ~80 %.

### Fase 4 — UI bonita, intuitiva y accesible (M)
1. **Portada**: criterio de hero (póster disponible + metadatos) y un único objetivo focuseable («Ver ahora» semántico, sin `Surface`+`Button` duplicados); en móvil, el toque abre detalle igual que hoy.
2. **Detalle**: sinopsis junto al hero; `EpisodeCard` con título si existe, barra de progreso y marca de visto desde `WatchStore.findEpisode`, y destacado de «siguiente episodio». Meta con separadores ya existentes, sin formatear por recomposición.
3. **Errores accionables**: `UiState.Error` con mensaje humano + botón «Reintentar» focuseable (rellama al `rememberAsync` con contador de intento); nunca la excepción cruda en pantalla. Vacíos con llamada a la acción («Buscar de nuevo», «Ir a TV en vivo»).
4. **Ajustes útiles en TV**: idioma de audio por defecto, tamaño de subtítulos, calidad máxima, y «Limpiar caché de imágenes» (Coil), reutilizando preferencias que ya existen en `WatchStore`. Misma superficie en móvil/desktop donde aplique.
5. **Accesibilidad y legibilidad**: pósters decorativos con `contentDescription=null` cuando hay título en texto; semántica de estado en controles del reproductor; mínimo de texto en TV 14 sp (subir `labelSmall/bodySmall` en tema TV); foco visible ≥3 dp ya existente, verificado en capturas.
6. **Motion con criterio** (skills `compose-animations` + `emil-design-eng`, adaptadas a TV gama baja): mantener sin transición lateral en TV (documentado) pero fade corto (120–150 ms) para overlay/detalle si la Fase 0 no muestra coste; `BotonOverlay`/barra con `graphicsLayer` en vez de animar `Dp`; pulse de carga solo en Draw (`alpha` diferido); respetar duración del sistema. Poster como `enum PosterQuality { LIST, DETAIL }` en lugar del booleano `light`, y `Modifier` aplicado siempre en la raíz.
7. **Búsqueda**: botón de borrar en ambos campos, debounce único (400–600 ms) y foco inicial en el campo al entrar en Explorar.

> **Estado (0.2.11)**: hechos 4.1 (hero con criterio `heroDestacado()` compartido en core, un solo objetivo focuseable en TV, tarjeta completa tocable en móvil/desktop), 4.2 (sinopsis junto al hero en TV/desktop; `EpisodeCard` con título limpio, progreso, «Visto ✓» y «Siguiente» desde una sola lectura `porEpisodio()`; `MetaLine` memoizada), 4.3 (`ErrorState` por app con «Reintentar» —autoenfoque en TV— y secundaria «Ir a TV en vivo»; `textoErrorAmable()` en core; vacíos con acción «Buscar de nuevo»), 4.4 salvo calidad máxima (tarjeta «Reproducción» en las tres apps: idioma de audio `lat/spa` sobre la preferencia existente, tamaño de subtítulos 85–150 % persistido y aplicado por el reproductor —antes la escala se reseteaba cada vez—, y «Limpiar caché de imágenes» Coil con `runCatching`; la calidad máxima queda diferida: la Fase 1 ya limita el vídeo a 1080p y fijar topes de pista por ajuste exige prueba en dispositivo), 4.5 parcial (tipografía TV mínima 14 sp en `bodySmall/labelMedium/labelSmall`; póster decorativo con título → `contentDescription=null` en el `PosterImage` común; el resto ya tenía semántica), 4.6 diferido a propósito (el fade de overlay en TV y la barra con `graphicsLayer` exigen medir coste de fotograma en TV gama baja; desktop ya desvanece 180/140 ms; renombrar el booleano `light` a `enum PosterQuality` es churn sin beneficio visible en ~40 sitios), y 4.7 (botón ✕ en los tres buscadores; debounce y foco inicial ya existían de la Fase 2). Verificado: compilan las tres apps + androidTest, 7 tests nuevos de core en verde, `:desktop:test` verde, APK release TV 2 895 813 B / móvil 2 934 701 B (≤ +0,6 % sobre la línea base de la Fase 3). Los tests instrumentados de foco/errores compilan pero necesitan dispositivo para ejecutarse (Fase 6).

### Fase 5 — Build, CI y calidad (M)
1. `gradle/libs.versions.toml` (catálogo) + *convention* compartido para apps Android (versión/firma) eliminando la duplicación TV/móvil; iconos: pasar de `material-icons-extended` a `material-icons-core` + vectores propios para los ~24 usados (medir debug/build-time; release ya es 2,8 MB, no debe crecer).
2. Tests:unitarios **live** a un sourceSet `liveTest` excluido por defecto (`-PliveTests` para correrlos); la suite por defecto debe pasar 100 % sin red. CI: `commonTest` completo + `:desktop:test` + lint (`lint` de Android en TV/móvil) + `assembleRelease` (humo de R8) en cada PR; detekt solo si el baseline no explota el diff inicial.
3. Mover `TestMpv` y `tools/*` de desktop a un sourceSet de herramientas fuera del artefacto empaquetado; partir `desktop/ui/AppRoot.kt` en pantallas por archivo (como en Android).

> **Estado (0.2.12)**: hecho 5.2 y 5.3, y la parte de catálogo de 5.1. Nuevo `gradle/libs.versions.toml` con todas las versiones y dependencias (raíz y los cuatro módulos usan alias; cambiar una versión toca un solo archivo). Los tests contra el portal real (9 tests en 5 clases) salen de `jvmTest` a un source set `liveTest` con tarea `:core:liveJvmTest`: la suite por defecto (124→115 tests) pasa 100 % sin red y CI ya no necesita el filtro `--tests update.*`. CI suma `:desktop:test`, `lintDebug` en TV/móvil y `assembleRelease` como humo de R8. El lint obligó a dos arreglos reales: `@OptIn(UnstableApi)` de media3 en las declaraciones del reproductor (con el check `UnsafeOptInUsageError` desactivado en `lint.xml` de cada app, porque el compilador Kotlin ya exige el opt-in y lint solo propagaba marcas) y un `getLongVersionCode` sin guarda API 28 en `Diag` móvil (minSdk 23). En desktop, `tools/*` y `TestMpv` compilan en el source set `tools` (fuera del jar empaquetado, con `-Xfriend-paths` para seguir viendo los `internal` de main sin hacerlos públicos; las tareas `fullscreenProbe`/`playerProbe`/`updateProbe`/`runMpvTest`/`diagnose` conservan nombre y classpath) y `AppRoot.kt` (774 líneas) se parte en `AppRoot`/`DestacadosScreen`/`CatalogScreen`/`LiveScreen`/`SearchScreen`. Diferidos con motivo: el *convention plugin* de apps Android (movería el bloque de firma, lo más sensible del repo, a otra capa sin ganancia sobre el catálogo) y los iconos `material-icons-core` (solo 9 de los 22 iconos usados están en core; dibujar los otros 13 a mano —LiveTv, Movie, pantalla completa…— arriesga regresión visual sin dispositivo para comparar; R8 ya recorta extended en release y el APK no crece: TV 2 895 825 B / móvil 2 934 694 B). Detekt no se añadió (condicional a que el baseline no explote el diff).

### Fase 6 — Verificación y entrega (S)
1. En **emulador** Android TV (720p, perfil de RAM baja) y pantallas de móvil: recorrido completo con mando/teclado, scroll de catálogo sin tirones (comparar con Fase 0), cambio de pestaña conservando scroll/foco, rotación/redimensión en móvil, y reproducción live/VOD con la política de búfer nueva.
2. Desktop: solo probes en escritorio oculto (`:desktop:test`, `fullscreenProbe`, `playerProbe`, `updateProbe`); nunca el escritorio visible.
3. `git diff --check`, suite por defecto en verde, APK release ≤ línea base +10 %.
4. Entrega según `AGENTS.md`: cambios sin stage ni commit, resumen + mensaje de commit sugerido. Al tocar `core/` el canal es global (`vX.Y.Z`); versión con `scripts/bump_version.py --patch`; etiqueta y push los haces tú tras CI en verde.

> **Estado (0.2.12, validación en dispositivo real)**: ejecutada en MuMu (SM-A546E, Android 15) con las APK release y en escritorio oculto para desktop. **Móvil** (37 capturas): inicio/hero, continuar viendo con reanudación, detalle de película y serie (sinopsis, episodios con «Siguiente»), reproducción VOD y episodio, TV en vivo, catálogo Película, búsqueda con limpieza, Ajustes con tarjeta Reproducción, y restauración tras SIGKILL en segundo plano (pestaña y overlay de detalle) — todo correcto. **TV**: Destacados, detalle, VOD/episodio, Series, En vivo (1036 canales), Explorar y Ajustes verificados con D-pad; `:app-tv:connectedDebugAndroidTest` en verde en el emulador. La validación destapó dos fallos reales, ya corregidos: (1) en TV, `rememberSaveableStateHolder()` se creaba tras el retorno anticipado del reproductor, así que abrir el reproductor expulsaba el holder y se perdían foco/scroll/consultas guardados al volver (el foco caía al hero en vez de a la tarjeta abierta); corregido elevándolo al cuerpo de `TvContent` (móvil ya lo tenía bien). (2) En Explorar (TV), DPAD_DOWN desde el campo de búsqueda no llegaba a la rejilla porque el TextField lo consume; corregido con `onPreviewKeyEvent` hacia la primera tarjeta, mismo patrón que ya usaba En vivo. **Desktop**: `:desktop:test`, `fullscreenProbe` (`RESULTADO: OK`; con `-Plegacy` reproduce el fallo: 5 fallos), `playerProbe` con canal real (OK) y `:desktop:packageMsi` → `Xuper-0.2.12.msi` (no instalado; lo instala el usuario). Ambas APK release quedan instaladas en MuMu (TV 2 895 833 B / móvil 2 934 694 B; la versión se mantiene en 0.2.12 porque aún no se ha publicado ninguna 0.2.12: las correcciones entran en el mismo lote sin etiquetar). `git diff --check` limpio, sin stage ni commit.

## Riesgos y decisiones abiertas

- **Tema oscuro fijo** en las tres plataformas: se mantiene salvo que pidas modo claro en móvil/desktop (impacta en Fase 4).
- **Mover UI a `core/commonMain`** exige añadir Compose al módulo y cuidar que tv-material siga solo en TV: es la fase L; si prefieres menos riesgo, se puede hacer solo la capa de datos (Fase 3.1) y dejar pantallas por app alimentadas por el mismo repositorio.
- **Baseline profile en TV**: generarlo en emulador es aproximado; el perfil real necesita un televisor (puede generarse en CI con emulador TV y refinarse luego).
- Ningún hallazgo de esta auditoría requiere cambiar el protocolo del portal ni la firma Android; la Fase 3 no toca `core` de protocolo, solo reubicación de código JVM ya común.
