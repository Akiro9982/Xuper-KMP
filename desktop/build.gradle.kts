import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val versionProps = Properties().apply {
    val archivo = rootProject.file("version.properties")
    if (archivo.exists()) archivo.inputStream().use { load(it) }
}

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

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")

    // Red (portal, imágenes) + DNS resiliente
    implementation("com.squareup.okhttp3:okhttp:5.2.1")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")

    // HWND para embeber mpv
    implementation("net.java.dev.jna:jna-platform:5.17.0")

    // Pruebas de la lógica de pantalla completa (sin ventana real)
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
}

/** Prueba aislada del reproductor mpv (ventana + stream real + seek). */
tasks.register<JavaExec>("runMpvTest") {
    group = "verification"
    description = "Reproduce un stream VOD real en mpv embebido y verifica decodificación"
    mainClass.set("com.xuperclean.desktop.TestMpvKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

tasks.register<JavaExec>("printVodUrl") {
    group = "verification"
    description = "Imprime una URL VOD válida para pruebas manuales de mpv"
    mainClass.set("com.xuperclean.desktop.tools.PrintUrlKt")
    classpath = sourceSets["main"].runtimeClasspath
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
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["main"].runtimeClasspath.asPath)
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
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["main"].runtimeClasspath.asPath)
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
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("xuper.probe.classpath", sourceSets["main"].runtimeClasspath.asPath)
    args("--update")
    providers.gradleProperty("realMsi").orNull?.let { args("--real=$it") }
}

tasks.register<JavaExec>("liveInfo") {
    group = "verification"
    description = "Muestra los campos disponibles en el catálogo de TV en vivo"
    mainClass.set("com.xuperclean.desktop.tools.LiveInfoKt")
    classpath = sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("diagnose") {
    group = "verification"
    description = "Diagnóstico del portal: columnas, CDNs de directo y variantes VOD"
    mainClass.set("com.xuperclean.desktop.tools.DiagnoseKt")
    classpath = sourceSets["main"].runtimeClasspath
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
