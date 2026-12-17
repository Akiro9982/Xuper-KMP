import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val versionProps = Properties().apply {
    val archivo = rootProject.file("version.properties")
    if (archivo.exists()) archivo.inputStream().use { load(it) }
}

// Credenciales TMDB embebidas en el build (títulos/sinopsis en español).
// `tmdb.properties` de la raíz está en .gitignore (solo la máquina que compila la tiene);
// el workflow de release las pasa con -PtmdbApiKey/-PtmdbAccessToken desde secretos del
// repositorio. Sin ninguna: el enriquecimiento queda apagado y se usan datos del portal.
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

/** Versión inyectable por el workflow: -PappVersionName=0.2.0. */
val appVersionName = (project.findProperty("appVersionName") as String?)
    ?: versionProps.getProperty("app.versionName")
    ?: "0.0.0"

/** Misma fórmula que com.xuperclean.core.update.AppVersion.versionCode. */
val appVersionCode = (project.findProperty("appVersionCode") as String?)?.toInt()
    ?: run {
        val m = Regex("""^(\d+)\.(\d+)\.(\d+)$""").matchEntire(appVersionName)
        requireNotNull(m) { "version.properties: app.versionName inválido: $appVersionName" }
        m.groupValues[1].toInt() * 1_000_000 + m.groupValues[2].toInt() * 1_000 + m.groupValues[3].toInt()
    }


android {
    namespace = "com.xuperclean.tv"
    compileSdk = 37

    // Firma de release: keystore.properties + xuper-release.jks (ambos ignorados por Git).
    // Sin ellos se usa la firma de depuración para que assembleRelease siga produciendo
    // una APK instalable en pruebas.
    val signingProps = Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    val hasReleaseSigning = signingProps.getProperty("storeFile") != null &&
        rootProject.file(signingProps.getProperty("storeFile")).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    defaultConfig {
        applicationId = "com.xuperclean.tv"
        minSdk = 23
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Credenciales TMDB embebidas: la app enriquece títulos/sinopsis/pósters en
        // español sin configuración del usuario (tmdb.properties o -P del workflow).
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbApiKey\"")
        buildConfigField("String", "TMDB_ACCESS_TOKEN", "\"$tmdbAccessToken\"")
        buildConfigField("String", "TMDB_LANGUAGE", "\"$tmdbLanguage\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)

    // Compose para TV (Surface enfocable, TvLazyRow, NavigationRail de TV, Carousel)
    implementation(libs.androidx.tv.material)

    // Iconos (R8 los recorta en release)
    implementation("androidx.compose.material:material-icons-extended")

    // Reproducción: Media3/ExoPlayer (HLS para el live, progresivo para VOD)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)

    // Tests de UI de foco/estado (Fase 2): sin red, solo lo componible en frío.
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Imágenes con caché de disco/memoria (Coil 3, KMP)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
