# Estudio de `XUPER-HYDRA-PORT-WEBOS`: cómo maneja el portal Xuper un port webOS

Fecha del estudio: 2026-12-24.
Repo estudiado: `https://github.com/cristianco7/XUPER-HYDRA-PORT-WEBOS`, commit
`754a8a1` del 2026-12-24 (`XUPER-HYDRA-PORT-WEBOS` todavía publica la versión
3.1.179 del IPK; el README conserva cifras viejas como 3.1.109).
Código analizado: `webos/services/com.webosflux.xuptertv.fidelity.service/`
(`magis.js`, `proxy.js`, `index.js`, `dnsx.js`, `upstream.js`, `updater.js`,
`integrity.js`, `netdiag.js`, `ffmpeg-relay.js`, `ts-indexer.js`, `ts-seek.js`,
`moviezone.js`, `tvplus.js`, `image-resize.js`), `webos/fidelity/js/app.js`,
`webos/fidelity/appinfo.json`, `version.json`, `.github/workflows/*.yml`,
`tools/` y `tests/` (44 archivos `*.test.js`).
Referencia de comparación: `contexto-portal-xuper.md` (portal vigente, perfil
49920) y el código actual de Xuper-KMP en `core/` y `desktop/`.

> El documento describe solo comportamiento visible en el código público. Las
> citas son fragmentos cortos; no se reproduce código de la app ni se incluye
> ninguna valoración sobre licencias o permisos.

---

## 1. Arquitectura: qué es y cómo se arma

Es un **port comunitario de XuperTV para televisores LG webOS**, empaquetado como
IPK (`com.webosflux.xuptertv.fidelity`, versión 3.1.179). Tiene dos mitades que
viven dentro del televisor:

1. **Web app** (`webos/fidelity/`): HTML/CSS/JS escrito para Chromium antiguos
   (webOS 1.x a 6.x). `js/app.js` (18 323 líneas) concentra pantallas, foco de
   mando, reproductor, ajustes y diagnóstico. `data/portal.js` está vacío (0
   líneas); `config/api.js` y `data/catalog.js` también están vacíos, así que la
   app pide todo al servicio.
2. **Servicio Luna en Node** (`webos/services/com.webosflux.xuptertv.fidelity.service/`):
   un proceso Node ES5 que expone comandos por Luna (`service.register`) y, como
   respaldo en webOS 3.x, el mismo contrato por HTTP en `127.0.0.1:8910`
   (`startHttpApi()` en `index.js`). El servicio habla con el portal, con los
   CDN, con DoH y con FFmpeg; la página nunca toca el portal (no hay CORS y los
   cuerpos van cifrados).

| Módulo | Responsabilidad | Depende de |
|---|---|---|
| `magis.js` (3 034 líneas) | Todo el protocolo del portal: cifrado 3DES, cola y ritmo, hosts, sesión, semillas, catálogo, SLB, resolución VOD y directo, firma `sign_o3` del vivo, M3U de addons. | `crypto`, `https`, `dnsx`, `upstream`, `moviezone` (opcional) |
| `proxy.js` (2 151 líneas) | Proxy loopback para HLS/TS, subtítulos, imágenes (con redimensionado), reescritura del `#EXTM3U`, re-firma por petición, calibración de reloj por host, reintentos y estadísticas. | `dnsx`, `upstream`, `ts-indexer`, `image-resize` |
| `index.js` (1 095 líneas) | Registro de comandos Luna/HTTP, orquestación (`resolve`, `resolveSmooth`, `resolveLive`, `mediaInfo`, `imageProxy`), `ping`, `netdiag`, `prewarm`, `sendReport`, `setSession`, `checkUpdate`/`applyUpdate`, `devMode*`. | todos |
| `dnsx.js` | DNS-over-HTTPS multirresolutor (20 proveedores), caché de 10 min, bootstrap estático de IPs, `prepare()` para inyectar IP directa en las peticiones. | `dns`, `https`, `net` |
| `upstream.js` | Agentes HTTP/HTTPS y proxy de salida configurable (`/tmp/xuper-proxy.json`). | `http`, `https` |
| `updater.js` | Auto-actualización desde `version.json` + SHA-256 + instalación por Luna y relanzado. | `dnsx`, `spawn` |
| `integrity.js` | SHA-256 del `app.js` instalado frente al publicado. | `fs`, `crypto` |
| `netdiag.js` | Diagnóstico por capas: DNS del TV, DNS seguro, TCP 443, HTTPS, portal, sesión, vivo y VOD. | `dnsx` |
| `ffmpeg-relay.js` + `ffmpeg` 7.0.2 armhf | «Modo fluido»: remux local a fMP4 `hvc1` (o TS) con `-c copy`, control de audio, presupuesto de arranque. | binario incluido en el IPK |
| `ts-indexer.js` / `ts-seek.js` | Indexa un MPEG-TS progresivo y lo sirve como HLS virtual por rangos; permite seek en TS. | — |
| `moviezone.js` | Fuente alternativa de catálogo/resolución usada como rescate cuando el portal falla o no tiene títulos. | red |
| `tvplus.js` | Scraper de canales deportivos de `tvplusgratis.org` expuestos como `tvplus:<code>`. | red |
| `image-resize.js` | Redimensiona portadas en el TV (máx. 8 MB, caché). | — |

### Cómo arranca

- `index.js` carga los módulos de forma diferida (`loadModule`, líneas 7–45),
  registra un `activityManager.create("keepAlive")`, bloquea `process.exit`
  mientras hay reproducción y monta todos los comandos Luna. Duplica cada
  comando en el mapa `httpMethods` para el servidor HTTP local del puerto 8910
  (solo `127.0.0.1`).
- `magis.js` al cargarse restaura de `/tmp` la sesión guardada, el pool de
  semillas, las semillas muertas y el bearer de Kino; lanza una descarga de
  semillas a los 2 s y un intervalo de revisión cada 15 min.
- La app detecta `?service=http://127.0.0.1:8910` para desarrollo y usa Luna por
  defecto; si Luna devuelve «Denied method call», cae sola al HTTP local.
- `updater.js` limpia IPKs viejos en `/tmp` al arrancar (`removeOldInstallers`)
  porque `/tmp` en webOS es RAM.

### Cómo se hablan

```
app.js (Chromium webOS)
   │ Luna (o HTTP 127.0.0.1:8910)
   ▼
index.js ──► magis.js ──► portal (/api/portalCore/*, DoH, TLS sin validar)
   │             │
   │             ├─► semillas (Kino / seed → GitHub rama seeds)
   │             └─► MovieZone (rescate de catálogo/VOD)
   ├─► proxy.js (127.0.0.1:puerto aleatorio) ──► CDN vivo/CDN VOD/imágenes
   ├─► ffmpeg-relay.js (127.0.0.1:8787) ──► proxy ──► CDN VOD
   ├─► dnsx.js (DoH paralelo) ──► portal, CDN, semillas, updates
   └─► netdiag.js / updater.js / integrity.js / devmode.js
```

Algunas constantes de operación del servicio: `SERVICE.ping` devuelve versión,
hosts, puerto del proxy, estado del relay, semillas, sesión y proxyStats;
`SERVICE.abortMedia` mata relay y proxy; `SERVICE.prewarm` fuerza activación real
si recibe `force:1`.

---

## 2. Portal: clave, perfil, cifrado, cabeceras y cadena completa

### 2.1 De dónde salen los datos del portal

Todo está **fijo en `magis.js`** (líneas 12–48). No hay endpoint de
descubrimiento ni archivo remoto de perfil:

| Dato | Valor en el código |
|---|---|
| `KEY_HEX` | `db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b` (48 hex = 24 bytes) |
| `HOSTS` | Los 10 hosts del perfil vigente, en el mismo orden que `contexto-portal-xuper.md` |
| `PORTAL_CODE` | `masnew` |
| `APP_ID` | `com.android.msandroid` |
| `APK_VERSION` / `APK_VER_HEADER` | `49920` en ambos (cuerpo y cabecera) |
| `SPKG_VER` | `2024-12-06 10:43:45_33_13_` |
| `CLIENT_META_SALT` | `213f24ac-14b7-4c03-a209-383ead1b014f` |
| `USER_AGENT` | `okhttp/3.12.12` |
| `SNTOKEN_SALT` | `ntFT65w6itH!lHCPw7D=@qnsFC5adD28` |
| `FIXED_MAC` | `02:00:00:00:00:00` |
| `FIXED_RESERVE1` | `583442714b345572434a4d5769637461545a735936413d3d` |
| `FIXED_DRM_ID` | `0iSGEyv2EqiS/nqI/I3hqdu12irw5Q3/uqrWvRFx9bM=` |
| `UA_CDN` | `Ranger/4.9.4-17294ac0` |
| `RATE_MS`, `TREE_TTL`, `SEARCH_TTL`, `SLB_TTL` | 450 ms, 10 min, 3 min, 5 min |

**No llama nunca a `POST /api/portalCore/config/get` ni pide `ApkConfig`.** El
perfil (clave, hosts, `appId`, versión, `spkgVer`) solo cambia con un IPK nuevo.
A diferencia de kino-light, que saca los datos de un blob de credenciales, aquí
están escritos en el servicio. La sal `CLIENT_META_SALT` solo se usa para firmar
`X-Client-Meta`; no se deriva la clave de ella: la clave es `KEY_HEX` directa.

### 2.2 Cifrado

`encryptBody(e)` y `decryptBlob(e)` en `magis.js`:

- Cifra con `crypto.createCipheriv("des-ede3", Buffer.from(KEY_HEX, "hex"), EMPTY_IV)`
  (3DES-EDE/ECB; el padding PKCS5/7 lo pone OpenSSL).
- Salida: `Buffer.from(t.toString("base64"), "ascii").toString("hex")`, es decir
  hex ASCII del base64 estándar del texto cifrado.
- Descifra el inverso sobre el campo `data` (si `data` es string no vacío) y
  devuelve el JSON; si `data` viene como objeto o vacío, devuelve la raíz.

Es el mismo esquema que el documentado en `contexto-portal-xuper.md`, salvo que
aquí no hay derivación de clave desde sal: se usa el hex de 48 caracteres tal
cual.

### 2.3 Cabeceras y cuerpo del portal

`post()` arma cada `POST https://<host>/api/portalCore/<path>` (o `http://` como
respaldo):

| Cabecera | Valor |
|---|---|
| `apk` | `APP_ID` |
| `apkVer` | `49920` |
| `spkgVer` | `2024-12-06 10:43:45_33_13_` |
| `X-Request-Trace` | UUID v4 generado con `crypto.randomBytes(16)` y los bits de versión/variante corregidos (`randomUuidV4()`) |
| `X-Client-Meta` | `md5(traceId + CLIENT_META_SALT).digest("hex")` |
| `User-Agent` | `okhttp/3.12.12` |
| `Content-Type` | `application/json;charset=utf-8` |
| `Content-Length` | bytes del cuerpo cifrado |

Las dos cabeceras de traza son nuevas **en cada petición** y también viajan en
`v3/snToken` y `v8/active`. No manda `Cache-Control` ni `portalCode` como
cabecera (el `portalCode` va dentro del cuerpo).

Cuerpo (`call()` + `deviceDict()`):

1. Si `baseFields !== false`: `portalCode = "masnew"`, `userId` y `userToken` de
   la sesión.
2. Se inyecta siempre `deviceDict()`: `DEVICE_FIXED` (emulador Android fijo:
   `hardwareInfo=ranchu`, `model/product=sdk_gphone64_arm64`, `cpu=arm64-v8a`,
   `B29=""`, `reserve1=FIXED_RESERVE1`, `deviceToken=""`, `drmId=FIXED_DRM_ID`,
   `sdkVer=33`, `loginType=2`, `appLanguage=en`) más `apkVersion=49920`,
   `sysVersion=SPKG_VER`, `appId=APP_ID` y `sn=session.sn`.
3. Los campos propios del endpoint se mezclan encima.

Detalle criticable: `deviceDict()` explota los campos fijos y solo cambia
`sn`; no hay huella real del televisor. Eso es coherente con el portal (que
espera un Android emulado) pero deja un perfil de dispositivo idéntico para
todas las instalaciones salvo `sn`, `userId` y `userToken`.

### 2.4 Cadena completa de endpoints

Todas las rutas son relativas a `/api/portalCore/`; todas van cifradas y con las
cabeceras anteriores.

| Orden | Ruta | `baseFields` | Cuerpo propio | Respuesta que usa |
|---|---|---|---|---|
| 1 | `v3/snToken` | No | `FINGERPRINT_FIXED` (emulador) + `androidId`, `cpuId`, `serialNumber`, `etheMac`, `gatewayMac`, `wifiMac` aleatorios por activación | `snToken`; `sn = sn` del portal o `md5(snToken + SNTOKEN_SALT)` |
| 2 | `v8/active` | No | `snToken`, `authVersion`, `authCode`, `preCode` vacíos, `macAddr=02:00:00:00:00:00`, `reserve1=""`, `openNum=4`, `channel="default"`, `matadata`, `signdata` | `userId`, `userToken` |
| 3 | `v15/getSlbInfo` → respaldo `v14/getSlbInfo` | Sí | `slbBean()`: `hasPay=0`, `userIdentity=1`, `type=merge`, `appVer=49920`, `lang=es`, `encMediaSupported=1`, `liveCodeList=["masnew_live"]`, `appParams=""`, `reserve1`, `pipFlag=0` | `cdn_list` |
| 4 | `getNextColumns` | Sí | `columnCode` (`masnew_featured`, `masnew_movies`, `masnew_series`, `masnew_anime`, `masnew_kids`, `masnew_free` o `masnew_live`), `pageNum`, `pageSize` (60 en home, 200 en categorías de vivo), `version=""` | `recommendList[].assetList`, `recommendList[].columnId` |
| 5 | `v3/getShelveData` | Sí | `columnId`, `columnType="2"`, `pageNum`, `pageSize=50`, `numDisplay=null`, `encryptVersion=0` | `assetList`, `assetListTotalSize` |
| 6 | `v3/searchByName` | Sí | `value`, `type="1"`, `columnId=""`, `filter=""`, `pageNum`, `pageSize=50` | `searchItemList[].itemList` |
| 7 | `v4/getItemData` | Sí | `contentId`, `type` (`"1"` película, `"0"` serie; si falla prueba el otro), `sortType="0"`, `language="en"`, `macAddr` | `assetData`, `simpleProgramList`, `sameSeasonSeriesList` |
| 8 | `v6/getLiveData` | Sí | `columnId` (76182 o id de categoría), `dataVersion=""`, `pageSize` (≤250; por defecto 20), `pageNum`, `expireTimeStr=""` | `channelList` |
| 9 | `v10/startPlayVOD` | Sí (urgente) | `contentId`, `seriesContentId`, `startTime=0`, `type="1"`, `columnId=0`, `authType=""` | `episodeList[0]` |
| 10 | `v4/startPlayLive` | Sí (urgente) | Tres variantes en orden: `{channelCode, type:"1"}`; si falla `{channelCode, columnId:"76182", type:"1"}`; luego `{channelCode, columnId:0, type:"1"}` | `liveAddressList` |
| 11 | `v15/getSlbInfo` → `v14` otra vez | Sí (urgente) | `slbBean()` con `liveCodeList=["masnew_live"]` | `cdn_list` de `tag=live` |
| 12 | Stream VOD | — | `GET https://<main_addr>/vod/<contentId>_media.<ts\|mp4>` | bytes (proxy) |
| 13 | Stream vivo | — | `GET http://<cflHost>/live/<playCode>.m3u8` y segmentos | `#EXTM3U` y segmentos |

Notas de la cadena:

- `v8/active` manda `openNum=4` fijo cada vez y el cuerpo no lleva campos comunes
  de dispositivo (`baseFields:false`), solo lo que añade `deviceDict()` al pasar
  por `call()` (que siempre inyecta `deviceDict`, incluido `sn`). Es decir, el
  `v8/active` de webOS sí lleva `deviceDict` por el camino de `call()`, aunque el
  endpoint sea anónimo.
- No hay `v8/login` en el flujo normal; solo existe para la cuenta compartida
  (`loginSharedAccount`) y para sesión manual (`setManualSession`).
- No hay `v5/loginOut`, ni registro de cuenta de usuario, ni `config/get`.
- El SLB del directo **no** se pide con el código del canal: `resolveLive` fija
  `o.liveCodeList = ["masnew_live"]` y usa el SLB general; luego filtra los CDN
  `marketing`, `live` y `sign_type=cfl` en `liveCdnsOf()`.
- La respuesta con `returnCode != "0"` se convierte en `Error` con
  `portalCode` y mensaje; `post()` la devuelve de inmediato sin probar otro
  host.

---

## 3. Sesión, hosts y conexión

### 3.1 Cola, ritmo y watchdog

`enqueue()` mantiene dos colas (`queue` normal y `fastQueue` urgente) y un solo
hueco con `RATE_MS = 450` ms entre peticiones (`drain()`). Todas las llamadas de
sesión, catálogo y resolución marcan `urgent: !0`. Si una petición no llama
nunca a su callback, un watchdog de `QUEUE_WATCHDOG_MS = 12 s` libera la cola y
registra `[magis] cola liberada por watchdog`. Esto evita que la app quede
colgada en «sin respuesta» por un socket muerto.

### 3.2 Hosts, failover y hedging

`post()` opera sobre los 10 hosts:

- `hostOrder()` pone primero `preferredHost` (último que respondió bien).
- Arranca una petición y, si no hay respuesta, lanza la siguiente a los
  `HOST_HEDGE = 1500 ms` (peticiones en paralelo, gana la primera que contesta).
- Cada host tiene `HOST_TIMEOUT = 6000 ms`.
- Si ese host no contesta por HTTPS en `HTTP_FALLBACK_DELAY = 1200 ms`, lanza en
  paralelo el mismo `POST` por **HTTP plano** (puerto 80) con SNI.
- Al primer JSON válido: marca `preferredHost`, lo sube al inicio de `HOSTS` y
  aborta las demás conexiones.
- Si un host falla: lo mueve al final de `HOSTS`, borra su IP cacheada de
  `dnsx` (`dnsx.clearCache(r)`) y cierra el respaldo HTTP.
- Un código de portal (no de red) no rota de host: se devuelve directamente.
- `preferDoh: !0` en todos los `POST` al portal y `dnsx.prepare()` inyecta la
  IP resuelta por DoH en la conexión, conservando `Host`/SNI. El comentario lo
  dice explícitamente: el portal **siempre** se resuelve por DoH.

Crítica honesta: todas las conexiones salen con `rejectUnauthorized: !1` (portal,
CDN, DoH, GitHub, updates) y el fallback a HTTP plano acepta tráfico sin cifrar.
Es funcionalidad defensiva contra operadores que filtran TLS/SNI, pero habilita
interceptación y no valida certificados en ningún tramo.

### 3.3 Códigos de error y reautenticación

- `SESSION_DEAD`: `aaa100027`, `aaa100028`, `aaa100080`, `aaa100082`,
  `aaa100083` y `portal200001`.
- `GEO_BLOCKED = "portal100024"`.
- `call()` detecta además `isVerRefused` (`portal200001` o mensaje con `200001`
  o `版本已停止使用`) y `u` (mensajes localizados de «未登录», `login`,
  `token...expired`, `invalid...sn`).
- Si hay error de sesión en una petición con `baseFields` y aún no se reintentó
  (`_sessionRetried`): marca la semilla como muerta si se estaba usando una,
  limpia la sesión en memoria y llama a `ensureSession()`; si activa bien,
  reintenta la petición una vez.
- Si además es bloqueo regional, versión rechazada o sesión muerta, entra el
  **rescate**: `rescueSeed()` rota semillas hasta `SEED_RESCUE_ROUNDS = 3`
  rondas; si se agotan, prueba `loginSharedAccount()` y, si falla, limpia la
  sesión guardada y devuelve el error original.
- Con **sesión manual** (`session.manual`, configurada por el usuario) ningún
  rescate cambiar de identidad: el error se informa tal cual.

Códigos observados: aunque `portal200001` está en `SESSION_DEAD`, el comentario
de `post()` lo trata como «bloqueo regional o sesión muerta» y lo hace entrar al
rescate de inmediato. En la práctica cualquier `portal200001` (build retirado)
borra la sesión y pasa a semillas/cuenta compartida, en vez de sondear builds
como hace Xuper-KMP.

### 3.4 Activación, persistencia y semillas

`ensureSession()`:

1. Si hay sesión viva y no superó `SESSION_MAX_AGE_MS = 6 h` (o es manual), la
   devuelve. Si la memoria pasó 6 h, renueva preventivamente.
2. Si hay activación en curso, encola al llamador (`sessionWaiters`).
3. Genera huella nueva (`androidId`, `cpuId`, `serialNumber`, MACs aleatorias),
   llama `v3/snToken` y luego `v8/active` con `openNum=4`.
4. Si falla por red, reintenta hasta 2 veces rotando `HOSTS` y limpiando la
   caché de DoH (`retryActivation`). Si el error trae `portalCode`, no reintenta
   por red y pasa al rescate.
5. Rescate final: `loginSharedAccount()` (email y contraseña compartidos fijos en
   el código, hash `md5(password + "cloudstream")`), y si falla, `rescueSeed()`.

Persistencia:

- La sesión se guarda en `/tmp/xuper-session.json` (sn, userId, userToken,
  snToken, flags) y se descarta a los 90 min (`SESSION_FILE_MS = 54e5`) salvo
  que sea manual. Se restaura al arrancar para no repetir `snToken + active` en
  cada apertura de la app.
- Las semillas (pares `userId`/`userToken` prestados de terceros) se guardan en
  `/tmp/xuper-seeds.json`; las muertas en `/tmp/xuper-seeds-dead.json` durante
  `DEAD_SEED_MS` (6 h). Hay `seeds-fallback.json` empaquetado (no cuenta como
  descarga reciente).
- Fuentes de semillas: primero el backend de Kino
  (`https://x.xkplugins.site/seed` con bearer `KINO_BEARER_DEFAULT` fijo y
  `X-Plugin-Version: 3.1.1`), si falla, la rama `seeds` del repo
  (`raw.githubusercontent.com/.../seeds/seeds.json`). Pool máximo 200, vida
  mínima 5 min, refresco cada 10 s si está vacío, bloqueo 30 s tras fallo,
  revisión cada 15 min o cada 3 h si el pool está viejo (`seedsAt > 108e5`).
- Si el pool queda con semillas todas muertas, `pickSeed()` purga `deadSeeds`
  para recuperar el pool completo.

Crítica honesta: todo el rescate se apoya en credenciales ajenas fijas en el
código y en un backend de terceros; si cambian la contraseña compartida o el
bearer, el rescate muere en silencio (queda `lastSeedError`). Además, la sesión
se guarda en claro en `/tmp`, incluye `userToken` y no hay cifrado local.
También `loadStoredSession()` comprueba `SESSION_DEAD[f.userId]`, pero ese mapa
está indexado por código de error, no por `userId`: la comprobación nunca
coincide.

### 3.5 SLB y TTL

- `getSlb()` cachea el SLB de sesión en `slbCache` durante `SLB_TTL = 300 s`
  (5 min), y solo si la respuesta trae CDN `tag=vod` con `cfl`/`free`.
- Prueba `v15/getSlbInfo` y, si falla, `v14/getSlbInfo` (`firstCall`). Corta de
  inmediato ante `portal200001`.
- `vodCdns()` recoge para cada entrada `tag=vod` la primera `url_list` `cfl` o
  `sign_type=cfl` con `tag=free`, y como respaldo cualquier `url_list` con
  `tag=free` o `tag=free` en la URL; usa `main_addr` y `spared_addr` como bases
  (forzando `https://`).
- El directo no usa `slbCache`: vuelve a pedir `v15/v14` con `liveCodeList`
  genérico en cada `resolveLive` (que a su vez cachea el resultado 2 min,
  `LIVE_RESOLVE_CACHE_MS = 120000`, máx. 40 entradas). `liveCdnsOf()` recoge
  todos los CDN `tag=live` con `sign_type=cfl` (o `sign_type=cfl` en la URL),
  deduplicados por host, con `main_addr` y `spared_addr`; los de otra firma
  (`sign_type=cs`) solo entran si no hay ningún `cfl`, porque «responden 403 a
  todo lo que firma la app».

---

## 4. Reproducción

### 4.1 VOD

`resolve()` en `magis.js`:

1. `loadPlay()` llama `v10/startPlayVOD` con `{contentId, seriesContentId,
   startTime:0, type:"1", columnId:0, authType:""}`, con caché de 60 s
   (`playCache`), deduplicación de llamadas en vuelo (`playWaiters`) y hasta 3
   intentos con espera creciente (600 ms × intento) si el error es de red
   (`playRetryable`).
2. Toma `episodeList[0]`; si no hay pistas, reintenta una vez.
3. `collectTracks()` aplana `totalMovieList[].movieList[]` y las ordena por
   `mediaScore + audioTrackPenalty`.
4. `rankTracks()` aplica las preferencias de la app (calidad `auto`/`720`/`1080`/
   `2160`, si acepta HEVC, si acepta UHD) con `xQScore`: altura, códec (h264
   preferido), contenedor mp4, fps, bitrate, penalización por audio no latino y
   castigo fuerte a UHD/HEVC cuando no se soportan. La app puede pedir
   `trackIndex`.
5. Licencia: primer `licenseList[].license` de la pista elegida.
6. `getSlb()` y `vodCdns()`; arma `https://<bases[0]>/vod/<contentId>_media.<ext>`
   con `ext = ts` si `videoFormat` es `ts`, si no `mp4`.
7. Cabeceras: `Content-Auth` (la URL `cfl` del SLB), `Content-License`, `UA
   Ranger/4.9.4-17294ac0`, `App: com.android.msandroid`,
   `App-Version: 49920`.
8. Devuelve `backupUrls` con todas las combinaciones de CDN/base y la misma
   licencia, `codec`, `quality`, `duration`, `availableTracks`, `subtitles`
   (`subtitleList[].file[0].url`) y `name`.
9. Si algo falla, `rescueResolveWithMovieZone()` busca el título (del `itemCache` o
   del payload) en MovieZone y resuelve allí.

El proxy local (`proxy.js` → `add()`/`forward()`) expone
`http://127.0.0.1:<puerto>/media/<token>/stream.<ext>`, con token aleatorio de
12 bytes y cabeceras inyectadas por el proxy; reenvía `Range`/`If-Range`,
reintenta `backupUrls`, y si el VOD es TS progresivo puede servirlo como HLS
virtual (`sendVirtualHls`) con `ts-indexer` (`#EXT-X-BYTERANGE`).

### 4.2 Directo

`resolveLive(channelCode, cb, force)`:

1. Caché de 2 min por canal (`liveResolveCache`) salvo `force`.
2. Si venía de una semilla prestada, la conserva hasta 1 h en
   `carriedLiveSeed` mientras la sesión siga siendo de semilla, para no perder
   el canal por una renovación.
3. `ensureSession()`; luego `firstCall` con las tres variantes de
   `v4/startPlayLive` descritas antes.
4. Elige de `liveAddressList` la primera pareja `playCode` + `license`; si no
   hay, la primera entrada y deja `playCode` vacío para usar el `channelCode`.
5. Pide SLB (`v15` → `v14`, `liveCodeList=["masnew_live"]`) y arma:
   - URL: `http://<cflHost>/live/<playCode>.m3u8`
   - `backupUrls`: los demás `cflHost` con la misma ruta
   - `Content-Auth`: el `authBase` del primer CDN + `&sign2_method=sign_o3&instance=0&start_moment=<ms>&sign2=<signO3>`
   - `Content-License`, `User-Agent: Ranger/4.9.4-17294ac0`,
     `App: com.android.msandroid`, `App-Version: 49902`, `X-Buffer: 0`
   - contexto `sign` con todos los CDN (`host`, `authBase`) y huellas MD5 de
     sesión/token (`liveSignInfo`), más licencia.
6. Si el portal falla, rota semillas hasta 3 intentos, luego prueba la cuenta
   compartida y, agotado, reinicia sesión y reintenta hasta 2 veces más
   (`resetSessionAfterLiveFailure`). Con sesión manual no rota nada.

Firma del vivo: `TweakedMd5` propio (`liveDigestHex` con la ronda 1 permutada y
4 constantes cambiadas; mismas constantes que kino-light/Xuper-KMP),
`signO3(token, start_moment)` sobre
`token=...&sign2_method=sign_o3&instance=0&start_moment=<ms>` más la sal binaria
`LIVE_SALT` (21 bytes, `salt3333=4` + 11 bytes).

El **proxy re-firma cada petición**: `mediaRequest()` llama
`e.sign.headers(e.url, Date.now() + skew)` con el reloj calibrado por host.

### 4.3 Proxy HLS, `#EXTM3U` y segmentos

`proxy.js` es la pieza más elaborada del repo:

- **Calibración de reloj**: `clockSkewMs` y `clockByHost` guardan la diferencia
  entre el `Date` de cada CDN y el reloj del TV (`noteClock`). El manifiesto
  (Cloudflare) y los segmentos (CacheFly) tienen desfases distintos de 1–2 s;
  firmar con el reloj del TV adelantado da 409. Cada host se firma con su propio
  `skew`.
- **Reescritura del manifiesto** (`rewriteHlsManifest`): cada URI (absoluta,
  relativa, `//` o `URI=""`) pasa por `/seg?u=<base64url>&t=<token>`; las
  etiquetas `#` restantes no se tocan.
  - VOD/`#EXT-X-ENDLIST`/manifiesto maestro: intactos (no se renumera).
  - Canales en vivo: renumera `#EXT-X-MEDIA-SEQUENCE` de forma monotónica por
    segmento (`hlsSeqMap`/`hlsSeqNext`), inserta `#EXT-X-DISCONTINUITY` al
    cambiar de CDN para que el reproductor reinicie PCR, salta huecos de origen
    (`skipSourceGaps`) y, en canales 24/7, inserta `#EXT-X-START:TIME-OFFSET=-15`
    para arrancar cerca del borde vivo. `#EXT-X-KEY` también se proxifica.
- **Segmentos** (`forward` + `pumpSegment`):
  - Si el manifiesto falla (403/409/451, 404/410 `.m3u8`, 5xx) o el CDN no
    contesta, aplica en cadena: re-firma con reloj recalibrado; si sigue igual,
    renueva sesión/token (`sign.refresh`, que re-resuelve el canal con
    `force=true`); rota a `backupUrls`; en 5xx no pierde tiempo re-firmando el
    mismo host; si otro petición ya renovó la sesión, adopta su firma.
  - CacheFly: `isCacheFlyHost`/`isCacheFlyIp` detectan sus rangos y reintentan con
    SNI camuflado `cachefly.net` y IP rotada.
  - `pumpSegment` mantiene `Range` si el CDN corta a mitad (`resumes`), detecta
    estancamiento (`SEGMENT_STALL_MS`) y pide el mismo tramo de nuevo.
  - `askSpares`: si el segmento tarda 2,5 s o 2 s, lanza peticiones paralelas de
    respaldo y entrega la que conteste primero.
  - `holdLiveManifest`: durante 20 s (`LIVE_HOLD_MS`) repite la última lista
    buena si la CDN falla, para que el reproductor espere en vez de cortar.
  - Entrega 502 en fallos persistentes y `Content-Type: video/mp2t`; nunca un
    200 vacío.
- **Estadísticas**: `proxy.stats()` expone `reqs`, `errors`, `timeouts`,
  `badStatus`, `re409`, `resumed`, `lastError`, últimos manifiestos (`hls`),
  últimos segmentos (`seg`) y rechazos de auth (`auth`, `live` con contadores
  `renewOk`/`renewFail`/`sameSession`/`sameToken`), sin URLs ni tokens.
- **Subtítulos e imágenes**: `/sub/<token>.srt` reenvía con UA Ranger; `/img/`
  descarga la portada con UA Ranger, sigue hasta 2 redirecciones, la sirve con
  `Cache-Control: private, max-age=86400` y, si la app pide `&w=`, la redimensiona
  (`image-resize.js`).
- **Modo fluido** (`ffmpeg-relay.js`): FFmpeg local (`ffmpeg` 7.0.2 armhf dentro
  del IPK) hace copia de audio/vídeo a fMP4 `hvc1` o TS en
  `http://127.0.0.1:8787/s/<token>.mp4`; presupuesto de arranque 28 s, autotest
  diferido, reutiliza `/tmp/xuper-ffmpeg`, registra las últimas 40 líneas en
  `relayLog` y `/tmp/xuper-relay.log` con `safeLine()` que oculta URLs/tokens.

---

## 5. Catálogo, EPG, imágenes y addons

- **Home** (`home(root, page)`): `getNextColumns` con `columnCode` de
  `ROOT_CODES` (`masnew_featured`, `masnew_movies`, `masnew_series`,
  `masnew_anime`, `masnew_kids`, `masnew_free`), `pageSize=60`; aplana todas las
  filas (`itemsFromTree`) y guarda `columnsFromTree` (columnas con muestra).
  Caché `treeCache` de 10 min (máx. 12 entradas). Si hay menos de 90 títulos,
  `enrichCatalog()` completa con búsquedas semilla (`ROOT_SEEDS`: «2026», «2025»,
  «disney», «marvel», etc.) intercalando un `setTimeout(30 ms)` entre semillas
  para no bloquear el proxy de vídeo en TVs de 1 GB. Si el portal tarda >15 s o
  falla, cae a MovieZone; si no hay otro, hay un timeout de 28 s.
- **Categoría completa** (`shelf(columnId, page)`): `v3/getShelveData` con
  `pageSize=50`, `columnType="2"`; deduplica por id y devuelve `total` desde
  `assetListTotalSize`.
- **Búsqueda** (`search(value, page)`): `v3/searchByName` (`pageSize=50`),
  aplana `searchItemList[].itemList`, caché 3 min (máx. 16), fallback a
  MovieZone si falla o no devuelve nada.
- **Detalle** (`detail(contentId)`): `v4/getItemData` con `type` deducido del
  `itemCache` (serie si `kind=serie`, `type=teleplay` o tiene episodios) y
  reintento con el tipo contrario si falla; reintenta una vez tras error
  temporal (900 ms). Devuelve `item`, `episodes` (`simpleProgramList`) y
  `seasons` (`sameSeasonSeriesList`). Si el portal responde `portal*`, devuelve
  el ítem cacheado con listas vacías en lugar de fallar. **No** agrupa
  temporadas repetidas ni fusiona episodios de copias distintas: solo lee la
  lista de la ficha recibida.
- **Categorías de vivo** (`getLiveCategories()`): `getNextColumns` con
  `columnCode="masnew_live"`, `pageSize=200`; devuelve `recommendList[].columnId`
  con nombre y código. `liveCategoriesCache` **no tiene TTL ni límite**; se
  guarda en memoria hasta reiniciar el servicio.
- **Canales** (`getLiveChannels(columnId, page, pageSize)`): `v6/getLiveData`,
  por defecto `columnId=76182` y `pageSize=20` (la app pagina), tope 250; guarda
  `liveChannelCache` (máx. 600, sin TTL) y marca `uhd` si `quality === "3"`.
  No hay paginación automática hasta el final en el servicio: la página la pide
  la UI.
- **EPG**: **no existe**. No hay llamada a guía, `programList`, `epg` ni
  `tvGuide` en el servicio; cada canal se pinta con `now: "En vivo"`, `next: ""`,
  `time: ""`. `tests/live-guide.test.js` prueba la lista/categorías, no una guía
  de programación.
- **Addons M3U** (`parseM3u`/`fetchM3u`): descarga una URL M3U con UA de SmartTV,
  sigue redirecciones, parsea `#EXTINF` (`tvg-logo`, `group-title`, `tvg-name`),
  `#EXTGRP` y la URL; caché 1 h (máx. 3), timeout 20 s. Los canales quedan como
  `m3u_<n>`.
- **TVPlus** (`tvplus.js`): scraping de `tvplusgratis.org` para unos canales
  deportivos expuestos como `tvplus:<code>`; se integra en `resolveLive` por
  prefijo.
- **MovieZone** (`moviezone.js`): catálogo/resolución alternativos (búsqueda,
  home, detalle, resolve) usados como rescate en `home`, `search`, `resolve`,
  `mediaInfo` y `detail` cuando el portal falla o no trae resultados.
- **Imágenes**: la app pide `/img/<base64url>&w=<ancho>` al proxy; el servicio
  descarga la portada del portal con UA Ranger y la redimensiona en el TV. No
  hay enriquecimiento externo (TMDB no existe en este repo).
- **Progreso/historial/favoritos**: viven en el frontend (`localStorage`); el
  servicio no guarda progreso ni favoritos.

---

## 6. Operación: releases, actualización, diagnóstico y recuperación

### 6.1 Workflows y releases

- `release-ipk.yml`: se dispara con tags `v*` o `workflow_dispatch` con `tag`.
  Resuelve el tag, hace checkout de ese tag, ejecuta `tools/check-release.js`
  (coincidencia de versiones entre `version.json`, `appinfo.json`, `package.json`,
  `app.js` e `index.html`; sintaxis **ES5** con `acorn --ecma5` sobre todo el
  servicio y la app; reglas de `AGENTS.md`; 44 archivos de prueba Node), restaura
  FFmpeg desde `tools/vendor` verificando dos SHA-256 (archivo y binario), empaqueta
  con `ares-package`, fuerza `0755` de `ffmpeg` en el IPK, calcula SHA-256 y
  publica con `gh release create` (o `release upload --clobber` + `--draft=false`
  si ya existe). Inyecta `js/build-channel.js` con
  `window.__XUPER_BUILD = { channel: "oficial", built: ... }`.
- `checks.yml`: solo en `pull_request`, corre `check-release.js`.
- `seeds.yml`: cron cada hora (minutos 17 y 47); hace checkout de la rama `seeds`,
  conecta Cloudflare WARP para evitar IP de datacenter bloqueada, acuña semillas
  con `tools/mint-seeds.js` (2 intentos de 11 min), publica `seeds.json` en la
  rama `seeds` y pega el resumen de `seed-health.js`. Existe `seeds-fallback.json`
  empaquetado.
- `seeds-health.yml`: watchdog que lee el pool publicado, crea/actualiza issues
  de GitHub con avisos de nivel bajo/crítico de semillas vivas y dispara
  `seeds.yml` si hace falta.
- `notify-telegram-release.yml`: avisa en Telegram de cada release publicada,
  con reintentos por fallo TLS y enlace directo al IPK.
- `tools/auto-renew-seeds.vbs` y `ACTUALIZAR-SEMILLAS.bat` permiten renovar el
  pool desde un PC Windows, fuera de CI.

Puntos críticos del pipeline frente a Xuper-KMP:

- El workflow **no verifica** que el tag sea el HEAD de `main` ni que el commit
  haya pasado CI; publica sobre cualquier tag `v*`.
- Publica con `--clobber` sobre una release existente en vez de exigir etiqueta
  nueva; el canal es único (`v*`), sin separación por plataforma.
- `minWebos` existe en `version.json` pero el updater no lo usa.
- El SHA-256 del IPK se calcula y se muestra, pero `version.json` debe
  actualizarse a mano (el workflow no lo regenera ni lo valida contra la release).
- El CHANGELOG sale de `version.json`, no de los commits.
- No hay firma del IPK; solo hash y la integridad de `app.js` que reporta
  `integrity.js`.

### 6.2 Auto-actualización

`updater.js`:

- `UPDATE_MANIFEST_URLS`: tres espejos de `version.json` (rama `main`, rama
  `feature/catalog-webos-compat` y jsDelivr); prueba en orden con cache-busting
  `?t=`. Evita el límite de la API de GitHub.
- `checkUpdate()` compara semver (`compareSemVer`) y devuelve `updateAvailable`,
  `latestVersion`, `ipkUrl`, `sha256`, `changelog`, `releaseDate`.
- `applyUpdate(ipkUrl, onProgress, onDone, targetVersion, sha256)` exige un
  SHA-256 de 64 hex; si no, aborta. Descarga con redirecciones (máx. 6) y
  `resolveHostIp` (DoH), verifica SHA-256 al terminar y borra el archivo si no
  coincide. Instala con `luna-send-pub` contra
  `luna://com.webos.appInstallService/dev/install` (`id`, `ipkUrl`, `subscribe`),
  borra el IPK, relanza la app y termina el proceso.
- La app guarda el IPK en `/tmp/com.webosflux.xuptertv.fidelity_<ver>_all.ipk` y
  `removeOldInstallers()` elimina IPKs de versiones ≤ la instalada.
- La instalación se hace desde la propia TV sin confirmación del usuario fuera
  de la UI del updater; no hay verificación de firma del paquete.

### 6.3 Configuración del usuario y ajustes

- Sesión: manual (`setSession` con `userId`/`userToken`/`sn`), cuenta compartida
  (`action:"shared"`) o reseteo profundo de identidad (`action:"reset"` →
  `resetIdentity()`, que borra sesión, semillas muertas, cachés y vuelve a
  activar).
- `setBearer`: actualiza el bearer del backend de semillas de Kino y lo persiste
  en `/tmp/xuper-bearer.json`.
- `setProxy`: guarda un proxy de salida en `/tmp/xuper-proxy.json` y recrea
  agentes.
- `devModeStatus` / `devModeRenew`: consultan y renuevan el Modo desarrollador de
  webOS (la sesión caduca cada 50 h).
- Ajustes de la UI: calidad (auto/720/1080/2160), HEVC, UHD, audio preferido,
  «Modo fluido» Normal/Fluido por título y global, DNS, pantalla, cuenta local,
  favoritos, historial, addons M3U, bloqueo.
- La app guarda preferencias en `localStorage` y tiene migraciones de valores
  viejos (p. ej. purga del «Modo fluido» forzado de versiones anteriores).

### 6.4 Diagnóstico, telemetría y recuperación

- **`netdiag`**: por cada host del portal (y los resueltos recientemente por DoH)
  compara DNS del TV, DNS seguro (DoH), TCP 443 y HTTPS, y clasifica
  (`sin-tcp`, `sin-salida`, DNS alterado, bloqueado, correcto, etc.); además
  prueba capas: portal (`v8/active` en el primer host), sesión (userId/token,
  `lastError`), vivo y VOD con URL/cabeceras reales; adjunta versión, estado del
  relay, `relay.state()`, últimas 24 entradas de `liveLogRing`, `proxy.stats()`
  y códecs que reporta la app. Timeout global de 24 s.
- **`ping`**: versión, hosts, puerto del proxy, disponibilidad de FFmpeg,
  estado del relay, proxy de salida, resumen de semillas (`pool`, `total`,
  `freshAt`, `usingSeed`, `isShared`, `dead`, `lastError`), sesión (`kind`,
  `ready`, `lastError`) y `proxyStats`.
- **`liveLog`**: anillo de eventos del reproductor (tiempo, buffer, estado,
  errores del proxy) sin URL/token/cabeceras.
- **`integrity`**: SHA-256 real de `js/app.js` instalado frente al de
  `version.json` (`builds[version]`) y marca de distribución
  `__XUPER_BUILD`.
- **Reporte de soporte** (`sendReport`): la app arma un texto anonimizado (sin
  enlaces, tokens, cabeceras ni historial) con versión, modelo, pantalla, red,
  sesión, relay, últimos eventos; el servicio lo envía a un worker de Cloudflare
  (`tools/telegram-report-worker.js`) que lo reenvía a Telegram y devuelve un
  código `RPT-XXXX`. El usuario puede enviarlo desde Diagnóstico → Enviar
  reporte. También existe `DIAGNOSTICO-TV.bat` para sacar `ping` y logs por SSH.
- **Recuperación automática**: watchdog de cola, limpieza de IP por host,
  failover/hedging de hosts y HTTP plano, rotación de semillas, cuenta
  compartida y reseteo de identidad; en reproducción: re-firma, renovación de
  token, CDN de respaldo, SNI camuflado, segmentos paralelos, reanudación de
  rangos y retención de manifiesto 20 s; en Modo fluido: cambios de contenedor
  (fMP4 → H.264 → TS → Normal) y vigilantes anti-pantalla-negra documentados en
  el README y `AGENTS.md`; `devModeRenew` para renovar el modo desarrollador.

Crítica honesta: hay bastante dependencia de redacción y de «manos externas»
(cuenta compartida, bearer, worker de Telegram, backend de Kino). El reporte
sale del TV hacia un worker de terceros; aunque el código dice anonimizar, es
telemetría remota activada por el usuario, algo que Xuper-KMP no tiene ni
quiere.

---

## 7. Comparación honesta con Xuper-KMP (0.3.6)

| Área | XUPER-HYDRA-PORT-WEBOS (3.1.179) | Xuper-KMP (0.3.6) | Quién está mejor y por qué |
|---|---|---|---|
| **Portal y cabeceras** | Envía `X-Request-Trace` (UUID v4) y `X-Client-Meta` (`md5(trace+salt)`) en todas las rutas (`magis.js:post`); `apkVer=49920`, `spkgVer=2024-12-06 10:43:45_33_13_`, UA `okhttp/3.12.12`; `portalCode` en el cuerpo. | Mismas dos cabeceras en `PortalTrace.kt` y en `portalPost` del repositorio; `XuperPortalClient.portalHeaders()` añade `Cache-Control: no-store` y `portalCode` opcional; UA `okhttp/4.9.3` en el cliente y `okhttp/3.12.12` en el registro. | **Empate.** Ambos tienen el requisito del portal vigente. WebOS manda `apkVer` y `apkVersion` alineados a 49920; KMP separa cabecera y cuerpo como el cliente real. |
| **Perfil y clave** | Clave `KEY_HEX`, hosts, `appId`, versión y `spkgVer` fijos en `magis.js`; sin `config/get` ni perfil remoto. Cambiar de build/clave/host exige IPK nuevo. | Defaults locales iguales (mismos 10 hosts, `db5ddf…`, `com.android.msandroid`, 49920) + `PortalProfile` remoto (`akiro9982.github.io/xuper-profile/profile.json`) y persistido, con candidatas de clave y sondeo verificado. Tampoco llama a `config/get`. | **KMP.** Rota perfil/hosts/clave/build sin recompilar y solo adopta lo que el portal acepta; WebOS queda congelado hasta recompilar. Ambos siguen sin usar `config/get`. |
| **Sesión y failover** | Hosts en paralelo con hedge de 1,5 s, timeout de 6 s, HTTP plano a 1,2 s, IP preferida y rotación; DoH **siempre**; cola con ritmo 450 ms y watchdog 12 s; sesión en `/tmp` 90 min; identidad nueva en cada activación; rescate con semillas + cuenta compartida. | `NexusPortal` persiste identidad (`sn`, `snToken`, `openNum`), re-registra solo si cambia el host de registro, `openNum` creciente; `SessionManager` refresca a 30 min o al vencer el token, reintento por kick con debounce de 60 s; failover secuencial de hosts; sin cola de ritmo ni hedge; `recoverConnection()` sondea builds (corto 64, perfil, largo 1200×5, bloques de 16 en paralelo) ante `portal200001`. | **KMP en identidad y versión; WebOS en resiliencia de red.** KMP no quema dispositivo nuevo ni pierde la sesión ante un `portal200001`; WebOS sobrevive mejor a DNS secuestrado, TLS filtrado y sockets colgados, pero depende de semillas ajenas y recrea identidad en cada activación. |
| **SLB** | `v15` con respaldo `v14`; caché 5 min solo si hay CDN VOD; en vivo lo pide **con `liveCodeList=["masnew_live"]`**, no con el código del canal; recoge todos los CDN `cfl` con `main_addr` y `spared_addr`. | `v15/getSlbInfo` con `liveCodeList=[channelCode]` (y cae al SLB de sesión si falla); TTL acotado por `min(refresco, invalidTime, expired-5 min)` en `SessionManager.slbLifetimeMs`; elige CDN por `cdnType=4` y tag. | **KMP.** El SLB por canal evita hosts caducados que dan 403; WebOS compensa con `backupUrls` y re-resolución, pero pide el SLB general aunque conozca el código del canal. En VOD ambos son equivalentes. |
| **Directo** | `v4/startPlayLive` con 3 variantes de cuerpo; firma `sign_o3` local; proxy propio con calibración de reloj **por host**, re-firma por petición, renovación de token ante 409, rotación de CDN con `DISCONTINUITY`, SNI camuflado de CacheFly, segmentos paralelos, reanudación por rangos, retención de manifiesto y renumeración monotónica de `MEDIA-SEQUENCE`; 2 min de caché por canal. | `LivePlaylistPolicy` + `LiveHlsProxy` en loopback: reescribe URIs/`EXT-X-KEY`, firma con la hora local, 3 intentos por segmento con 350 ms, cambia de CDN si falla, 502 si no hay 200; sin calibración de reloj, sin renovación de sesión ante 409, sin segmentos paralelos ni reanudación, sin `DISCONTINUITY`; caché de canales incompleta (sin TTL). | **WebOS, con diferencia.** Su proxy está endurecido contra los fallos reales del CDN (409 por reloj, huecos, cortes a mitad, CDN caído). KMP es más simple y puede fallar en esos casos. |
| **VOD** | `v10/startPlayVOD` con `type="1"` incluso para series; caché de 60 s y dedupe; ranking fino de pistas (calidad, HEVC/UHD, fps, bitrate, audio latino); URL `https://<cdn>/vod/<id>_media.<ts\|mp4>` con `Content-Auth` del SLB; `backupUrls`; proxy local con rangos; rescate MovieZone. | `playTicket` distingue película (`type="1"`) y serie (`type="0"`, episodio, `episodeNumberList`), descubre la columna VOD vigente y la invalida ante `portal100002`; URL con parámetros de sesión (`dev_id`, `expired`, …) y solo UA Ranger; sondeo paralelo de variantes × CDN con corte a 2,5 s y comprobación de sync `0x47`; `h264FirstFallbacks`; subtítulos/audio propios. | **KMP en corrección de protocolo (series, columna, sondeo de fuentes); WebOS en selección de pista y proxy.** WebOS no resuelve la columna VOD de series ni separa su `type`; KMP no tiene el ranking fino de calidad/audio ni el rescate alternativo. |
| **Catálogo y EPG** | Home por `getNextColumns` (60) + relleno con búsquedas semilla; categoría por `v3/getShelveData` (50); búsqueda `v3/searchByName` (50); detalle `v4/getItemData`; vivo por `getNextColumns(masnew_live)` y `v6/getLiveData` paginado por la UI; **sin EPG** (solo «En vivo»); sin TMDB; addons M3U y TVPlus; MovieZone como respaldo. | Home `nextColumns` + `catalogAssets()` hasta 4 páginas; árbol LIVE por `getColumnContents` con LRU de 24 categorías; `v3/searchByContent`; `SeriesGrouping`/`SeasonMerge` para unir temporadas y copias con títulos/alias distintos; TMDB en español con caché persistida; **sin EPG**. | **KMP en calidad de catálogo y series.** WebOS gana en fuentes de respaldo (MovieZone, addons M3U, TVPlus) y en algo de catálogo curado por búsqueda, pero su manejo de series es plano y no tiene enriquecimiento. |
| **Caché** | Muchas cachés en memoria con TTL y poda: árbol 10 min (12), búsqueda 3 min (16), ítems 300, play 60 s (12), canal vivo 600 (sin TTL), resolución viva 2 min (40), SLB 5 min, M3U 1 h (3); `liveCategoriesCache` sin TTL ni límite; sesión/semillas en `/tmp`. | Caché en memoria con TTL y LRU para detalle (5 min, 48), temporadas (10 min, 16), búsqueda (3 min, 32), árbol vivo (10 min, 24); `liveChannelsCache`, `homeCache`, `catalogCache` y `slbCache` del repositorio **sin TTL ni invalidación**; perfil/identidad/TMDB persistidos en el almacén de la app. | **WebOS en política de TTL/limpieza; KMP en persistencia.** WebOS acota casi todo (salvo categorías vivas) y refresca; en KMP el SLB y los canales quedan cacheados indefinidamente en `XuperRepository`, un riesgo real cuando rotan hosts. |
| **Diagnóstico** | `netdiag` por capas (DNS TV vs DoH, TCP, HTTPS, portal, sesión, vivo/VOD), `ping`, `integrity`, `liveLog`, `proxy.stats()`, log del relay, reporte `RPT-XXXX` a Telegram, watchdog de semillas con issues, `DIAGNOSTICO-TV.bat`. | `Diag.kt` en móvil, herramientas de escritorio (`Diagnose`, `LiveInfo`, `PrintUrl`, `UpdateProbe`, `UiShotProbe`, `TmdbProbe`) con sonda en escritorio oculto; sin diagnóstico integrado en la UI de escritorio ni reporte remoto; logs de pantalla completa/mpv en LOCALAPPDATA. | **WebOS en diagnóstico de usuario final y en el propio televisor.** KMP tiene buenas sondas de desarrollo, pero no una pantalla de diagnóstico de red/sesión para el usuario ni captura de reportes. |
| **Actualizaciones** | `version.json` con 3 espejos (evita rate limit), SHA-256 obligatorio, descarga con DoH y redirecciones, instala por Luna y relanza; un solo canal `v*`; workflow no valida HEAD ni CI, publica con `--clobber`, sin firma de paquete ni `minWebos` efectivo. | GitHub Releases API por canal (`mobile-v*`, `tv-v*`, `desktop-v*`), SHA-256 por `digest` o `.sha256`, verificación de certificado Android, MSI con `msiexec /passive`, workflow exige tag en HEAD de `main`, versión en `version.properties`, canales por rutas, APK firmado y verificado; depende de la API de GitHub (límite sin token) y del release por canal. | **KMP en seguridad y disciplina de release; WebOS en espejos del manifiesto.** WebOS evita el rate limit con `version.json` replicado, pero su pipeline permite releases sobre commits viejos, sobrescribe assets y no firma. |
| **DNS y red** | `dnsx.js`: 20 proveedores DoH en paralelo, bootstrap estático de IPs, `prepare()` con IP fija y SNI real, limpieza por host al fallar, caché 10 min; TLS y certificados **sin validar** en todos los tramos. | `DohDns`: primero DNS del sistema, si falla DoH contra 1.1.1.1 y 8.8.8.8, caché 5 min; `LegacyTls` con raíces empaquetadas para Android viejo; certificados validados por defecto. | **WebOS en evasión de DNS envenenado; KMP en seguridad TLS.** KMP solo usa DoH si el DNS del sistema «falla», y un DNS envenenado suele responder una IP válida pero muerta. WebOS fuerza DoH y prueba TCP/DoH, pero desactiva `rejectUnauthorized` en todo. |
| **Seguridad y operación** | Credenciales compartidas, bearer de Kino y clave/hosts en texto plano en el repo; sesión y semillas en `/tmp`; rescate por semillas de terceros; sin `config/get`; `integrity` solo cubre `app.js`. | Sin telemetría; identidad propia por instalación; perfil remoto verificado; APK firmado con Keystore en CI; `AGENTS.md` con reglas de release; pruebas unitarias y sondas reales. | **KMP, claramente.** WebOS asume mucha fragilidad operativa (depende de credenciales y servicios ajenos) y de seguridad (TLS sin verificar, secretos en claro), aunque su resiliencia de red es notable. |

---

## 8. Mejoras que vale la pena portar y dónde ya vamos por delante

### 8.1 Mejoras concretas de WebOS que valdría la pena portar a Xuper-KMP

1. **Proxy del directo endurecido**: calibración del reloj por host con el
   header `Date` del CDN antes de firmar `sign2` (evita los 409), renovación de
   sesión/token cuando el CDN insiste con 403/409/451, `#EXT-X-DISCONTINUITY`
   al rotar de CDN, `#EXT-X-START` y renumeración monotónica de
   `MEDIA-SEQUENCE` para el reproductor nativo, y retención del último
   manifiesto bueno durante una caída breve. Es el bloque con más valor práctico.
2. **DNS que no confía en el del sistema**: resolver el portal y los CDN por DoH
   siempre (o comparar la IP del sistema contra DoH y usar la de DoH si
   discrepan), con varios proveedores en paralelo y bootstrap de IPs, en vez de
   usar DoH solo si el DNS del sistema lanza error. En países con DNS envenenado
   es la diferencia entre fallar y funcionar.
3. **Ritmo y watchdog de peticiones**: cola con 450 ms entre llamadas, vía
   urgente, deduplicación de llamadas en vuelo y watchdog de 12 s para liberar la
   cola si un socket queda colgado; más failover con hedge si el host primario
   tarda. Reduce bloqueos y evita quedarse en «sin conexión».
4. **Diagnóstico de red para el usuario**: pantalla que compare DNS del sistema
   frente a DoH, TCP y HTTPS por host y pruebe portal/sesión/vivo/VOD por capas,
   con estadísticas del proxy y últimos eventos del reproductor sin secretos.
5. **Caché con TTL y poda**: aplicar TTL/LRU también a `slbCache`,
   `liveChannelsCache`, `liveCategoriesCache`, `homeCache` y `catalogCache` de
   `XuperRepository`; hoy algunos viven para siempre dentro de la sesión.
6. **Manifiesto de actualización replicado** (`version.json` con espejos) o
   caché del release para no depender solo de la API de GitHub sin token, que
   tiene límite de 60 consultas por hora por IP.
7. **Selección fina de pista VOD** (calidad, HEVC/UHD, fps, bitrate, preferencia
   de audio latino) y `backupUrls` por CDN con reanudación de rangos en el proxy
   VOD.

### 8.2 Donde Xuper-KMP ya va por delante

- **Perfil remoto y recuperación de versión**: rotación de build/clave/hosts sin
  recompilar y sondeo verificado; WebOS exige IPK nuevo y ante `portal200001`
  borra la sesión y salta a semillas.
- **Identidad persistente y propia**: `sn`/`snToken`/`openNum` guardados y
  renovación coherente; WebOS crea huella nueva en cada activación y no tiene
  cuenta propia de usuario.
- **Seguridad TLS**: KMP valida certificados (con raíces legacy solo donde hace
  falta); WebOS pone `rejectUnauthorized: false` en portal, CDN, DoH y updates y
  acepta HTTP plano.
- **Sin credenciales compartidas ni telemetría**: KMP no depende de una cuenta
  compartida, un bearer ajeno, un backend de semillas ni un worker de terceros
  para funcionar; todo lo necesario está en el dispositivo.
- **Series y catálogo**: descubrimiento de columna VOD, `type` correcto para
  series, fusión de temporadas/copias con títulos distintos, `searchByContent`,
  TMDB en español con caché persistida y agrupación de catálogo. WebOS solo lee
  `simpleProgramList`/`sameSeasonSeriesList` de la ficha y no enriquece.
- **VOD por serie y sondeo de fuentes**: ticket correcto con `episodeNumberList`
  y sondeo paralelo de variantes × CDN con comprobación de sync; WebOS manda
  `type="1"` siempre y depende del primer CDN que el SLB ponga delante.
- **Actualizaciones y releases**: canales separados por plataforma, tag exigido
  en HEAD de `main`, versión desde `version.properties`, notas deterministas de
  commits, APK firmado con Keystore y verificado, `digest`/`.sha256` y
  verificación de certificado en Android. WebOS tiene un solo canal, no valida
  HEAD/CI y sobrescribe releases.
- **Pruebas y sondas reales**: pruebas unitarias de protocolo, failover,
  sesión, `TweakedMd5`, versiones y sondas con ventana real en escritorio oculto;
  WebOS tiene muchas pruebas Node útiles, pero de lógica y escenarios simulados.

---

## 9. Conclusiones

1. **WebOS es un cliente completo y muy trabajado en la capa de red y
   reproducción**, no un simple envoltorio: 3DES, cabeceras de traza del portal
   vigente, cola con ritmo, hosts con hedge y HTTP plano, DoH siempre, semillas
   de rescate, proxy HLS con reloj calibrado por CDN y modo FFmpeg local.
2. **Su punto débil es el perfil y la identidad**: clave, hosts, `appId` y
   versión están fijos en `magis.js`, no usa `config/get` ni perfil remoto, crea
   una identidad nueva en cada activación y trata `portal200001` como sesión
   muerta yendo a semillas en vez de sondear builds.
3. **La resiliencia de red es su mayor aporte**: el proxy del directo maneja
   409 por desfase de reloj, renovación de token, rotación de CDN con
   `DISCONTINUITY`, segmentos paralelos, reanudación por rangos y retención de
   manifiesto; el diagnóstico de red y el control de DNS son muy superiores a
   los de Xuper-KMP.
4. **Xuper-KMP es más robusto y limpio en protocolo, seguridad y operación**:
   perfil remoto verificado, identidad persistente, recuperación de versión,
   series y catálogo con más lógica, TLS validado, sin credenciales ajenas ni
   telemetría, y un pipeline de release con canales, firma y verificación.
5. **La combinación ideal** es portar a Xuper-KMP el proxy de directo, el DoH
   preferente, la cola con ritmo/watchdog, el diagnóstico por capas y los TTL de
   caché de WebOS, sin adoptar su modelo de semillas/cuenta compartida, su TLS
   sin verificar ni su perfil congelado en código.
