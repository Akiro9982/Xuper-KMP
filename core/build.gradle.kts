plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    // La UI común (UiState, PosterImage) vive en sharedJvmMain y se compila con Compose.
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

android {
    namespace = "com.xuperclean.core"
    compileSdk = 37

    defaultConfig {
        minSdk = 23
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    // Android y Desktop (Compose) consumen este módulo; ambos son JVM.
    jvm()
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }
    // El target jvm() y androidTarget comparten la misma fuente (jvmMain/commonMain).

    sourceSets {
        // Fuente intermedia compartida por el target JVM (desktop) y el de Android:
        // red (OkHttp va siempre en JVM) y repositorio. Los targets jvm() y
        // androidTarget() NO comparten jvmMain en este proyecto (cada uno tiene sus
        // propios actuals), así que el código común va aquí y ambos dependen de él.
        val sharedJvmMain = create("sharedJvmMain") {
            dependsOn(commonMain.get())
            dependencies {
                // 4.12.0: la versión que ya resuelven las apps Android vía media3/Coil;
                // desktop declara 5.2.1 directa y la suya gana en la resolución.
                api(libs.okhttp.android)
                implementation(libs.compose.ui)
                implementation(libs.compose.foundation)
                // material3 de CMP va desfasado del resto de Compose (1.9.0 es la
                // versión que ya usa desktop vía el plugin de Compose).
                implementation(libs.compose.material3.cmp)
                implementation(libs.coil.compose)
            }
        }
        getByName("jvmMain").dependsOn(sharedJvmMain)
        getByName("androidMain").dependsOn(sharedJvmMain)
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            // FileProvider para entregar el APK al instalador del sistema.
            implementation(libs.androidx.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    // Tests contra el portal real (red): source set aparte para que la suite por
    // defecto (:core:jvmTest y CI) pase sin red. Se corren con :core:liveJvmTest.
    val jvmTarget = targets.getByName("jvm")
    val testCompilation = jvmTarget.compilations.getByName("test")
    val liveCompilation = jvmTarget.compilations.create("liveTest") {
        associateWith(testCompilation)
        defaultSourceSet {
            // El source set por defecto de esta compilación apuntaría a
            // src/jvmLiveTest; los tests live viven en src/liveTest.
            // associateWith(testCompilation) ya aporta las clases y el classpath
            // de jvmTest; no se puede (ni hace falta) declarar dependsOn del
            // source set por defecto: Kotlin lo rechaza con «Invalid Dependency
            // on Default Compilation Source Set».
            kotlin.srcDir("src/liveTest/kotlin")
        }
    }
    tasks.register<Test>("liveJvmTest") {
        group = "verification"
        description = "Tests contra el portal real (requieren red)"
        testClassesDirs = liveCompilation.output.classesDirs
        // Mismo classpath que jvmTest (incluye el launcher de JUnit Platform) + las clases live.
        classpath = tasks.named<Test>("jvmTest").get().classpath +
            files(liveCompilation.output.classesDirs)
        useJUnit() // kotlin-test en JVM usa JUnit 4 en este proyecto
    }
}
