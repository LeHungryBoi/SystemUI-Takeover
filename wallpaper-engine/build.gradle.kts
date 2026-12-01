plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val wallpaperSourceOutput = layout.buildDirectory.dir("generated/pagedWallpaperSources")
val syncWallpaperSources = tasks.register<Sync>("syncWallpaperSources") {
    from("../vendor/Paged-Wallpaper/app/src/main/java") {
        include(
            "com/example/MainActivity.kt",
            "com/example/darken/**",
            "com/example/data/**",
            "com/example/diagnostics/**",
            "com/example/power/**",
            "com/example/render/**",
            "com/example/transition/**",
            "com/example/ui/LocaleUtils.kt",
            "com/example/ui/LocalizedLabels.kt",
            "com/example/ui/components/**",
            "com/example/ui/screens/**",
            "com/example/ui/theme/**",
            "com/example/util/**",
        )
        exclude(
            "com/example/render/EdgeOverScrollController.kt",
            "com/example/render/Vulkan**",
            "com/example/render/WallpaperRenderCoordinator.kt",
            "com/example/render/WallpaperSceneComposer.kt",
        )
    }
    into(wallpaperSourceOutput)
}

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        val ciVersionPatch = (project.findProperty("appVersionPatch") as? String)
            ?.trim()
            ?.toIntOrNull()
            ?.takeIf { it >= 0 }
        minSdk = 35
        buildConfigField("String", "VERSION_NAME", "\"1.0.${ciVersionPatch ?: 0}\"")
        buildConfigField("int", "VERSION_CODE", "${(ciVersionPatch ?: 0).coerceAtLeast(1)}")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    sourceSets {
        getByName("main") {
            java.srcDir(wallpaperSourceOutput)
            res.srcDir("../vendor/Paged-Wallpaper/app/src/main/res")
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

tasks.named("preBuild").configure {
    dependsOn(syncWallpaperSources)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.graphics.path)
}
