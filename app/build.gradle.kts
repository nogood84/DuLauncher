plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.sl6.launcher"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.sl6.launcher"
        // Same as OverDrive: minSdk 28, targetSdk 25 (install-time grant of the BYDAUTO_* permissions).
        minSdk = 28
        @Suppress("ExpiredTargetSdkVersion")
        targetSdk = 25
        // CI (GitHub Actions) sets SL6_BUILD to its run number, so every release installs over the last one.
        val build = (System.getenv("SL6_BUILD") ?: "0").toInt()
        versionCode = 100 + build
        versionName = "1.1.$build"
    }

    // Release key from the environment (CI secrets). Without it, release builds fall back to the debug key.
    val ks = System.getenv("SL6_KEYSTORE")
    signingConfigs {
        if (ks != null && file(ks).isFile) create("release") {
            storeFile = file(ks)
            storePassword = System.getenv("SL6_STORE_PASSWORD")
            keyAlias = System.getenv("SL6_KEY_ALIAS")
            keyPassword = System.getenv("SL6_KEY_PASSWORD")
        }
    }

    buildFeatures { aidl = true; buildConfig = true }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
        disable += "ExpiredTargetSdkVersion"
    }
    androidResources { noCompress += "glb" }
    packaging { resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/versions/**") } }
}

// ── BYD Auto compile-only stubs, from OverDrive (MIT), not bundled into the APK ──
val bydautoStubsClasses = layout.buildDirectory.dir("bydauto-stubs/classes")
val compileBydautoStubs = tasks.register<JavaCompile>("compileBydautoStubs") {
    source(fileTree(rootProject.file("stubs-bydauto")) { include("android/**/*.java") })
    classpath = files(android.bootClasspath)
    options.release.set(17)
    destinationDirectory.set(bydautoStubsClasses)
}
val bydautoStubsJar = tasks.register<Jar>("bydautoStubsJar") {
    dependsOn(compileBydautoStubs)
    from(bydautoStubsClasses)
    archiveFileName.set("bydauto-stubs.jar")
    destinationDirectory.set(layout.buildDirectory.dir("bydauto-stubs"))
}

dependencies {
    compileOnly(files(bydautoStubsJar.map { it.archiveFile }))
    implementation(project(":glasskit"))
    implementation(project(":launcher-contracts"))
    implementation(libs.androidx.core.ktx)
    // Local ADB client (localhost:5555) for shell-level cluster commands; same library OverDrive and DashCast use.
    implementation("dev.mobile:dadb:2.0.0")
}
