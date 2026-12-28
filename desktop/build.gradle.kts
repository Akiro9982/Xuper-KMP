import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val versionProps = Properties().apply {
    val archivo = rootProject.file("version.properties")
    if (archivo.exists()) archivo.inputStream().use { load(it) }
}

// Credenciales TMDB embebidas en el build (títulos/sinopsis en español).
// El archivo `tmdb.properties` de la raíz está en .gitignore (solo la máquina que
// compila lo tiene); el workflow de release las pasa con -PtmdbApiKey/-PtmdbAccessToken
// desde los secretos del repositorio. Sin ninguna: el enriquecimiento queda apagado
// y la app usa los datos del portal.
val tmdbProps = Properties().apply {
    val archivo = rootProject.file("tmdb.properties")
    if (archivo.exists()) archivo.inputStream().use { load(it) }
}
val tmdbApiKey = (providers.gradleProperty("tmdbApiKey").orNull ?: "")
    .ifBlank { tmdbProps.getProperty("tmdbApiKey") ?: "" }
val tmdbAccessToken = (providers.gradleProperty("tmdbAccessToken").orNull ?: "")
    .ifBlank { tmdbProps.getProperty("tmdbAccessToken") ?: "" }
val tmdbLanguage = (providers.gradleProperty("tmdbLanguage").orNull ?: "")
    .ifBlank { tmdbProps.getProperty("tmdbLanguage") ?: "es-MX" }

/** Directorio de recursos generados (credenciales TMDB embebidas). */
val tmdbRecursosDir = layout.buildDirectory.dir("generated/resources")

/** Genera `tmdb_credentials.properties` dentro de los resources del empaquetado. */
val generarTmdbRecursos = tasks.register<DefaultTask>("generarTmdbRecursos") {
    // Entradas reales: si cambian las credenciales (-P o tmdb.properties), se regenera.
    inputs.property("tmdbApiKey", tmdbApiKey)
    inputs.property("tmdbAccessToken", tmdbAccessToken)
    inputs.property("tmdbLanguage", tmdbLanguage)
    outputs.file(tmdbRecursosDir.map { it.file("tmdb_credentials.properties") })
    doLast {
        val dir = tmdbRecursosDir.get().asFile
        dir.mkdirs()
        dir.resolve("tmdb_credentials.properties").writeText(
            "tmdb.apiKey=$tmdbApiKey\ntmdb.accessToken=$tmdbAccessToken\ntmdb.language=$tmdbLanguage\n",
        )
    }
}

// El recurso viaja con el app-image/MSI (va en el runtimeClasspath de main).
sourceSets["main"].resources.srcDir(tmdbRecursosDir)
tasks.named("processResources") { dependsOn(generarTmdbRecursos) }

/** Versión de la app; el workflow puede inyectarla con -PappVersionName. */
val appVersionName = (project.findProperty("appVersionName") as String?)
    ?: versionProps.getProperty("app.versionName")
    ?: "0.0.0"
/** jpackage exige una versión numérica de hasta tres componentes. */
val jpackageVersion = appVersionName.substringBefore('-')

// Overrides solo para auditorías: permiten generar un MSI desechable
// (por ejemplo XuperUpdateAudit) sin tocar la instalación real.
val auditPackageName = providers.gradleProperty("desktopPackageName").orNull
val auditPackageVersion = providers.gradleProperty("desktopPackageVersion").orNull
val auditShortcut = providers.gradleProperty("desktopShortcut").orNull?.toBoolean()
val auditMenuGroup = providers.gradleProperty("desktopMenuGroup").orNull

// UUID fijo del MSI real: las versiones futuras se actualizan sobre la misma
// instalación por usuario (misma carpeta %LOCALAPPDATA%\Xuper). Los MSI de auditoría
// no lo comparten para no tocar la instalación real.
val xuperUpgradeUuid = "8f3c1d7a-4b62-4e9a-9c5d-2f6a1b8e7c30"


kotlin {
    // JDK del host: JBR 25. Java y Kotlin alineados (Kotlin 2.4 soporta target 25 en JVM).
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
    }
}

java {
    val javaVersion = JavaVersion.toVersion(25)
    sourceCompatibility = javaVersion
    targetCompatibility = javaVersion
}

dependencies {
    implementation(project(":core"))

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation(libs.kotlinx.coroutines.swing)

    // Red (portal, imágenes) + DNS resiliente
    implementation(libs.okhttp.desktop)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // HWND para embeber mpv
    implementation(libs.jna.platform)

    // Pruebas de la lógica de pantalla completa (sin ventana real)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit4)
}

tasks.test {
    useJUnit()
}

// Herramientas de diagnóstico/sonda (DesktopProbeLauncher, TestMpv, Diagnose...):
// compilan contra main pero NO viajan en el artefacto empaquetado (jpackage).
// Directorio: src/tools/kotlin. Las tareas JavaExec de abajo usan su runtimeClasspath.
val toolsSourceSet = sourceSets.create("tools") {
    compileClasspath += sourceSets["main"].output
    compileClasspath += sourceSets["main"].compileClasspath
    runtimeClasspath += output
    runtimeClasspath += sourceSets["main"].runtimeClasspath
}

kotlin {
    sourceSets {
        named("tools") {
            kotlin.srcDir("src/tools/kotlin")
        }
    }
}

// Las sondas usan miembros `internal` de main (traza, scripts del instalador...):
// -Xfriend-paths los ve como del mismo módulo sin hacerlos públicos.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileToolsKotlin") {
    compilerOptions.freeCompilerArgs.add(
        "-Xfriend-paths=${sourceSets["main"].output.classesDirs.files.joinToString(",") { it.absolutePath }}",
    )
}

/** Prueba aislada del reproductor mpv (ventana + stream real + seek). */
tasks.register<JavaExec>("runMpvTest") {
    group = "verification"
    description = "Reproduce un stream VOD real en mpv embebido y verifica decodificación"
    mainClass.set("com.xuperclean.desktop.TestMpvKt")
    classpath = sourceSets["tools"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

tasks.register<JavaExec>("printVodUrl") {
    group = "verification"
    description = "Imprime una URL VOD válida para pruebas manuales de mpv"
    mainClass.set("com.xuperclean.desktop.tools.PrintUrlKt")
    classpath = sourceSets["tools"].runtimeClasspath
}

/**
 * Prueba de pantalla completa en segundo plano: crea un escritorio de Windows
 * oculto y ejecuta allí una ventana Compose real con la superficie de vídeo. No
 * aparece nada en pantalla ni se roba el foco.
 *
 * `-Plegacy` reproduce el comportamiento antiguo para comprobar que la prueba
 * detecta el fallo corregido.
 */
tasks.register<JavaExec>("fullscreenProbe") {
    group = "verification"
    description = "Comprueba la pantalla completa del reproductor en un escritorio oculto"
    mainClass.set("com.xuperclean.desktop.tools.DesktopProbeLauncherKt")
    classpath = sourceSets["tools"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["tools"].runtimeClasspath.asPath)
    if (providers.gradleProperty("legacy").isPresent) args("--legacy")
}

/**
 * Prueba de punta a punta del reproductor real (requiere red): abre un canal del
 * portal con el `PlayerScreen` de verdad y comprueba entrar/salir de pantalla
 * completa con F11, maximizar, cerrar el reproductor y repetir el ciclo. Todo en un
 * escritorio oculto.
 */
tasks.register<JavaExec>("playerProbe") {
    group = "verification"
    description = "Reproduce un canal real y comprueba la pantalla completa en un escritorio oculto"
    mainClass.set("com.xuperclean.desktop.tools.DesktopProbeLauncherKt")
    classpath = sourceSets["tools"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["tools"].runtimeClasspath.asPath)
    args("--player")
}

/**
 * Auditoría del actualizador: lanza el script real (con msiexec simulado) en un
 * escritorio oculto y comprueba lanzamiento, espera al PID, instalación, reintento,
 * reapertura y autoborrado.
 */
tasks.register<JavaExec>("updateProbe") {
    group = "verification"
    description = "Audita el instalador de actualizaciones de escritorio en un escritorio oculto"
    mainClass.set("com.xuperclean.desktop.tools.DesktopProbeLauncherKt")
    classpath = sourceSets["tools"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["tools"].runtimeClasspath.asPath)
    args("--update")
    providers.gradleProperty("realMsi").orNull?.let { args("--real=$it") }
}

/**
 * Sonda de enriquecimiento TMDB y portadas en el escritorio oculto: valida con
 * red real las credenciales embebidas, títulos/sinopsis/episodios, que el póster
 * de TMDB va primero y que `PosterImage` se compone sin mostrar ventanas.
 */
tasks.register<JavaExec>("tmdbProbe") {
    group = "verification"
    description = "Valida TMDB y portadas en la app de escritorio dentro de un escritorio oculto"
    mainClass.set("com.xuperclean.desktop.tools.DesktopProbeLauncherKt")
    classpath = sourceSets["tools"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["tools"].runtimeClasspath.asPath)
    args("--tmdb")
}

/**
 * Captura visual de la app de escritorio en un escritorio oculto (sin mostrar
 * ventana ni robar foco): guarda el inicio en un PNG para auditar la interfaz.
 */
tasks.register<JavaExec>("uiShot") {
    group = "verification"
    description = "Captura la interfaz de escritorio en un escritorio oculto"
    mainClass.set("com.xuperclean.desktop.tools.DesktopProbeLauncherKt")
    classpath = sourceSets["tools"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["tools"].runtimeClasspath.asPath)
    val shotOut = providers.gradleProperty("shotOut").orNull
    val shotWait = providers.gradleProperty("shotWait").orNull
    val shotScreen = providers.gradleProperty("shotScreen").orNull
    val shotFind = providers.gradleProperty("shotFind").orNull
    val shotSeason = providers.gradleProperty("shotSeason").orNull
    args("--shot")
    if (shotOut != null) args("--out=$shotOut")
    if (shotWait != null) args("--wait=$shotWait")
    if (shotScreen != null) args("--screen=$shotScreen")
    if (shotFind != null) args("--find=$shotFind")
    if (shotSeason != null) args("--season=$shotSeason")
}

tasks.register<JavaExec>("liveInfo") {
    group = "verification"
    description = "Muestra los campos disponibles en el catálogo de TV en vivo"
    mainClass.set("com.xuperclean.desktop.tools.LiveInfoKt")
    classpath = sourceSets["tools"].runtimeClasspath
}

tasks.register<JavaExec>("diagnose") {
    group = "verification"
    description = "Diagnóstico del portal: columnas, CDNs de directo y variantes VOD"
    mainClass.set("com.xuperclean.desktop.tools.DiagnoseKt")
    classpath = sourceSets["tools"].runtimeClasspath
}

compose.desktop {
    application {
        mainClass = "com.xuperclean.desktop.MainKt"

        // El JBR de Android Studio no incluye jpackage: para empaquetar se indica
        // un JDK completo con -PpackagingJdk="C:\ruta\jdk".
        (providers.gradleProperty("packagingJdk").orNull
            ?: System.getenv("PACKAGING_JDK"))?.let { javaHome = it }

        // JNA accede a APIs nativas (HWND): evitar warnings y bloqueo futuro en JVM 25+
        jvmArgs += listOf("--enable-native-access=ALL-UNNAMED", "-Dxuper.version=$appVersionName")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = auditPackageName ?: "Xuper"
            packageVersion = auditPackageVersion ?: jpackageVersion
            description = "Xuper — cliente limpio de TV y VOD"
            vendor = "XuperClean"

            // mpv viaja con la app: resources/windows/mpv/mpv.exe
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

            windows {
                if (auditPackageName == null) upgradeUuid = xuperUpgradeUuid
                iconFile.set(project.file("icons/xuper.ico"))
                menuGroup = auditMenuGroup ?: "Xuper"
                shortcut = auditShortcut ?: true
                // Sin selector: jpackage instala en %LOCALAPPDATA%\Xuper sin admin.
                dirChooser = false
                perUserInstall = true
            }
        }
    }
}
