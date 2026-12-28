# Actualizaciones de Xuper

Xuper se distribuye y se actualiza desde GitHub Releases. La app consulta el
repositorio oficial, elige el release de **su propio canal** y, si hay una versión
más nueva, la descarga, verifica su integridad y abre el instalador del sistema.
No hay servidores intermedios ni telemetría.

Repositorio: <https://github.com/Akiro9982/Xuper-KMP>

> Guía operativa para agentes de IA: [`AGENTS.md`](../AGENTS.md).
>
> **Reparto de responsabilidades:** el agente implementa, actualiza la versión,
> prueba y deja el árbol listo. El usuario revisa, commitea, empuja y etiqueta.
> El agente no ejecuta `git add`, `git commit`, `git push` ni `git tag`.

---

## Canales

Cada plataforma tiene su etiqueta y su archivo:

| Canal | Etiqueta | Archivo |
|---|---|---|
| Escritorio | `desktop-vX.Y.Z` | `.msi` |
| Android | `mobile-vX.Y.Z` | `.apk` |
| Android TV | `tv-vX.Y.Z` | `.apk` |

La app **solo mira las etiquetas de su canal**. Un release `mobile-v0.2.1` no
aparece como actualización en escritorio ni en TV, aunque sea más nuevo. Así un
arreglo exclusivo de móviles no molesta a las demás plataformas.

También se puede publicar una etiqueta global `vX.Y.Z`. En ese caso el workflow
compara las rutas modificadas desde el release anterior y publica únicamente los
canales afectados.

### Qué rutas afectan a cada canal

| Ruta modificada | Canales |
|---|---|
| `app-mobile/` | Android |
| `app-tv/` | Android TV |
| `desktop/` | Escritorio |
| `core/` | Los tres |
| `gradle/`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` | Los tres |
| `docs/`, `.github/`, `scripts/`, Markdown de la raíz (`README.md`, `AGENTS.md`, etc.), `version.properties` | Ninguno |

Cualquier ruta de código no reconocida se considera global por seguridad: es mejor
avisar de más que dejar una app sin un arreglo importante.

---

## Cómo comprueba la app

- Al arrancar se hace una comprobación silenciosa (`checkIfIdle`).
- En **Ajustes → Actualizaciones** se puede comprobar a mano, ver el changelog
  completo y descargar.
- La versión instalada se compara con la última del canal usando versión
  semántica (`major.minor.patch`).
- Se descarga el primer asset con la extensión correcta (`.msi` o `.apk`).
- Se verifica el **SHA-256** publicado por GitHub (`digest` del asset o el archivo
  `.sha256` adjunto). En escritorio es obligatorio; en Android/TV se usa cuando
  existe y además se valida la firma.
- En Android/TV se comprueba que el APK sea de este mismo paquete y que esté
  firmado con el **mismo certificado** que la app instalada. Si algo no coincide,
  se rechaza antes de abrir el instalador.
- El instalador solo se abre después de verificar. No hay instalación silenciosa.

Estados que muestra la interfaz: comprobando, al día, disponible, descargando
(con progreso), listo, instalando, permiso requerido, instalador abierto y error.

---

## Publicar una versión

### 1. Subir la versión

La fuente de verdad es `version.properties`:

```properties
app.versionName=0.2.0
```

Se puede editar a mano o usar el script:

```bash
python scripts/bump_version.py --patch   # 0.2.0 -> 0.2.1
python scripts/bump_version.py --minor   # 0.2.1 -> 0.3.0
python scripts/bump_version.py 0.4.0     # versión exacta
```

El `versionCode` de Android se calcula solo:

```text
major * 1_000_000 + minor * 1_000 + patch
```

Por eso `0.2.0` produce `2000` y siempre crece al subir la versión. No hay que
tocarlo a mano.

### 2. Revisar, commitear y etiquetar (usuario)

El agente deja los cambios sin commit. El usuario revisa el diff y ejecuta estos
comandos, o usa GitHub Desktop:

```bash
# Añade solo los archivos revisados; no uses `git add .` con secretos locales
git add version.properties app-mobile app-tv desktop core
git commit -m "[UPDATE]: Prepara la versión 0.2.1"
git push origin main
# espera a que CI de main termine en verde
git tag v0.2.1
git push origin v0.2.1
```

Con GitHub Desktop: revisa **Changes**, escribe el mensaje, pulsa **Commit to
main** y luego **Push origin**. La etiqueta se crea después de que CI esté verde.

Estos comandos los ejecuta el usuario, no el agente.

La etiqueta debe coincidir con `version.properties` y apuntar al **último commit
de `main`**. Si no coincide, el workflow falla antes de compilar para evitar
releases con la versión equivocada o con código antiguo. Si es la primera release
y no hay una etiqueta anterior, se publican los tres canales.

Opciones:

- `vX.Y.Z`: publica solo los canales afectados por las rutas cambiadas.
- `mobile-vX.Y.Z`: fuerza **solo Android**, pero exige que `app-mobile/` o
  `core/` haya cambiado. Si el cambio solo afecta a TV, este tag falla.
- `tv-vX.Y.Z`: fuerza **solo Android TV**, con la misma comprobación.
- `desktop-vX.Y.Z`: fuerza **solo escritorio**, con la misma comprobación.

Las etiquetas de canal se pueden empujar por separado, por ejemplo para corregir
solo el APK de Android TV sin volver a publicar escritorio. El workflow manual
(`Run workflow`) permite forzar un canal sin esa comprobación; úsalo solo con
revisión y cuando sepas que el cambio no afecta a las demás apps.

### 3. Ejecución manual

En **Actions → Release → Run workflow** se puede elegir:

- `channel = auto`: calcula canales por rutas desde la etiqueta anterior. Si no
  hay cambios de código, falla; no publica una release vacía.
- `channel = all`: publica los tres canales (solo si de verdad quieres
  republicar).
- `channel = desktop`, `mobile` o `tv`: fuerza uno; úsalo con revisión.
- `version`: vacío usa `version.properties`; si se indica, debe tener formato
  `X.Y.Z` y coincidir con `version.properties`.

---

## Qué hace el workflow

`.github/workflows/release.yml`:

1. Calcula versión, etiqueta y canales afectados.
2. Genera un changelog distinto para cada canal a partir de los commits.
3. Compila los APK de Android y Android TV en firme si esos canales están
   seleccionados.
4. Compila el MSI de escritorio en Windows con `jpackage` y
   `perUserInstall = true`.
5. Verifica y renombra los artefactos:
   - `xuper-mobile-X.Y.Z.apk`
   - `xuper-tv-X.Y.Z.apk`
   - `xuper-desktop-X.Y.Z.msi`
   - cada uno con su `.sha256`.
6. Crea un **draft** por canal (`mobile-vX.Y.Z`, etc.), sube sus archivos y
   solo entonces lo publica.

El release de cada canal contiene solo su artefacto. La app filtra por etiqueta y
por extensión, así que nunca descarga el MSI desde Android ni el APK desde
escritorio. Una release ya publicada no se modifica: si hay que corregir algo, se
sube la versión y se publica una etiqueta nueva.

---

## Changelog

El changelog se genera de los mensajes de commit y se agrupa:

- `[ADD]`, `feat:`, `[NUEVO]` → **Novedades**
- `[FIX]`, `fix:`, `[ARREGLO]` → **Correcciones**
- `[UPDATE]`, `perf:`, `refactor:`, `[MEJORA]` → **Mejoras**
- `[SECURITY]`, `security:` → **Seguridad**
- `[REMOVE]`, `remove:` → **Eliminado**
- otros → **Otros cambios**

Los commits de documentación, CI, tests y mantenimiento no se listan. Las rutas
de cada commit se usan para que un changelog de Android no incluya un cambio que
solo existe en escritorio.

El workflow también genera un resumen en la página del release y la app muestra
ese texto limpio en **Ajustes → Actualizaciones**.

---

## Firma de Android

Android exige que la actualización esté firmada con el **mismo certificado** que la
app instalada. Si se pierde la clave, los usuarios tendrán que desinstalar y
volver a instalar (perdiendo los datos locales).

Crear una clave de release (solo la primera vez):

```bash
keytool -genkeypair -v -keystore xuper-release.jks -alias xuper \
  -keyalg RSA -keysize 4096 -validity 10000
```

Configurar estos secretos en GitHub (**Settings → Secrets and variables →
Actions**):

| Secreto | Contenido |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | El `.jks` codificado en base64 |
| `ANDROID_KEYSTORE_PASSWORD` | Contraseña del keystore |
| `ANDROID_KEY_ALIAS` | Alias, por ejemplo `xuper` |
| `ANDROID_KEY_PASSWORD` | Contraseña de la clave |

En Linux/macOS:

```bash
base64 -w0 xuper-release.jks > keystore.b64
```

En Windows (PowerShell):

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("xuper-release.jks")) |
  Set-Content -Encoding ascii keystore.b64
```

El workflow decodifica el keystore a `xuper-release.jks`, escribe
`keystore.properties` y compila `assembleRelease`. Si falta algún secreto y el
release incluye Android, falla a propósito: no se publica un APK firmado con la
clave de depuración.

---

## Escritorio: instalación por usuario

El MSI se genera con:

```kotlin
windows {
    perUserInstall = true
    dirChooser = false // fija %LOCALAPPDATA%\Xuper
}
```

Eso hace que Windows instale en el perfil del usuario
(`%LOCALAPPDATA%\Xuper`) y **no pida permisos de administrador**.

La actualización:

1. Descarga el MSI en `%LOCALAPPDATA%\Xuper\updates`.
2. Verifica tamaño y SHA-256.
3. Escribe `install-update.cmd`, que espera a que termine el proceso actual.
4. Ejecuta `msiexec /i ... /passive /norestart` (sin UAC en modo por usuario).
5. Vuelve a abrir Xuper y borra el script.

El log de instalación queda en `%LOCALAPPDATA%\Xuper\updates\install.log`.

En modo desarrollo (`gradlew run`) no existe `jpackage.app-path`: la app muestra
un aviso y no intenta instalar. Para probar el actualizador hay que usar el MSI
instalado. Si tenías una instalación antigua para todos los usuarios, desinstálala
antes de instalar el MSI por usuario para no acabar con dos copias.

El MSI no está firmado con Authenticode. Windows puede mostrar SmartScreen al
ejecutarlo manualmente; la app verifica el SHA-256 antes de lanzarlo. Si se
configura un certificado de code signing, se puede añadir al workflow más
adelante sin cambiar el cliente.

---

## Android y Android TV

- Permiso `REQUEST_INSTALL_PACKAGES` en el manifiesto.
- Descarga en la caché privada: no hace falta permiso de almacenamiento.
- `FileProvider` (`${applicationId}.fileprovider`) comparte el APK con el
  instalador del sistema.
- Android pide una vez permiso para instalar apps desconocidas; la app abre los
  ajustes correspondientes y permite reintentar.
- El APK se verifica contra el paquete y la firma instalados antes de abrirlo.

---

## Pruebas locales

```bash
# Lógica de versiones, canales, checksums y markdown
./gradlew :core:jvmTest --tests "com.xuperclean.core.update.*"

# APK de depuración
./gradlew :app-mobile:assembleDebug :app-tv:assembleDebug

# MSI (requiere JDK completo con jpackage y WiX 3; Compose lo descarga)
./gradlew :desktop:packageMsi
```

Para validar los scripts de release sin publicar:

```bash
# Fuerza todos los canales; no exige cambios desde el último tag
python scripts/affected_channels.py --channel all --version 0.2.1
python scripts/release_notes.py --version 0.2.1 --channel mobile
```

---

## Problemas frecuentes

**La app dice que está al día pero hay una versión nueva.**
Comprueba que el release no sea borrador ni prerelease, que la etiqueta tenga el
prefijo del canal (`mobile-v...`) y que incluya un asset con la extensión
correcta. También puede ser el límite de la API de GitHub (60 consultas por hora
y IP sin autenticar).

**Android rechaza la instalación por firma.**
El APK se firmó con otra clave. Usa siempre el mismo keystore; si se perdió, hay
que desinstalar la app e instalar la versión oficial (se pierden los datos
locales). Si vienes de un APK de depuración, desinstálalo también antes de poner
el release firmado: Android no deja actualizar entre firmas distintas.

**Android no abre el instalador.**
Concede «instalar apps desconocidas» a Xuper y vuelve a pulsar Instalar. En
televisores, comprueba que el instalador de paquetes del sistema esté disponible.

**Escritorio dice que la actualización solo está en la versión instalada.**
Estás ejecutando desde el IDE o con `gradlew run`. Compila e instala el MSI.

**El MSI no se instala o se queda abierto.**
Revisa `%LOCALAPPDATA%\Xuper\updates\install.log`; suele ser un archivo bloqueado
por una instancia anterior, antivirus o una instalación en curso.

**El workflow falla porque el tag no está en el último commit de `main`.**
El workflow exige que el commit etiquetado sea el HEAD actual de `main`. Si
`main` avanzó después de crear el tag, no muevas el tag anterior: sube la versión
y crea un tag nuevo sobre el HEAD actual.

**El workflow falla porque el tag no coincide con las rutas.**
Un tag `mobile-v...` solo es válido si el cambio afecta a `app-mobile/` o a
`core/`. Usa el tag global `vX.Y.Z` o corrige el tag; no lo fuerces con
`git push --force`.

**El workflow falla en «Calcular versión y canales».**
La etiqueta no coincide con `version.properties`, no hay cambios de código o el
tag no tiene un formato válido. Si el run falló antes de `publish` y todavía no
existe ninguna release, el agente prepara la corrección y el usuario la commitea
y empuja con una versión nueva; después crea una etiqueta nueva. Con la protección
de tags activada no se puede borrar ni recrear la etiqueta vieja. Si la release ya
existe, sube la versión y publica una etiqueta nueva. No muevas una etiqueta
publicada ni uses `git push --force` sobre etiquetas.

---

## Protecciones de GitHub

El workflow ya valida la versión, el canal, el commit y la inmutabilidad del
release. Para cerrar el resto hace falta configurar reglas en GitHub, porque una
cuenta con permiso de escritura o una automatización con credenciales podría
intentar mover una etiqueta o reescribir `main`.

### Etiquetas

En **Settings → Rules → Rulesets**, crea un ruleset para tags:

- Target: los patrones `v*`, `mobile-v*`, `tv-v*` y `desktop-v*`.
- Activa el bloqueo de eliminación y de actualización/force push de etiquetas.
- No bloquees la creación: el workflow crea las etiquetas de canal.
- No añadas agentes ni cuentas de automatización a la lista de bypass.

Así una etiqueta no se puede borrar, mover ni reutilizar. Si un
release falla antes de publicar, comprueba que no exista release, sube la versión
y crea una etiqueta nueva; no intentes borrar ni recrear la etiqueta protegida.

### Rama main

Crea un ruleset para `main` que bloquee force pushes y la eliminación de la
rama. Para la garantía máxima, activa también «Require a pull request before
merging» y revisa los cambios de `.github/workflows/` y `scripts/` antes de
mergear. Sin esa revisión, una cuenta con permiso de push podría modificar el
propio workflow.

### Entorno de publicación

El job `publish` usa el entorno `release`. Si quieres que ninguna release se
publique sin aprobación humana, en **Settings → Environments → release** añade
revisores obligatorios y permite los tags `v*`, `mobile-v*`, `tv-v*` y
`desktop-v*` en «Deployment branches and tags». Si no lo configuras, el entorno
no bloquea nada y las releases siguen siendo automáticas.

Si GitHub ofrece **release immutability** en la configuración del repositorio,
actívala: impide editar o borrar una release publicada incluso fuera del workflow.

Estas reglas no se pueden aplicar desde el repositorio: son ajustes de GitHub y
hay que configurarlas una vez. La garantía principal es que el agente trabaje sin
credenciales de push; las rulesets son defensa adicional. No compartas con el
agente una cuenta **Admin**: un administrador puede cambiar las reglas. La guía
para agentes está en `AGENTS.md`.

---

## Seguridad

- Solo se aceptan descargas cuyo host inicial sea `https://github.com/`.
- Se verifica SHA-256 y, en Android, la firma del APK.
- El instalador se lanza después de verificar; no hay ejecución silenciosa.
- No se guardan credenciales ni telemetría de actualizaciones.
- Las claves privadas viven solo en los secretos de GitHub, nunca en el
  repositorio.
---

## Historial de versiones

Cada versión publicada tiene su propia entrada en este archivo y su propio release
en GitHub. Las notas detalladas por canal se generan a partir de los mensajes de
commit; aquí se resume lo realizado en cada lanzamiento.

### v0.3.8 — 2026-12-28

**Los tres canales (core)**
- Historial de lo visto: nuevo historial local por dispositivo con episodio exacto, avance, visto y «Continuar viendo»; archivo versionado con SHA-256, copia de seguridad `.bak`, cuarentena de archivos dañados y migración única del JSON antiguo. Las tres apps estrenan la sección Historial con acciones por serie y episodio, y la ficha ofrece «Siguiente» y «Continuar viendo» respeta el episodio y su tiempo.
- Gen V: el descubrimiento de alias parte de la primera temporada aunque la ficha llegue sin alias, recupera el título original y agrupa todas las temporadas de la serie.
- TMDB: cliente con caché con TTL y límite LRU, reintentos con espera ante fallos transitorios y credenciales desde `tmdb.properties` o variables de entorno. Enriquece título, título original, sinopsis en español, póster, backdrop, año, nota, géneros y episodios con captura.
- Búsqueda unificada: agrupa resultados por serie, conserva el asset base y rellena título y póster con TMDB; incluye búsqueda de respaldo en TMDB cuando el portal no devuelve resultados.
- Fichas y tarjetas de episodio compartidas: `MediaPresentation` y `MediaDetail` concentran el título, la sinopsis, los metadatos, las temporadas, los episodios y el estado de avance; móvil, TV y escritorio usan los mismos componentes de ficha, selector de temporada y tarjeta de episodio.
- Arreglo de temporada al reproducir: al cambiar de temporada no se reutilizan los episodios de la temporada anterior que quedaban en pantalla mientras cargaba la nueva. La ficha enlaza cada episodio con el asset de la temporada visible y el reproductor abre la temporada elegida con su propio tiempo de reanudación (0:00 si no hay avance guardado para ese episodio).

**Pruebas**
- `MediaPresentationTest`: ficha común, episodios y prueba de que T2 · E1 usa su propio episodio y empieza en 0 aunque T1 · E1 tenga avance guardado.
- `HistoryRulesTest`, `HistoryRepositoryTest`, `HistoryCodecTest`, `HistoryMigrationTest` y `HistoryPlaybackResolverTest`: reglas, persistencia atómica, recuperación, migración y resolución de «Continuar viendo».
- `TmdbClientCacheTest`, `TmdbCredentialsResolutionTest` y `TmdbEnricherTest`: caché, reintentos, credenciales y enriquecimiento.
- `DesktopHistoryPersistenceTest` y `DesktopTmdbCredentialsTest`: persistencia y credenciales en escritorio.
- `:core:jvmTest` (263) y `:desktop:test` (21) en verde, junto con `:desktop:compileKotlin`, `:app-mobile:assembleDebug` y `:app-tv:assembleDebug`.


### v0.3.7 — 2026-12-24

**Los tres canales (core)**
- Proxy del directo endurecido: calibración del reloj por host con el header
  `Date` del CDN para corregir `start_moment` y evitar los 409 por reloj
  desfasado; reintento re-firmando ante 401/403/409/451; renovación de fuentes y
  token a través de `liveCandidates` si el CDN insiste en rechazar la firma;
  inserción de `#EXT-X-DISCONTINUITY` al rotar de CDN a mitad de reproducción;
  segmentos en paralelo (si el CDN tarda, se lanza un intento de respaldo y gana
  el primero que responda); y reanudación por rangos (`Range: bytes=...`) sin
  cerrar la respuesta si un segmento se corta a mitad.
- DoH preferente: la resolución de portal y CDN usa primero DNS-over-HTTPS con
  varios proveedores (Cloudflare, Google y AdGuard), con IPs fijas de arranque y
  TLS validado contra el nombre real; el DNS del sistema queda solo como
  respaldo si todos los DoH fallan. Caché de 5 minutos para DoH y de 1 minuto
  para el respaldo.
- Cola del portal: las peticiones pasan por una cola con ritmo de 450 ms entre
  envíos, vía urgente para sesión/SLB/directo/reproducción, deduplicación de
  peticiones idénticas en vuelo y watchdog de 12 segundos que libera el turno y
  pasa al host siguiente en vez de bloquear la app. La recuperación de versión
  (`aceptaBuild`) queda fuera de la cola.
- Cachés con TTL real: `ExpiringCache` con caducidad y límite LRU sustituye a
  las cachés sin vencimiento del SLB, canales, home y catálogo. El SLB dura 5
  minutos y se limpia al refrescar la sesión; canales, home y catálogo duran 10
  minutos.

**Escritorio (diagnóstico)**
- `Diagnose` (sección E) muestra el diagnóstico por capas de cada host: DNS del
  sistema frente a DoH, conexión TCP al 443 y handshake TLS con validación de
  certificado y SNI real.

**Pruebas**
- `LiveHlsProxyHardeningTest`, `LiveCdnClockTest` y nuevas pruebas de
  `LivePlaylistPolicyTest`: reloj y 409, renovación de token, discontinuidad al
  rotar de CDN, segmentos paralelos y reanudación por rangos.
- `DohDnsTest`: DoH preferente, cambio de proveedor, respaldo del sistema y
  respuestas sin registros.
- `PortalRequestQueueTest`: ritmo, vía urgente, watchdog y deduplicación.
- `ExpiringCacheTest`: caducidad y límite de entradas.
- `NetworkDiagnosticsTest`: clasificación DNS, capas TCP/TLS y caso sin
  resolución.
- `:core:jvmTest` (189) y `:desktop:test` (18) en verde.

### v0.3.6 — 2026-12-24

**Los tres canales (core)**
- Firma local del directo: se implementó en Kotlin puro el MD5 modificado del
  cliente original (`TweakedMd5`, con la primera vuelta y cuatro constantes
  propias) y se usa en `StreamBuilder.liveHeaders` para añadir `sign2_method=sign_o3`,
  `instance=0`, `start_moment` y `sign2` al `Content-Auth`. Es un respaldo local:
  el camino anterior sin momento sigue disponible.
- Directo: `getSlbInfo` se pide con el código del canal (`liveCodeList=[channelCode]`)
  al abrir, sin reutilizar el SLB de sesión viejo (salvo si la consulta falla); se
  usan todos los CDN `sign_type=cfl` con su propio `authBase` y se emparejan
  `playCode` + `license` del mismo elemento `liveAddressList`.
- Cabeceras del directo: se añade `X-Buffer: 0` a las peticiones al CDN.
- Política HLS de segmentos y proxy local opcional: `LivePlaylistPolicy` reescribe
  la playlist (segmentos y clave) para que pase por un proxy; reintenta un 404
  mientras el borde publica el segmento, pasa al CDN siguiente si uno falla y
  entrega 502 (nunca 200 vacío) cuando no hay segmento. `LiveHlsProxy` es un proxy
  en `127.0.0.1` que firma cada petición con un momento nuevo; los reproductores
  siguen usando el camino directo por defecto (`liveProxyStream` es opcional).
- Failover de hosts: se recuerda el último host que respondió y se prueba primero;
  el registro (`v3/snToken` y `v8/active`) y la renovación de sesión también
  prueban hosts de respaldo si el primero está caído.
- Sesión: se añaden los códigos `aaa100027`, `aaa100028` y `aaa100082`; ante un
  error de portal desconocido se refresca la sesión una vez y se reintenta con el
  freno anti-kick existente. Los errores de contenido (`portal100002`) no disparan
  refresco.
- TTL del SLB atado al token real: el refresco preventivo se acorta al menor entre
  `invalidTime`, el `expired=` de cada `Content-Auth` (con 5 minutos de margen) y
  el refresco configurado.
- Fuentes VOD: si la primera fuente falla, las copias `h264` se prueban antes que
  las demás para evitar pantallas negras con HEVC.

**Escritorio (diagnóstico)**
- `Diagnose` muestra latencia por petición, posición del segmento en la playlist y
  el cuerpo del error cuando el CDN responde con un código distinto de 200.

**Pruebas**
- `TweakedMd5Test`: cinco vectores reales del cliente y bordes de relleno.
- `StreamBuilderTest`: firma de `Content-Auth`, `X-Buffer`, detección `cfl` y
  empareje de `playCode` + `license`.
- `HostFailoverTest`, `SessionManagerTest`, `LivePlaylistPolicyTest` y
  `LiveHlsProxyTest`: failover, refresco ante error desconocido, TTL y proxy real
  contra un CDN falso en loopback.
- `:core:jvmTest` (161) y `:desktop:test` (18) en verde.

### v0.3.5 — 2026-12-23

Arreglo del portal que dejó las tres apps sin canales: el portal respondía
`portal200001` («版本已停止使用») aunque la clave y el build fueran válidos.

**Los tres canales (core)**
- El portal ahora exige dos cabeceras en **todas** las peticiones y sin ellas
  rechaza la conexión:
  - `X-Request-Trace`: un UUID v4 aleatorio nuevo por cada petición.
  - `X-Client-Meta`: `md5(traceId + 213f24ac-14b7-4c03-a209-383ead1b014f)` en
    hexadecimal minúscula (constante del framework, como `SN_SALT`).
- Las cabeceras viajan en las dos vías de petición: el cliente del portal
  (`XuperPortalClient`, que cubre sesión, live, VOD y el sondeo de builds de la
  recuperación) y el registro del terminal en el repositorio (`portalPost`:
  `v3/snToken`, `v8/active` de registro y renovación de sesión).
- Código nuevo en `core/.../net/PortalTrace.kt` (`portalTraceId`,
  `portalClientMeta`, `portalTraceHeaders`), común a móvil, TV y escritorio.

**Perfil de conexión**
- Perfil vigente: build 49920 (`apkVer`/`apkVersion`), appId
  `com.android.msandroid`, clave y hosts actuales, `portalCode` `masnew`. El
  perfil viejo (43404/49902) ya lo rechaza el portal.
- Los valores por defecto de `XuperConfig` se alinearon con ese perfil: un
  primer arranque sin red ya no nace con el build retirado.
- Si la descarga de `profile.json` falla, la app reintenta cada 20 s en vez de
  quedarse toda la sesión con el perfil guardado en caché.

**Pruebas y documentación**
- `PortalTraceTest`: formato del UUID v4, vector md5 fijo y `traceId` distinto
  por petición.
- Sonda live `PortalPerfilVigenteTest` contra el portal real: registro, sesión,
  `getSlbInfo` y `getLiveData`; resultado medido 1034 canales,
  `portalCode=masnew`.
- `docs/lote0-diagnostico.md`: sección nueva con la causa y el arreglo.

### v0.3.4 — 2026-12-20

**Móvil**
- Reproducción en segundo plano: la sesión de reproducción se mantiene activa al volver a la app tras una salida corta; ya no se recarga desde cero si la sesión siguió intacta. Solo recarga si realmente se perdió la conexión o el decodificador falló.
- Botón de candado en los controles del reproductor: al activarse, congela toda la interacción táctil (no avanza, no retrocede, no muestra/oculta controles, no mueve la barra). Solo el botón de candado responde cuando está bloqueado, para poder quitarlo.
- El botón de candado ya no queda fijo: se oculta solo a los 4 s sin interacción y vuelve a aparecer al tocar la pantalla, para dejar la imagen limpia. Cada toque lo muestra u oculta, y quitarlo devuelve los controles normales.

**TV**
- No se agregó candado en TV: el reproductor de TV sigue igual, sin botón de candado.

### v0.3.3 — 2026-12-20

**Escritorio**
- Tarjetas de episodios de *Ijiranaide, Nagatoro-san*: ahora se buscan por títulos alternativos TMDB exactos (normalizados), altura mínima según contenido y título en 2 líneas. Se corrigieron las minaturas vacías.
- Actualizador: lanzamiento con `cmd /c` y borrado del script desde proceso aparte; ya no queda consola abierta ni el mensaje «No se ha encontrado el archivo por lotes.».
- Caché de TMDB versión 2: la caché vieja (incl. fallos guardados) se descarta al cargar; las series se buscan desde cero.

**Móvil y TV**
- El cambio de caché TMDB afecta a los tres canales; las series se enriquecen de nuevo sin datos antiguos.

### v0.3.2 — 2026-12-19

Corrección de las tarjetas de episodios en la versión de escritorio: ahora se muestra la miniatura del episodio y el texto (número, título y sinopsis) queda alineado debajo de la imagen, con el mismo estilo que móvil y TV.

**Escritorio**
- `EpisodeCard` pasó de un diseño horizontal (imagen a la izquierda con altura no acotada) a un diseño vertical: miniatura arriba con altura fija (120 dp) y texto debajo.
- Se corrige que la miniatura no se renderizara y que el texto quedara descolocado/cortado.
- Añadido `TextOverflow.Ellipsis` en título y sinopsis para evitar cortes raros.

### v0.3.1 — 2026-12-19

Corrección del seguimiento del progreso de episodios y de la detección del siguiente episodio al volver al detalle de una serie.

**Compartido (core)**
- `WatchProgress.mismaFicha()` ahora normaliza ambas claves con `SeriesGrouping.normalize()`, de modo que "Star vs. the Forces of Evil" y "Star vs the Forces of Evil" se consideran la misma ficha.
- `WatchProgress.siguienteSinVer()` avanza al episodio siguiente al último visto: retoma el episodio a medias; si no, devuelve el índice siguiente del último episodio visto; sin historial devuelve el primero; si todos están vistos devuelve `null`. No reinicia al primer episodio cuando se vio uno adelantado.
- Los episodios completos (≥95 %) se guardan como vistos (`WatchStore.save`) en lugar de borrarse (`remove`).

**Móvil (Android)**
- `WatchStore` añade una versión observable que se incrementa en `save()` y `remove()` para refrescar la UI.
- `DetailScreen` usa `siguienteEpisodio` para el botón "Reproducir" y depende de `WatchStore.version`.
- `PlayerScreen` guarda el episodio completo como visto.

**TV (Android TV)**
- `WatchStore` añade una versión observable que se incrementa en `save()` y `remove()` para refrescar la UI.
- `DetailScreen` usa `siguienteEpisodio` para el botón "Reproducir" y depende de `WatchStore.version`.
- `PlayerScreen` guarda el episodio completo como visto.

**Escritorio**
- `DesktopWatchStore` añade una versión observable que se incrementa en `save()` y `remove()` para refrescar la UI.
- `DetailScreen` usa `siguienteEpisodio` para el botón "Reproducir" y depende de `WatchStore.version`.
- `PlayerScreen` guarda el episodio completo como visto.

### v0.3.0 — 2026-12-18

Rediseño visual completo de las tres apps, sistema de diseño compartido, nuevos
esqueletos de carga y correcciones de legibilidad en textos y reproductores.

**Compartido (core)**
- Nuevo sistema de diseño Xuper compartido: tokens de color, tipografía Manrope/Bricolage, formas, espaciado y movimiento; fuentes empaquetadas en móvil, TV y escritorio.
- Nuevos componentes reutilizables (héroe, tarjetas, botones, chips, insignias, títulos de sección, barra de progreso, logo y esqueletos de carga).
- Catálogo ampliado con caché en memoria: home más varias páginas de recomendaciones.
- Audio: normalización de códigos regionales, etiquetas de pistas (Latino/Español, etc.) y orden de preferencia.
- Subtítulos: etiquetas y prioridad por idioma (Latino, España, etc.).
- TMDB: mapa de episodios por número/índice y fallback de temporada; corrección de textos con codificación dañada.
- Portadas: scrims compartidos y carga/caché con fallback.

**Móvil (Android)**
- Rediseño completo de Inicio, Catálogo, Buscar, Detalle, TV en vivo, Ajustes y reproductor.
- Esqueletos de carga en Inicio, Catálogo, Buscar, Detalle y TV en vivo.
- Detalle: episodios con capturas TMDB, títulos y sinopsis con tokens de texto legibles, temporadas y relacionados.
- Reproductor: cromo con tokens, bloque de error con botón Reintentar, mensajes de conexión legibles y controles visibles.
- Iconos de lanzador rediseñados.

**TV (Android TV)**
- Rediseño completo de Inicio, Destacados, Catálogo, Buscar, TV en vivo, Detalle, Ajustes y reproductor con navegación D-pad.
- Esqueletos de carga adaptados a TV.
- Detalle: corrección de tarjetas de episodios (texto visible bajo la miniatura; sin peso en altura no acotada), tokens de texto y capturas TMDB.
- Reproductor: overlay y ajustes con tokens, subtítulos y tamaño legibles, error con Reintentar y foco.
- Iconos de lanzador rediseñados.

**Escritorio**
- Rediseño completo de Inicio, Catálogo, Buscar, Detalle, TV en vivo, Ajustes y reproductor.
- Esqueletos de carga.
- Reproductor: cromo con tokens, texto "Falta el reproductor mpv" legible, bloque de error con Reintentar, barra de progreso y volumen, autoocultado de controles; sonda `uiShot` en escritorio oculto.
- Icono rediseñado.

### v0.2.16 — 2026-12-17
- Agrupación de películas duplicadas (título/alias + año) en home, catálogo, búsqueda y relacionados.

### v0.2.15 — 2026-12-16
- Enriquecimiento TMDB (títulos, sinopsis, portadas y episodios), catálogos sin series duplicadas y episodios con capturas en TV.

### v0.2.14 — 2026-12-16
- PortalClasicoTest fuera de la suite sin red (fallaba en CI).

### v0.2.13 — 2026-12-16
- Rediseño de interfaz, memoria de temporada y saltos de episodio, portadas con caché y de mejor carga.

### v0.2.7 — 2026-12-15
- Portal clásico (build 43404) y re-registro al cambiar de grupo.

### v0.2.6 — 2026-12-14
- Pantalla completa maximizada y actualizador de escritorio.

### v0.2.5 — 2026-12-13
- Corrige el cuadro blanco y la pantalla completa del reproductor de escritorio.

### v0.2.4 — 2026-12-13
- Correcciones y mejoras de la versión 0.2.4.

### v0.2.3 — 2026-12-10
- Añadidos nuevos cambios de la versión 0.2.3.

### v0.2.2 — 2026-11-25
- Añadidos nuevos cambios de la versión 0.2.2.

### v0.2.0 — 2026-11-24
- Corrección de compilación Android por canal.
