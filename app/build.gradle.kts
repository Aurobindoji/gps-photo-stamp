plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.gpsphotostamp.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.gpsphotostamp.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 15
        versionName = "2.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        localeFilters += listOf("en", "hi")
    }

    buildTypes {
        debug {
            // Installs beside the real app instead of clashing with its signature
            applicationIdSuffix = ".debug"
        }
        release {
            // Left unsigned on purpose; "gradlew signRelease" signs it with the real keys (gradle/signing.gradle.kts)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    packaging {
        resources.excludes += listOf("META-INF/**", "kotlin/**", "DebugProbesKt.bin", "**/*.kotlin_builtins")
    }

    // A list of libraries only the Play Store can read; this app is published on GitHub
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.coroutines.android)
    implementation(libs.exifinterface)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.metadata.extractor)
    testImplementation(libs.coroutines.test)

    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.ext.junit)
}

apply(from = rootProject.file("gradle/signing.gradle.kts"))
