import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val upstreamMeta = JsonSlurper().parse(file("upstream-rune-android.json")) as Map<*, *>
val upstreamVersion = (upstreamMeta["version"] as String).trim()
val commitsAhead = (upstreamMeta["commitsAhead"] as Number).toInt()
val upstreamCommit = (upstreamMeta["commit"] as String).trim()
val derivedVersionName =
    if (commitsAhead > 0) "$upstreamVersion+$commitsAhead.g${upstreamCommit.take(8)}" else upstreamVersion
val derivedVersionCode =
    Regex("""^0\.0\.0-dev-(\d+)$""").matchEntire(upstreamVersion)?.let { match ->
        match.groupValues[1].toInt() * 100 + commitsAhead.coerceIn(0, 99)
    }
        ?: Regex("""^(\d+)\.(\d+)\.(\d+)(?:[-+].*)?$""").matchEntire(upstreamVersion)?.let { match ->
            val major = match.groupValues[1].toInt()
            val minor = match.groupValues[2].toInt()
            val patch = match.groupValues[3].toInt()
            1_000_000 + major * 10_000 + minor * 100 + patch
        }
        ?: throw GradleException("Unsupported upstream version in upstream-rune-android.json: $upstreamVersion")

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
        applicationId = "com.xiufeigo.opencodeshell.rune.native"
        minSdk = 26
        targetSdk = 35
        versionCode = derivedVersionCode
        versionName = derivedVersionName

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
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("sharedDebug")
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
