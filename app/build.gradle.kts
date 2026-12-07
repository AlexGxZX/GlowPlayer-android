plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    // Проверка lint при релизе держит файлы в build и мешает Clean Project на Windows.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    namespace = "com.glow.player"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.glow.player"
        minSdk = 26
        targetSdk = 35
        versionCode = 52
        versionName = "1.13.0"
    }

    // Ключ подписи выпусков: только из переменных окружения (GitHub Actions берёт их из секретов).
    // Без них release подписывается debug-ключом — локальная сборка в Android Studio работает как раньше.
    val releaseKey = System.getenv("GLOW_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = releaseKey
            storePassword = System.getenv("GLOW_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("GLOW_KEY_ALIAS")
            keyPassword = System.getenv("GLOW_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // R8 сжимает и оптимизирует код — Compose в release-сборке заметно плавнее, чем в debug.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseKey != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            // jaudiotagger и другие библиотеки кладут одинаковые лицензии в META-INF.
            excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    // Устанавливает готовые профили Compose при установке — первая прокрутка без подтормаживаний.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Воспроизведение: ExoPlayer + MediaSession (фон, шторка, наушники, Bluetooth)
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.9.0")

    // Цвет из обложки и настройки
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Виджет на главный экран
    implementation("androidx.glance:glance-appwidget:1.1.1")

    // Настоящее размытие под стеклом (стиль Glass)
    implementation("dev.chrisbanes.haze:haze:1.2.0")

    // Фоновый анализ медиатеки при зарядке
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // Папка с текстами песен (.lrc)
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Запись тегов прямо в файлы.
    implementation("net.jthink:jaudiotagger:3.0.1")
    // Трансляция: Chromecast и список устройств.
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    // FFmpeg-декодеры (сборка Jellyfin): AC3/E-AC3, DTS, TrueHD, ALAC — когда встроенного декодера нет.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")
    // Синхронизация 2.0: сканер QR-кода ПК (работает без интернета и Google-сервисов).
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
}
android {
    applicationVariants.all {
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "Glow.apk"
        }
    }
}