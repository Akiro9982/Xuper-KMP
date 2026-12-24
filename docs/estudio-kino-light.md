# Estudio de `BSG-Walter/kino-light`: cómo reconstruyó la conexión con el portal Xuper

Fecha del estudio: 2026-12-24.
Repo estudiado: `https://github.com/BSG-Walter/kino-light`, commit `3f7c166` del 2026-09-15.
Código analizado: `app/src/main/java/com/arkiv/player/data/magis/`,
`data/credentials/`, `data/gateway/MagisIdentityRepair.kt`,
`data/local/MagisDownloadStrategy.kt`, `playback/MagisEphemeral.kt`,
`playback/LiveHlsProxy.kt`, `playback/SegmentSignature.kt`,
`ui/player/MagisExoPlayer.kt`, `AppGraph.kt` y los documentos de `docs/`.
Referencia de comparación: `contexto-portal-xuper.md` (portal vigente, perfil 49920).

> El documento describe solo comportamiento visible en el código público. Las citas
> son fragmentos cortos; no se reproduce código de la app ni se incluye ninguna
> valoración sobre licencias o permisos.

---

## 1. Qué es kino-light y en qué consistió la reconstrucción

Kino Light (antes «Arkiv») es una app Android en Kotlin que nació para ver el catálogo
de Xuper sin la app original: el README lo resume como «estudiar cómo esa app habla
con los servidores de Xuper y reconstruir esa misma conexión desde cero».

La reconstrucción pasó por dos etapas que dejan huella en el código:

1. **Volcado del protocolo a partir de la app original.** Los comentarios citan el
   decompilado (`jadx` + `apktool`) y una implementación intermedia en Python
   (`arkiv-api`, con `vendor/iptv_client.py`, `session.py`, `adapter.py`, `live.py`,
   `sign_o3.py`, `tweaked_md5.py`). kino-light es en gran parte un puerto Python →
   Kotlin de ese protocolo ya capturado (`docs/superpowers/specs/2026-09-09-arkiv-light-magis-cliente-directo-design.md`).
2. **Retirada del servidor propio.** En septiembre de 2026 el proyecto eliminó su
   gateway y pasó a hablar directo con el portal y con los CDN. Eso obligó a mover a
   la app la firma por segmento del vivo (antes la pedía al gateway) y a dejar de
   depender de «refs» firmados por servidor. El documento de auditoría
   (`docs/AUDITORIA_REPRODUCTOR_VS_MAGIS.md`) y el diseño
   `2026-09-08-arkiv-light-magis-poda-design.md` narran esa poda.

Las piezas que forman el protocolo reconstruido son cuatro: el **transporte**
(OkHttp + cifrado del cuerpo), la **identidad del aparato** (`sn` acuñado y sesión),
el **catálogo/resolución** y el **CDN** (URLs firmadas, cabeceras por stream y firma
`sign_o3` de cada segmento).

---

## 2. Arquitectura: qué clase hace cada parte

Todo vive en `com.arkiv.player.data.magis`, salvo las de reproducción y la de
reparación de identidad. El cableado está en `AppGraph.kt` (propiedades `magisPortal`,
`magisSession`, `magisCatalog`, `magisSource`, `magisLive`, `liveCatalog`,
`liveHlsProxy`, `liveController`).

| Clase / archivo | Responsabilidad | Depende de |
|---|---|---|
| `MagisPortalClient` (con interfaz `MagisPortalClientLike`) | Único punto de salida HTTP al portal. Arma el cuerpo (campos base + `deviceDict`), cifra, elige host, aplica ritmo entre llamadas, descifra `data` y clasifica el resultado. | `MagisCrypto`, lista de hosts, `appId`, `apkVersion`, proveedor de `sn` |
| `MagisCrypto` | Cifra y descifra el cuerpo: 3DES-EDE/ECB/PKCS5, salida `hex(base64(...))` y el inverso. | clave 3DES en hex |
| `TweakedMd5` | MD5 modificado de Magis y cálculo de `sign2` (`sign_o3`) para el vivo. | nada externo |
| `MagisSession` | Identidad: acuña dispositivo (`v3/snToken` → `sn` → `v8/active`), login (`v8/login`), registro con código por email, logout, reautenticación reactiva y reintento único (`withValidSession`). Guarda en `MagisCredentialStore`. | `MagisPortalClientLike`, `MagisCredentialStore` |
| `MagisCredentialStore` (impl. `EncryptedMagisCredentialStore`) | Persiste `userId`, `userToken`, `jwtToken`, `sn` y email+contraseña en `EncryptedSharedPreferences` (con reparación si el Keystore falla). | Android Keystore |
| `MagisSlb` (archivo de funciones) | Construye los parámetros de `v14/getSlbInfo`, detecta `sign_type=cfl` en el campo «url» (que es un querystring suelto) y extrae host pelado / URL con esquema. | — |
| `MagisCatalog` | Búsqueda, detalle y columnas (`v3/searchByName`, `v4/getItemData`, `getNextColumns`). Devuelve el JSON crudo y siempre pasa por `withValidSession`. | `MagisPortalClientLike`, `MagisSession` |
| `MagisResolve` | Resuelve VOD: `v10/startPlayVOD` por título + `v14/getSlbInfo` cacheado por sesión; elige pista (h264 antes que mp4), arma URL de CDN, cabeceras y subtítulos. | `MagisSession`, `appId`, `apkVersion` |
| `MagisLive` | Resuelve un canal: `v4/startPlayLive` + `v14/getSlbInfo` con el código del canal; devuelve `LiveSession` con todos los CDN `cfl`, `playCode` y licencia. No cachea nada. | `MagisSession`, `apkVersion` |
| `MagisLiveCatalog` | Categorías, canales paginados (`v6/getLiveData`, varias páginas) y árbol de secciones VOD (`getNextColumns`), con caché en memoria de 6 h. | `MagisCatalog`, `MagisPortalClientLike`, `MagisSession` |
| `MagisAccount` | Fachada para la UI: estado de vínculo (None/Linked), login, registro, desvínculo y mensajes de error propios. | `MagisSession` |
| `MagisSource` | Adaptador al contrato `ContentSource`: búsqueda, detalle, episodios y `resolve(ref)`, que delega en `MagisResolve`; enriquece con TMDB. | `MagisCatalog`, `MagisResolve`, TMDB |
| `MagisRef` | Ref local `magis1:<tipo>:<capítulo>:<contentId>` (sin caducidad ni firma); sabe leer también los refs base64+HMAC del antiguo gateway. | — |
| `MagisLive*` / `MagisResult` | `MagisResult` sella tres salidas: `Ok`, `PortalError(código, mensaje)` y `RedError(causa)`. | — |
| `MagisIdentityRepair` | No toca el portal: repara filas de biblioteca de Xuper que quedaron sin `tmdbId` consultando la fuente de contenido. | `ArkivRepository`, `ContentSource` |
| `TweakedMd5` + `SegmentSignature` (`LocalSignature`) | Firma local de cada petición al CDN del vivo: `start_moment` + `sign2` calculados en el aparato. | `TweakedMd5` |
| `MagisDownloadStrategy` | Descarga VOD: resuelve en el momento de descargar (el token de CDN dura ~48 h), reutiliza `.part` con `resumeKey` estable y aplica las cabeceras del CDN. | `ContentSource`, `HttpRangeDownloader` |
| `MagisEphemeral` | Paso de un `ref` al reproductor sin crear fila de biblioteca (contenido 18+); el `ref` viaja fuera de la URL. | — |
| `MagisExoPlayer` | Reproductor ExoPlayer del VOD sobre la URL del proxy local; ajusta búfer y recupera congelaciones. | URL proxificada |
| `LiveHlsProxy` | Proxy HLS local del vivo: pide el `#EXTM3U` al CDN con cabeceras, reescribe URIs a `127.0.0.1`, firma cada segmento y gestiona 401/403. | `SegmentSignature` |

### Cómo se conectan

```
            RemoteCredentialsStore (clave 3DES, hosts, appId, apkVersion)
                         │
                         ▼
 MagisCrypto ──► MagisPortalClient ◄── snProvider (MagisStore.sn)
                         ▲
          ┌──────────────┼──────────────────┬───────────────┐
          │              │                  │               │
     MagisSession   MagisCatalog       MagisResolve     MagisLive
          │              │                  │               │
  MagisCredentialStore   │             MagisSource     LiveController
                         │                                 │
                 MagisLiveCatalog                     LiveHlsProxy ◄─ LocalSignature ─► TweakedMd5
```

Regla de dependencias: solo `MagisPortalClient` y `MagisSession` saben que existe
`MagisResult`; el resto de clases devuelven datos crudos o modelos propios y nunca
lanza excepciones de red hacia arriba, salvo `MagisLive.resolveOrThrow` y
`MagisAccount`, que traducen a mensajes de UI.

---

## 3. Clave, material del portal y criptografía

### 3.1 De dónde salen la clave, el `appId`, el `apkVersion` y los hosts

kino-light **no trae** esos valores en el código ni en `BuildConfig`. Según
`docs/INVENTARIO_DE_LLAVES.md` y el spec `2026-09-15-split-credential-activation-design.md`,
cuando el repo y el APK pasaron a ser públicos se sacaron las cinco credenciales de
terceros del binario y se partieron en dos mitades:

- `CredentialsActivator` descarga `credentials.enc` del último release de GitHub
  (`.../releases/latest/download/credentials.enc`) con `CacheControl.FORCE_NETWORK`.
- `NativeCredentialResolver` (JNI, librería `credentials`; el `.cpp`/`.h` está
  fuera del repo público) expone cinco funciones que reciben ese blob y devuelven
  cada campo completo: `resolveIptv3desKey`, `resolveIptvHosts`,
  `resolveIptvAppId`, `resolveIptvApkVersion`, `resolveTmdbApiKey`. El spec
  describe el mecanismo como AES-GCM + desobfuscación + combinación por
  intercalado de mitades, con rechazo si detecta instrumentación.
- El resultado (`RemoteCredentials`) se guarda en `EncryptedRemoteCredentialsStore`
  (`arkiv_credentials_secure`) solo después de que la persona pulsa «Activar».
- `AppGraph.magisPortal` lee esos valores y construye:
  `hosts = creds.iptvHosts.split(",")`, `appId = creds.iptvAppId`,
  `apkVersion = creds.iptvApkVersion`, `MagisCrypto(creds.iptv3desKey)`.

Por tanto, el valor exacto de clave, hosts, `appId` y versión **no está en el repo**:
depende del blob publicado. Lo que sí es fijo en el código:

| Dato | Dónde vive | Valor en el código |
|---|---|---|
| `portalCode` | constante `PORTAL_CODE` en `MagisPortalClient` | `masnew` |
| `spkgVer` | constante `SPKG_VER` en `MagisPortalClient` | `2025-08-07 05:40:11_36_16_` |
| Cabecera `apkVer` | literal en `headers()` | `43404` (fijo, distinto del `apkVersion` del cuerpo) |
| Cabecera `apk` | `appId` de credenciales | variable (`com.android.msandroid` en los valores conocidos) |
| `spkgVer`/`sysVersion` del cuerpo | `SPKG_VER` | el mismo literal |
| User-Agent del portal | literal | `okhttp/3.12.12` |
| User-Agent del CDN | literales | `Ranger/4.9.4-17294ac0` (VOD y vivo) |
| `App`/`App-Version` del vivo | literales en `LiveHlsProxy` | `com.android.msandroid` / `49902` |
| Sal de `sn` | `SNTOKEN_SALT` en `MagisSession` | `ntFT65w6itH!lHCPw7D=@qnsFC5adD28` |
| Sal de contraseña | `PASSWORD_SALT` en `MagisSession` | `cloudstream` |
| MAC fija | `FIXED_MAC` | `02:00:00:00:00:00` |
| Ritmo mínimo | `RATE_LIMIT_MS` | 400 ms |
| TTL conservador SLB / canal | `TTL_SLB_S` / `CHANNEL_TTL_S` | 300 s |

Detalle importante: el comentario de `headers()` aclara que `apkVer` es un literal
`43404` **distinto** del `apkVersion` que va en el cuerpo; no es una errata. Y el
spec de 2026-09-09 proponía usar `IPTV_APK_VERSION` en `apkVer`; el código final
quedó con el literal fijo.

`MagisIdentityRepair` no participa de esta fuente: solo rellena metadatos TMDB de
títulos ya guardados.

### 3.2 Cifrado del cuerpo del portal

`MagisCrypto` implementa exactamente lo que ya conocemos del portal:

- Cifrado: `DESede/ECB/PKCS5Padding` con clave de 24 bytes leída de hex;
  luego Base64 del texto cifrado y, por último, hex ASCII de ese Base64
  (`bytesToHex(b64.toByteArray(US_ASCII))`).
- Descifrado: el inverso sobre el campo `data` de la respuesta.
- Sin IV (ECB). La clave nunca viaja: solo se usa en el aparato.

### 3.3 `TweakedMd5`: qué cambia y para qué sirve

`TweakedMd5` es una reimplementación propia de MD5 que **no** se usa para el portal
sino para firmar cada petición al CDN del vivo y cada segmento. Respecto al MD5
normal cambian solo dos cosas:

1. **El orden de mensajes de la ronda 1** no es `0..15` sino una permutación fija
   (`10, 11, 12, 13, 14, 15, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5`). Las rondas 2–4 son
   estándar.
2. **Cuatro constantes K** (índices 42, 45, 54 y 62) tienen valores distintos al
   MD5 estándar y se anotan como si fueran erratas de transcripción del original.

El resto (IV, funciones F/G/H/I, desplazamientos, padding little-endian, feed-forward
y salida hex) es MD5 de libro. El KDoc indica que se derivó emulando el binario
propietario y que se verificó contra el `.so` con 200 bloques aleatorios y cinco
vectores capturados de la app.

Uso concreto en `signO3(token, startMoment)`: calcula el digest sobre
`"token=<token>&sign2_method=sign_o3&instance=0&start_moment=<ms>"` más una sal
binaria propia (`"salt3333=4"` + 11 bytes). Esa sal es de la firma del vivo, no tiene
relación con la sal de `X-Client-Meta` del portal actual.

Las otras dos derivaciones MD5 del proyecto usan `MessageDigest` normal:
`sn = md5(snToken + SNTOKEN_SALT)` y `password = md5(password + "cloudstream")`.

---

## 4. Cabeceras: qué arma y qué firma

### 4.1 Peticiones al portal (`MagisPortalClient`)

Cabeceras fijas en cada `POST` a `<scheme>://<host>/api/portalCore/<path>`:

| Cabecera | Valor |
|---|---|
| `Content-Type` | `application/json;charset=utf-8` |
| `apk` | `appId` de credenciales |
| `apkVer` | `43404` (literal) |
| `spkgVer` | `2025-08-07 05:40:11_36_16_` |
| `User-Agent` | `okhttp/3.12.12` |

**No hay** `X-Request-Trace`, `X-Client-Meta` ni ninguna firma de cabecera. No se
firma la petición: el único «autenticado» del cuerpo es el cifrado 3DES y la sesión
(`userId`/`userToken`) que se mete dentro del JSON.

Cuerpo armado en `call()`:

1. Si `baseFields = true`: `portalCode = "masnew"`, `userId`, `userToken`.
2. Se mezclan los campos propios del endpoint (`bean`).
3. Se añade `deviceDict(sn)`, que **pisa** cualquier campo anterior. Sus claves:
   `loginType=2`, `appLanguage=en`, `apkVersion`, `sysVersion=SPKG_VER`,
   `appId`, `hardwareInfo=ranchu`, `model`/`product=sdk_gphone64_arm64`,
   `cpu=arm64-v8a`, `B29=""`, `reserve1=""`, `deviceToken=""`, `sn`,
   `drmId=""`, `sdkVer=36`. Los valores fijos son los del emulador con el que se
   capturó el protocolo.

Respuesta: se lee `returnCode`; si no es `"0"` devuelve `PortalError`; si
`data` viene no vacío, lo descifra con `MagisCrypto` y devuelve el JSON; si no,
devuelve el JSON tal cual. Los fallos de red/TLS/JSON no lanzan: pasan al
siguiente host. El último host que respondió queda como preferido y se prueba
primero en la llamada siguiente.

### 4.2 Peticiones al CDN (VOD y vivo)

No las hace `MagisPortalClient`, sino el reproductor a través de los proxies
locales, que inyectan las cabeceras:

- **VOD** (`MagisResolve.resolveVod` devuelve el mapa): `Content-Auth` (el
  querystring `cfl` de `url_list`), `Content-License` (primer `license` de
  `movieList[].licenseList`), `User-Agent: Ranger/4.9.4-17294ac0`,
  `App` (appId), `App-Version` (apkVersion).
- **Vivo** (`LiveHlsProxy.requestFromOrigin`): `Content-Auth` armado como
  `<authBase>&sign2_method=sign_o3&instance=0&start_moment=<ms>&sign2=<hex>`,
  `Content-License`, `User-Agent: Ranger/4.9.4-17294ac0`, `App`,
  `App-Version`, y un extra `X-Buffer: 0`.

Lo que se firma en el vivo es solo `sign2`, calculado con `TweakedMd5` sobre el
`token` del `authBase` y el instante en milisegundos. El resto de cabeceras son
constantes o vienen del portal. Para el VOD **no hay firma local**: se reenvía el
`Content-Auth` que dio `getSlbInfo`.

---

## 5. Cadena de peticiones completa

Todas las rutas son relativas a `/api/portalCore/`. `baseFields=true` añade
`portalCode` + sesión; todas llevan además `deviceDict`.

### 5.1 Configuración del portal: ausente

kino-light **no llama** a `/config/get` ni pide `ApkConfig`. No existe paso de
descubrimiento de perfil: hosts, `appId`, `apkVersion` y clave 3DES vienen del blob
de credenciales descargado aparte.

### 5.2 Activación anónima (sin cuenta)

1. `POST v3/snToken`, `baseFields=false`. Cuerpo: `hardwareFingerprint()` con
   `androidId`, `cpuId`, `serialNumber` y MACs aleatorias por acuñación, y el
   resto fijo de emulador (`goldfish_arm64`, `ranchu`, `sdk_gphone64_arm64`, etc.).
   `sn` va vacío porque aún no hay dispositivo.
2. Con la respuesta: `sn = sn` si viene; si no `md5(snToken + SNTOKEN_SALT)` en
   minúsculas. Se guarda el `sn` **antes** de activar para que `deviceDict` lo lleve.
3. `POST v8/active`, `baseFields=false`, con `snToken`, `authVersion/authCode/preCode`
   vacíos, `macAddr=02:00:00:00:00:00`, `reserve1`, `openNum=4`, `channel=default`,
   `matadata=""`, `signdata=""`. Exige `userToken` no vacío; guarda `userId`,
   `userToken`, `jwtToken` y conserva el `sn`.

Si hay un `sn` guardado sin token, primero intenta reactivar con `v8/active` y
`snToken=""`; solo acuña otro dispositivo si el portal responde `aaa100080` o
`aaa100082` (`INVALID_SN`). Otros errores no autorizan a gastar otro dispositivo.

### 5.3 Registro de cuenta nueva

Del spec de 2026-09-09 quedó fuera al principio, pero el código lo incluye:

1. `v3/snToken` → `sn` (dispositivo temporal, solo en memoria).
2. `v8/active` con `sn` override → `userId`, `userToken` (`PendingRegistration`).
3. `v2/sendEmailVerifyCode` con `email`, `type=1`, `userId`, `userToken`.
4. Al confirmar: `v2/validateVerifyCode` (`type`, `email`, `verifyCode`,
   `userId`, `userToken`).
5. `v2/bindEmail` (`email`, `pwd=md5(password+"cloudstream")`, `type`, `userId`,
   `userToken`).
6. `v8/login` con `accountType=2`, `userName=email`, `password` (mismo hash),
   `type=1`, `macAddr`, `channel=default` y campos vacíos.
7. Solo si todo salió bien, sustituye la sesión y la cuenta guardadas.

Un fallo intermedio no toca la sesión real del aparato.

### 5.4 Login de cuenta existente

`v8/login`, `baseFields=false`, mismo cuerpo que el paso 6 anterior. Se hace sin
activar antes (`loginWithoutLock`). Guarda sesión y credenciales.

### 5.5 Logout

`v5/loginOut` con `userId` y `userToken`; borra la cuenta, vacía el token pero
**conserva el `sn`** y vuelve a activación anónima con ese mismo dispositivo.

### 5.6 Reautenticación

`withValidSession` ejecuta el bloque; si devuelve `PortalError` (cualquier código,
no solo sesión caducada), reautentica y reintenta **una vez**. Un `RedError` no
reautentica. El orden de preferencia en `ensureSession` es: cuenta vinculada si
existe; si falla, anónimo; el vivo exige `hasAccountLinked`.

### 5.7 Catálogo y búsqueda (`MagisCatalog`)

Todas con `baseFields=true` y `withValidSession`:

| Ruta | Cuerpo (además de base + device) | Uso de la respuesta |
|---|---|---|
| `v3/searchByName` | `value`, `type=0`, `columnId=""`, `filter=""`, `pageNum`, `pageSize` | Búsqueda; `MagisSearch` recorta la consulta y reordena por parecido de palabras |
| `v4/getItemData` | `contentId`, `type` (`1` película, `0` serie), `sortType=0`, `language=en`, `macAddr` | Detalle; en series lee `assetData.simpleProgramList` y `sameSeasonSeriesList` |
| `getNextColumns` (sin prefijo de versión) | `columnCode`, `pageNum`, `pageSize`, `version=""` | Secciones con `recommendList` y primer `assetList`. Códigos: `masnew_live`, `masnew_movies`, `masnew_series`, `masnew_kids`, `masnew_anime`, `masnew_adult` |
| `v6/getLiveData` | `columnId`, `pageNum`, `pageSize=500`, `dataVersion=""`, `expireTimeStr=""` | `channelList`; pagina hasta 6 páginas y corta en la primera incompleta o sin códigos nuevos |

La categoría «Todos» (76182) se trata como cualquier otra y se pagina; el KDoc
anota 1040 canales reales en tres páginas. El EPG se responde vacío a propósito
(el portal no publica guía real).

### 5.8 Resolución VOD (`MagisResolve`)

1. `v10/startPlayVOD` (`baseFields=true`), cuerpo: `contentId` (el del capítulo
   reproducible, no el de la serie), `seriesContentId` (si es serie),
   `startTime=0`, `type=1`, `columnId=0`, `authType=""`.
   - Elige pista por `episodeList[0].totalMovieList[].movieList[]` con prioridad
     h264 y luego mp4.
   - Toma `licenseList[0].license`.
   - Lee subtítulos de `subtitleList[].file[0].url`.
2. `v14/getSlbInfo` (`slbRequestParams`): `hasPay=0`, `userIdentity=1`,
   `type=merge`, `appVer`, `lang=es`, `encMediaSupported=1`,
   `liveCodeList=["masnew_live"]`, `appParams=""`, `reserve1=MAC`,
   `pipFlag=0`.
   - Se cachea por sesión: TTL = mín(`invalidTime` del portal, `expired=` del
     `Content-Auth` menos 300 s de margen), o 300 s por defecto.
   - De `cdn_list` con `tag=vod` toma la entrada `url_list` con `cfl` y
     `tag=free`: `main_addr` (base) y `url` (auth).
3. Arma URL `https://<main_addr>/vod/<contentId>_media.<ext>`, con `ext=ts` si
   el portal dice `ts`, si no `mp4`, y cabeceras del CDN.

### 5.9 Resolución de vivo (`MagisLive`)

Exige cuenta vinculada; si no, corta antes de gastar llamadas. Por cada canal,
**sin caché**:

1. `v4/startPlayLive`, cuerpo: `channelCode`, `columnId=0`, `type=1`.
   - De `liveAddressList` elige la primera pareja completa `playCode` + `license`;
     si no hay, la primera con licencia y deja `playCode` vacío para usar el código
     del canal.
2. `v14/getSlbInfo` con `liveCodeList=[channelCode]` (el del canal, no el
   `playCode`).
   - Recoge **todos** los CDN `tag=live` con `sign_type=cfl`: `cflHost` es
     `main_addr` sin esquema ni ruta; `authBase` es el `url` de cada uno.
3. Valida `license` y que el `authBase` traiga `token`; TTL = `invalidTime` o 300 s.

`MagisSlb.isCfl` exige exactamente `sign_type=cfl` y trata el campo `url` como
querystring aunque no empiece por `?`.

### 5.10 Qué hace con cada respuesta

- Respuesta del portal con `returnCode != "0"`: `PortalError` con código y
  `errorMessage`; dispara reautenticación y reintento en `withValidSession`.
- Sin host que conteste: `RedError`; no reautentica.
- Respuestas de SLB sin CDN válido, licencia vacía o token ausente se convierten
  en códigos propios (`sin_media`, `sin_license`, `sin_cdn_vod`,
  `live_no_account`, `live_no_cdn`, `live_no_license`, `live_no_token`), pensados
  para verse en el log o en el mensaje de error.

---

## 6. Reproducción: stream, cabeceras y `#EXTM3U`

### 6.1 VOD

`MagisSource.resolve` decodifica el `ref`, busca el capítulo si es serie, llama a
`MagisResolve.resolveVod` y devuelve un `GatewayPlayable` con URL y cabeceras.
El reproductor nunca pide el CDN directamente: la URL pasa por `ArchiveCacheProxy`
(`http://127.0.0.1:<puerto>`), que lleva las cabeceras codificadas en la propia URL
y las inyecta al origen; también sirve rangos y soporta Chromecast/DLNA con la misma
URL en la IP de LAN. `MagisExoPlayer` reproduce esa URL local con ExoPlayer, usa
`okhttp/4.12.0` como UA hacia el proxy (el proxy pone el UA real del CDN), carga los
subtítulos como `SubtitleConfiguration` y aplica un `DefaultLoadControl` ajustado
para el CDN lento (30/60 s de búfer, 24 MB, priorizar tiempo sobre tamaño) con dos
rescates de congelación (seek+prepare, luego reconectar la superficie).

`MagisDownloadStrategy` reutiliza el mismo `resolve`, pero en el momento de
descargar, y pasa las cabeceras al descargador con rangos; el reanudado usa el
`episodeId` como clave estable porque la URL cambia en cada resolución.

### 6.2 Vivo

`MagisLive.resolveChannel` devuelve un `LiveSession` con `cflHost`, `authBase`,
`license`, `channel`, `expiresAt`, `playCode` y la lista `cdns` (todos los
candidatos). `LiveController` lo entrega a `LiveHlsProxy`, que:

1. Abre un `ServerSocket` (loopback y LAN) y entrega al reproductor
   `http://127.0.0.1:<puerto>/live.m3u8?t=<token aleatorio de 24 bytes>`.
2. Pide al CDN `http://<cflHost>/live/<playCode>.m3u8` con las cabeceras del
   punto 4.2, firmando `Content-Auth` en cada intento con `start_moment` y `sign2`
   nuevos. Un 401 o un 403 cuentan como rechazo de firma; con dos seguidos pasa al
   siguiente CDN y, si ninguno contesta, avisa `onSessionDead` para que el canal se
   vuelva a resolver.
3. Recibe el `#EXTM3U`: no lo devuelve tal cual. Reescribe cada URI de segmento
   (absoluta, relativa o `//`), y la URI de `#EXT-X-KEY` si existe, a
   `http://<host del cliente>:<puerto>/seg?u=<url codificada>&t=<token>`. Las
   etiquetas `#` restantes pasan sin cambios. Responde con
   `Content-Type: application/vnd.apple.mpegurl`.
4. Para cada segmento, `serveSegment` pide el origen con cabeceras frescas
   (volviendo a firmar), reintenta el mismo CDN si aún no está publicado y, si no,
   prueba los demás CDN sustituyendo la autoridad de la URL. Solo escribe cabecera
   200 cuando ya tiene la conexión; un 404 persistente se convierte en 502 para que
   el reproductor reintente en vez de creer que el canal terminó.

`SegmentSignature` tiene una sola implementación, `LocalSignature`:
`TweakedMd5.signO3(token, ahora)`. Ya no existe respaldo por servidor; el KDoc dice
que un cambio de algoritmo exigiría publicar un APK nuevo.

`MagisEphemeral` no interviene en la red: solo permite que el `ref` de un título
18+ viaje al reproductor con un id `magis:efimero:<contentId>` sin insertar fila
en la biblioteca ni guardar progreso. `MagisExoPlayer` es el reproductor del VOD;
el vivo usa `LiveExoPlayer` sobre la URL del proxy.

---

## 7. Qué queda viejo frente al portal de diciembre de 2026 (perfil 49920)

### 7.1 Cabeceras del portal

El portal de hoy exige en toda petición `X-Request-Trace` (UUID v4 nuevo) y
`X-Client-Meta` (`md5(traceId + "213f24ac-14b7-4c03-a209-383ead1b014f")` en hex
minúscula), y sin ellas responde `portal200001`. kino-light no envía ninguna de
las dos ni conoce esa sal. Esa es la ruptura más directa: afecta a **todas** las
llamadas al portal, incluido `v3/snToken`.

### 7.2 Perfil y descubrimiento

- kino-light usa `apkVer` de cabecera fijo `43404`; el perfil vigente es 49920.
- No consume `ApkConfig` ni `POST /config/get`; el perfil está congelado en el
  blob de credenciales (`appId`, `apkVersion`, hosts) y solo cambia publicando un
  APK nuevo con otro blob. El portal actual publica `apkVer`, `apkVersion`,
  `portalKey`, `portalCode`, sal y hosts por ese endpoint, y la app de Xuper puede
  adoptar un perfil remoto.
- `portalCode` es la constante `masnew`, que **sigue coincidiendo** con el
  vigente. Lo mismo ocurre con `appId` conocido (`com.android.msandroid`) y con el
  esquema `spkgVer` si el blob trae el valor actual.
- La clave 3DES en kino-light es la «llave maestra» fija del blob
  (`iptv3desKey`); el perfil actual trae `portalKey` y una sal para derivarla
  (`derive_key(sal)`). Si el portal rota la clave o la deriva por perfil, el blob
  tendría que actualizarse; el código de cifrado (3DES-ECB + hex/base64) sí es el
  mismo esquema.
- Los hosts se leen del blob separados por coma, con failover y host preferido en
  memoria; la lista actual de 10 hosts encaja en ese mecanismo sin tocar código,
  siempre que el blob la incluya.

### 7.3 SLB y vivo

- kino-light llama `v14/getSlbInfo`; el portal documentado usa `v15/getSlbInfo`.
  La forma del cuerpo (`hasPay`, `userIdentity`, `type=merge`, `liveCodeList`,
  `pipFlag`, etc.) es la misma familia; basta cambiar la ruta si el portal actual
  no responde `v14`, y probablemente la respuesta conserve `cdn_list`,
  `main_addr`, `url_list`, `sign_type=cfl` e `invalidTime` (kino ya tolera
  ausencia de `invalidTime`).
- El vivo de kino manda `Content-Auth` firmado con `TweakedMd5` y la sal
  `salt3333=4`; el portal adjunto documenta que el `#EXTM3U` sigue pidiendo
  `Ranger/4.9.4-17294ac0`, `App`, `App-Version`, `Content-Auth` y
  `Content-License`, lo que sugiere que la firma `sign_o3` sigue viva. El
  `App-Version` del proxy de vivo está fijo en `49902`, más cerca del perfil actual
  que el 43404 del portal, pero el portal sigue exigiendo 49920 en sus propias
  cabeceras.
- El VOD no firma nada localmente: depende de que `getSlbInfo` devuelva el
  `Content-Auth` correcto.

### 7.4 Qué seguiría sirviendo tal cual

- `MagisCrypto`: el esquema 3DES-ECB/PKCS5 y `hex(base64(...))` coincide con el
  documentado; solo cambia la fuente de la clave (hoy `portalKey` derivada de sal).
- El armado de cuerpos y el `deviceDict` de 15 campos, o al menos su estructura,
  mientras el portal acepte esos campos; el `sn` y el flujo anónimo
  `v3/snToken` → `v8/active` → `v8/login` son los mismos endpoints.
- La encapsulación en `MagisResult`, el ritmo de 400 ms, el failover de host, la
  reautenticación ante cualquier `PortalError`, la caché de SLB con TTL acotado,
  el catálogo (`v3/searchByName`, `v4/getItemData`, `getNextColumns`,
  `v6/getLiveData` con paginación), la resolución VOD (`v10/startPlayVOD`) y el
  vivo (`v4/startPlayLive`).
- Toda la capa de reproducción: proxies locales, reescritura de `#EXTM3U`,
  reintentos de segmento, `MagisDownloadStrategy`, `MagisEphemeral`, los
  reproductores y la UI.
- `TweakedMd5` como algoritmo de `sign2`. Es el componente más difícil de
  reconstruir y el que menos depende del perfil.

### 7.5 Qué habría que cambiar para el perfil 49920

1. Añadir `X-Request-Trace` (UUID v4 único por petición) y `X-Client-Meta`
   (`md5(traceId + sal)` con la sal `213f24ac-14b7-4c03-a209-383ead1b014f`) en
   `MagisPortalClient.call()`, para todas las rutas.
2. Cambiar `apkVer` de `"43404"` a `49920` (o al valor del perfil remoto) y
   alinear `apkVersion`/`sysVersion`/`spkgVer` del cuerpo y la cabecera.
3. Consumir `POST /api/portalCore/config/get` con
   `{"moduleName":"ApkConfig","groupName":<appId>}` para descubrir `portalKey`,
   `portalCode`, hosts y versión, o al menos inyectar esos valores desde el
   perfil remoto en vez del blob.
4. Derivar la clave con la sal del perfil (`derive_key`) en lugar de usar la
   llave fija del blob, y admitir rotación de clave/hosts sin recompilar.
5. Cambiar `v14/getSlbInfo` por `v15/getSlbInfo` (o probar ambos por prefijo).
6. Ajustar `App-Version` del vivo (`49902` fijo hoy) al perfil vigente y revisar
   si el CDN sigue aceptando el mismo `Content-Auth`/`sign_o3`.
7. Mantener el manejo de `portal200001` como error de cabecera, no como error de
   sesión, para no gastar reautenticaciones o dispositivos nuevos en vano.

El resto del código (sesión, catálogo, resolución, proxies, firma local) no
necesita reingeniería: la mayor parte del valor de la reconstrucción de kino-light
está en esas capas.

---

## 8. Tabla comparativa: kino-light (build 43404) frente al portal actual (49920)

| Aspecto | kino-light (commit `3f7c166`) | Portal actual (perfil 49920) | Impacto |
|---|---|---|---|
| `config/get` / `ApkConfig` | No lo llama; perfil en blob `credentials.enc` | Paso 1 de la cadena: `POST /api/portalCore/config/get` | Falta descubrimiento y rotación de perfil |
| `X-Request-Trace` | Ausente | Obligatoria, UUID v4 nuevo por petición | Rompe toda llamada (`portal200001`) |
| `X-Client-Meta` | Ausente | Obligatoria, `md5(traceId + sal)` | Rompe toda llamada (`portal200001`) |
| `apkVer` (cabecera) | `43404` fijo | `49920` | Rechazo o perfil viejo |
| `apkVersion` (cuerpo) | Del blob de credenciales | `49920` | Según blob |
| `appId` | Del blob (conocido `com.android.msandroid`) | `com.android.msandroid` | Coincide |
| `portalCode` | Constante `masnew` | `masnew` | Coincide |
| Clave de cifrado | `iptv3desKey` fija de 24 bytes (hex) del blob | `portalKey` derivada de sal (`derive_key`) | Cambiar fuente; esquema igual |
| Cifrado del cuerpo | 3DES-EDE/ECB/PKCS5, `hex(base64(...))` | 3DES-ECB-PKCS5, `hex(ascii(base64-sun(...)))` | Mismo esquema |
| Sal de cabeceras | No existe | `213f24ac-14b7-4c03-a209-383ead1b014f` | Añadir |
| Fuente de hosts | Blob, separados por coma, failover + preferido | 10 hosts listados en config | Compatible si el blob los trae |
| Registro | `v3/snToken` → `v8/active` → `v2/sendEmailVerifyCode` → `v2/validateVerifyCode` → `v2/bindEmail` → `v8/login` | `v3/snToken` | Misma base |
| Sesión | `v8/active` + `v8/login`; reautentica ante cualquier `PortalError` | `v8/active` | Compatible |
| SLB | `v14/getSlbInfo` (cacheado VOD, sin caché vivo) | `v15/getSlbInfo` | Cambiar ruta |
| Catálogo | `v3/searchByName`, `v4/getItemData`, `getNextColumns`, `v6/getLiveData` paginado | `v6/getLiveData` (500 o más canales) | Coincide |
| VOD | `v10/startPlayVOD` + CDN `vod` `cfl/free` | Stream con cabeceras CDN | Coincide |
| Vivo | `v4/startPlayLive` + SLB por canal + CDN `live` `cfl` | `getSlbInfo` + stream `#EXTM3U` | Compatible |
| Cabeceras de stream | VOD: `Content-Auth`, `Content-License`, `User-Agent`, `App`, `App-Version`; vivo añade `X-Buffer: 0` | `Ranger/4.9.4-17294ac0`, `App`, `App-Version`, `Content-Auth`, `Content-License` | Coincide en lo esencial |
| Firma de segmento | `TweakedMd5.signO3` local (`start_moment` + `sign2`) | `sign_o3` en `Content-Auth` | Sigue siendo válida si el CDN no cambió |
| `App-Version` del vivo | Fijo `49902` en `LiveHlsProxy` | `49920` | Actualizar |
| `#EXTM3U` | Proxy local reescribe segmentos y `EXT-X-KEY` a `127.0.0.1`/LAN | Servido con las cabeceras anteriores | Comportamiento válido |

---

## 9. Conclusiones

1. **La reconstrucción de kino-light es un puerto de un protocolo ya capturado**, no
   un descubrimiento improvisado: casi todas las constantes y flujos vienen del
   decompilado de la app original y de la implementación previa en Python, y el
   código Kotlin conserva esas referencias.
2. **La cadena real de kino-light es `snToken` → `active`/`login` → `startPlayVOD`/`startPlayLive` → `getSlbInfo` → CDN**, con el cifrado 3DES-ECB y el campo `data` cifrado en ambos sentidos; el punto débil frente al portal de hoy es que no existe firma de cabeceras ni `config/get`.
3. **`TweakedMd5` es el aporte criptográfico propio**: un MD5 con la ronda 1 permutada y cuatro constantes cambiadas que firma cada petición al CDN del vivo; se calcula en el aparato y ya no depende de ningún servidor.
4. **Lo que rompe hoy es el perfil y las cabeceras nuevas**: sin `X-Request-Trace`, `X-Client-Meta`, `apkVer=49920`, `v15/getSlbInfo` y la clave derivada del perfil, el portal respondería `portal200001` o rechazaría llamadas; esas son las modificaciones mínimas necesarias.
5. **Lo que sirve tal cual es la mayor parte de la arquitectura**: transporte con failover y ritmo, sesión/reactivación, catálogo paginado, resolución VOD y vivo, proxies locales y reescritura de `#EXTM3U`; la reconstrucción de kino-light marca el camino funcional, y actualizar el perfil exigiría cambios localizados, no rehacer el cliente.
