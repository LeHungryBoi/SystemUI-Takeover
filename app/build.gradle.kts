plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.wide.takeover"
    compileSdk = 36

    buildFeatures {
        buildConfig = true
        aidl = true
        compose = true
    }

    defaultConfig {
        val ciVersionPatch = (project.findProperty("appVersionPatch") as? String)
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it >= 0 }
        applicationId = "com.wide.takeover"
        minSdk = 35
        targetSdk = 36
        versionCode = (ciVersionPatch ?: 0).coerceAtLeast(1)
        versionName = "1.0.${ciVersionPatch ?: 0}"
        buildConfigField(
            "String",
            "PREMIUM_API_URLS",
            "\"https://activation-server-production-29da.up.railway.app\"",
        )
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// debug.keystore is gitignored. Create the same debug key CI generates so
// validateSigningDebug does not fail on a fresh checkout.
val ensureDebugKeystore = tasks.register<Exec>("ensureDebugKeystore") {
    group = "build"
    description = "Create repo-root debug.keystore when it is missing."
    val keystore = file("${rootDir}/debug.keystore")
    onlyIf { !keystore.exists() }
    val exe = if (System.getProperty("os.name").lowercase().contains("win")) "keytool.exe" else "keytool"
    val javaHome = File(System.getProperty("java.home"))
    val keytool = listOf(File(javaHome, "bin/$exe"), File(javaHome.parentFile, "bin/$exe"))
        .firstOrNull { it.isFile }
    commandLine(
        keytool?.absolutePath ?: exe,
        "-genkeypair",
        "-keystore", keystore.absolutePath,
        "-storepass", "android",
        "-alias", "androiddebugkey",
        "-keypass", "android",
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "10000",
        "-dname", "CN=Android Debug,O=Android,C=US",
    )
}

tasks.configureEach {
    if (name == "validateSigningDebug" || name == "packageDebug" || name == "signDebug") {
        dependsOn(ensureDebugKeystore)
    }
}

dependencies {
    implementation(project(":wallpaper-engine"))
    compileOnly("de.robv.android.xposed:api:82")
    implementation("com.github.topjohnwu.libsu:core:6.0.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
