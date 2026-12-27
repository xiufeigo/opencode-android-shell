import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

data class ResolvedAppVersion(val versionName: String, val versionCode: Int)

fun resolveNativeAppVersion(rawName: String?, rawCode: String?): ResolvedAppVersion {
    val trimmedName = rawName?.trim()?.takeIf { it.isNotEmpty() }
    val year: Int
    val month: Int
    val day: Int
    val seq: Int
    val versionName: String

    if (trimmedName == null) {
        val today = LocalDate.now(ZoneOffset.ofHours(8))
        year = today.year
        month = today.monthValue
        day = today.dayOfMonth
        seq = 0
        versionName = "%04d%02d%02d.0-dev".format(Locale.ROOT, year, month, day)
    } else {
        val releaseMatch = Regex("^(\\d{4})(\\d{2})(\\d{2})\\.([1-9]\\d?)$").matchEntire(trimmedName)
        val devMatch = Regex("^(\\d{4})(\\d{2})(\\d{2})\\.0-dev(?:\\.[0-9a-f]{4,40})?$").matchEntire(trimmedName)
        val match =
            releaseMatch
                ?: devMatch
                ?: throw GradleException(
                    "Invalid nativeapp.versionName '$trimmedName': expected YYYYMMDD.N (N=1..99) or YYYYMMDD.0-dev[.sha]",
                )
        year = match.groupValues[1].toInt()
        month = match.groupValues[2].toInt()
        day = match.groupValues[3].toInt()
        seq = if (releaseMatch != null) match.groupValues[4].toInt() else 0
        versionName = trimmedName
    }

    if (year !in 2020..2999) {
        throw GradleException("Invalid nativeapp.versionName '$versionName': year $year out of range (2020..2999)")
    }
    try {
        LocalDate.of(year, month, day)
    } catch (e: DateTimeException) {
        throw GradleException(
            "Invalid nativeapp.versionName '$versionName': invalid calendar date %04d-%02d-%02d".format(
                Locale.ROOT,
                year,
                month,
                day,
            ),
            e,
        )
    }

    val derivedCode = (year - 2000) * 1_000_000 + month * 10_000 + day * 100 + seq
    val trimmedCode = rawCode?.trim()?.takeIf { it.isNotEmpty() }
    if (trimmedCode != null) {
        val parsedCode =
            trimmedCode.toIntOrNull()
                ?: throw GradleException("Invalid nativeapp.versionCode '$trimmedCode': must be an integer")
        if (parsedCode != derivedCode) {
            throw GradleException(
                "nativeapp.versionCode mismatch: got $parsedCode, expected $derivedCode for versionName '$versionName'",
            )
        }
    }

    return ResolvedAppVersion(versionName = versionName, versionCode = derivedCode)
}

val appVersion =
    resolveNativeAppVersion(
        rawName = findProperty("nativeapp.versionName") as String?,
        rawCode = findProperty("nativeapp.versionCode") as String?,
    )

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
        // Official product package id `com.xiufeigo.opencodeshell`; CalVer keeps upgrades monotonic.
        versionCode = appVersion.versionCode
        versionName = appVersion.versionName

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
