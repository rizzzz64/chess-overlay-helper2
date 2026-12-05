plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.chessoverlay.helper"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.chessoverlay.helper"
        minSdk = 29
        targetSdk = 34
        versionCode = 2
        versionName = "1.0.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("com.github.bhlangonijr:chesslib:1.3.4")
}

val stockfishLibraries = layout.buildDirectory.dir("generated/stockfish/jniLibs")
val packageStockfish by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/package-stockfish.sh")
    inputs.file(script)
    outputs.dir(stockfishLibraries)
    commandLine(
        "bash",
        script.absolutePath,
        stockfishLibraries.get().asFile.absolutePath,
        gradle.gradleUserHomeDir.resolve("chess-overlay-stockfish").absolutePath
    )
}

android {
    sourceSets.getByName("main").jniLibs.srcDir(stockfishLibraries)
    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libstockfish.so"
        }
    }
}

tasks.named("preBuild") {
    dependsOn(packageStockfish)
}
