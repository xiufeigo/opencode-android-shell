plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val requestedAbis =
    (findProperty("nativeapp.abis") as String?)
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.takeIf { it.isNotEmpty() }
        ?: listOf("arm64-v8a", "x86_64")
val buildUniversal =
    (findProperty("nativeapp.universal") as String?)?.toBooleanStrictOrNull() == true
val splitsEnabled = !buildUniversal && requestedAbis.size > 1

val nativeBundle = rootProject.file("_scratch/rune-android/bundle")
val nativeProfile = providers.gradleProperty("nativeapp.profile").getOrElse("release-android")

android {
    namespace = "com.xiufeigo.opencodeshell.nativeapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xiufeigo.opencodeshell"
        minSdk = 26
        targetSdk = 35
        // Official product package id `com.xiufeigo.opencodeshell`; keep upgrades monotonic.
        versionCode = 89
        versionName = "2.0.60"

        if (!splitsEnabled) {
            ndk {
                abiFilters += requestedAbis
            }
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    splits {
        abi {
            isEnable = splitsEnabled
            reset()
            include(*requestedAbis.toTypedArray())
            isUniversalApk = false
        }
    }

    signingConfigs {
        create("sharedDebug") {
            val ksPath =
                System.getenv("DEBUG_KEYSTORE_PATH")
                    ?: "${System.getProperty("user.home")}/.android/debug.keystore"
            storeFile = File(ksPath)
            storePassword = System.getenv("DEBUG_KEYSTORE_PASSWORD") ?: "android"
            keyAlias = System.getenv("DEBUG_KEY_ALIAS") ?: "androiddebugkey"
            keyPassword = System.getenv("DEBUG_KEY_PASSWORD") ?: "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("sharedDebug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("sharedDebug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets.getByName("main").jniLibs.setSrcDirs(listOf(nativeBundle.resolve("jniLibs")))
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/pairing-assets"))
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/rune-sounds"))
}

val stagePairingSharedAssets = tasks.register<Copy>("stagePairingSharedAssets") {
    into(layout.buildDirectory.dir("generated/pairing-assets/pairing"))
    from(rootProject.file("webapp/src/main/assets/www/ui/i18n")) {
        include("*.json")
        into("i18n")
    }
    from(rootProject.file("webapp/src/main/assets/www/ui/icons/icon-192.png")) {
        into("icons")
    }
}

val stageRuneSounds = tasks.register<Sync>("stageRuneSounds") {
    into(layout.buildDirectory.dir("generated/rune-sounds"))
    from(nativeBundle.resolve("sounds")) {
        include("*.wav")
        into("sounds")
    }
}

// Unit tests and IDE sync work on a clean checkout. Verify before merging APK libraries.
val verifyNativeBundle = tasks.register<Exec>("verifyNativeBundle") {
    workingDir(rootProject.projectDir)
    commandLine("node", "scripts/rune-android/build.mjs", "--verify", "--abis", requestedAbis.joinToString(","), "--profile", nativeProfile)
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach {
    dependsOn(verifyNativeBundle)
}

tasks.named("preBuild").configure {
    dependsOn(stagePairingSharedAssets)
    dependsOn(stageRuneSounds)
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    testImplementation("junit:junit:4.13.2")
}
