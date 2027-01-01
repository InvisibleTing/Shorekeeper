import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// La versión sale de version.properties (p. ej. 0.1.0 → código 100).
val versionProps = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val appVersion: String = versionProps.getProperty("VERSION").trim()
val appCode: Int = appVersion.split(".").map { it.toInt() }.let { it[0] * 10000 + it[1] * 100 + it[2] }

// Firma: la llave llega por variables de entorno desde los secretos de GitHub.
val keystorePath: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "io.github.invisibleting.shorekeeper"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.invisibleting.shorekeeper"
        minSdk = 29
        targetSdk = 34
        versionCode = appCode
        versionName = appVersion
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEY_STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            // R8: quita el código que no se usa y acelera el resto (reglas en proguard-rules.pro).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystorePath != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    // Un APK por procesador (más ligero) y uno universal.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    // Diccionarios de pronunciación: solo los de las voces que ofrece la app (es, en, pt, fr, it).
    androidResources {
        ignoreAssetsPattern = (listOf("!.svn", "!.git", "!.ds_store", "!*.scc", ".*", "!CVS", "!thumbs.db", "!picasa.ini", "!*~") +
            ("af am an ar as az ba be bg bn bpy bs ca chr cmn cs cv cy da de el eo et eu fa fi ga gd gn grc gu hak haw he hi hr ht hu hy ia id io is ja jbo ka kk kl kn ko kok ku ky la lb lfn lt lv mi mk ml mr ms mt mto my nci ne nl no nog om or pa pap piqd pl py qdb qu quc qya ro ru sd shn si sjn sk sl smj sq sr sv sw ta te th tk tn tr tt ug uk ur uz vi yue").split(" ").map { "!${it}_dict" }).joinToString(":")
    }

    sourceSets["main"].assets.srcDirs("src/main/assets", "../novedades")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    lint { abortOnError = false; checkReleaseBuilds = false; textReport = true }
    packaging {
        resources { excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/org/bouncycastle/pqc/**", "/org/bouncycastle/x509/**") }
        // Las interfaces para C y C++ de sherpa-onnx: la app solo usa la de Java.
        jniLibs { excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so") }
        jniLibs { pickFirsts += listOf("**/libc++_shared.so", "**/libonnxruntime.so") }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.17.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.media:media:1.7.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Voces Piper sin internet: sherpa-onnx (se descarga al compilar, ver plugin-runtime/sherpa.sh) y piper-phonemize.
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1")
    implementation("org.apache.commons:commons-compress:1.26.2")
}
