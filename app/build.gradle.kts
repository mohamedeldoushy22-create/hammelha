import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.eldoushy.tanzeel"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.eldoushy.tanzeel"
        minSdk = 24
        targetSdk = 34
        versionCode = 35
        versionName = "3.24"
        ndk {
            // الموبايلات بتاعة المستخدمين ARM، فمش محتاجين نسخ المحاكي
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // التوقيع بيشتغل بس لو فيه keystore.properties جانبه (ومش منشور في الريبو).
    // من غير الملف ده المشروع بيتبني عادي، والـ APK بيطلع غير موقّع.
    val hasKeystore = ksProps.getProperty("storePassword", "").isNotEmpty()

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = rootProject.file(ksProps.getProperty("storeFile", "keystore/release.jks"))
                storePassword = ksProps.getProperty("storePassword", "")
                keyAlias = ksProps.getProperty("keyAlias", "")
                keyPassword = ksProps.getProperty("keyPassword", "")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasKeystore) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        // مكتبة python جوه المكتبة بتحتاج الـ so يتفك على الجهاز
        jniLibs { useLegacyPackaging = true }
        resources.excludes += setOf(
            "META-INF/*.kotlin_module",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
            "META-INF/INDEX.LIST"
        )
    }

    sourceSets["main"].java.srcDirs("src/main/kotlin")
}

dependencies {
    implementation("androidx.core:core:1.12.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.17.4")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.17.4")
}
