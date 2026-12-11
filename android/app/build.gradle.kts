import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val versionProps = Properties().apply { rootProject.file("version.properties").reader().use { load(it) } }
val appVersionCode = versionProps.getProperty("versionCode").trim().toInt()
val appVersionName: String = versionProps.getProperty("versionName").trim()

// -----------------------------------------------------------------------------
//  Server address. Debug builds default to the computer running scripts/dev.sh as
//  seen from the Android emulator. Release builds must be given an https address:
//    ./gradlew assembleRelease -Psafestitch.apiUrl=https://api.example.com
//  The address can also be changed on the phone (Server settings on the sign-in screen).
// -----------------------------------------------------------------------------
val releaseApiUrl: String = (findProperty("safestitch.apiUrl") as String?)?.trim().orEmpty()

// -----------------------------------------------------------------------------
//  Optional Android push (Firebase Cloud Messaging). Values come from
//  fcm.local.properties next to this project (ignored by git):
//    fcm.appId=1:1234:android:abcd   fcm.apiKey=...   fcm.projectId=...   fcm.senderId=...
//  Without the file the app works fully with its in-app inbox and live updates.
// -----------------------------------------------------------------------------
val fcm = Properties().apply {
    val f = rootProject.file("fcm.local.properties")
    if (f.isFile) f.reader().use { load(it) }
}
fun fcmValue(key: String) = fcm.getProperty(key)?.trim().orEmpty().replace("\"", "")

// -----------------------------------------------------------------------------
//  Release signing. Nothing secret is stored in this project. Gradle reads
//  ~/.android-keystores/safestitch-business/signing.properties (storeFile, keyAlias,
//  keychainService, keychainAccount) and the password from the macOS Keychain or the
//  SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD environment variable. Without them, debug
//  builds work and release packaging stops with a message saying what is missing.
// -----------------------------------------------------------------------------
class UploadKey(val storeFile: File, val keyAlias: String, val password: String)

val signingPropertiesFile = File(
    System.getenv("SAFESTITCH_BUSINESS_SIGNING_PROPERTIES")
        ?: "${System.getProperty("user.home")}/.android-keystores/safestitch-business/signing.properties",
)

fun keychainPassword(service: String, account: String): String? {
    if (!System.getProperty("os.name").startsWith("Mac")) return null
    val lookup = providers.exec {
        commandLine("/usr/bin/security", "find-generic-password", "-s", service, "-a", account, "-w")
        isIgnoreExitValue = true
    }
    if (lookup.result.get().exitValue != 0) return null
    return lookup.standardOutput.asText.get().trimEnd('\n', '\r').ifEmpty { null }
}

var releaseSigningProblem: String? = null
val uploadKey: UploadKey? = run {
    if (!signingPropertiesFile.isFile) {
        releaseSigningProblem = "Release signing is not set up: $signingPropertiesFile does not exist (see docs/RELEASE.md)."
        return@run null
    }
    val props = Properties().apply { signingPropertiesFile.reader().use { load(it) } }
    val storeFile = props.getProperty("storeFile")?.trim()?.let(::File)
    val alias = props.getProperty("keyAlias")?.trim()
    if (storeFile == null || alias.isNullOrEmpty() || !storeFile.isFile) {
        releaseSigningProblem = "$signingPropertiesFile must name an existing storeFile and a keyAlias."
        return@run null
    }
    val password = System.getenv("SAFESTITCH_BUSINESS_KEYSTORE_PASSWORD")?.ifEmpty { null }
        ?: keychainPassword(
            props.getProperty("keychainService")?.trim() ?: "SafeStitch-Business-upload-keystore",
            props.getProperty("keychainAccount")?.trim() ?: "safestitch-business-upload",
        )
    if (password == null) {
        releaseSigningProblem = "The upload-key password was not found in the macOS Keychain (see docs/RELEASE.md)."
        return@run null
    }
    UploadKey(storeFile, alias, password)
}

android {
    namespace = "com.safestitch.business"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.safestitch.business"
        minSdk = 28
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "FCM_APP_ID", "\"${fcmValue("fcm.appId")}\"")
        buildConfigField("String", "FCM_API_KEY", "\"${fcmValue("fcm.apiKey")}\"")
        buildConfigField("String", "FCM_PROJECT_ID", "\"${fcmValue("fcm.projectId")}\"")
        buildConfigField("String", "FCM_SENDER_ID", "\"${fcmValue("fcm.senderId")}\"")
    }

    signingConfigs {
        if (uploadKey != null) {
            create("upload") {
                storeFile = uploadKey.storeFile
                storePassword = uploadKey.password
                keyAlias = uploadKey.keyAlias
                keyPassword = uploadKey.password
                storeType = "pkcs12"
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("String", "DEFAULT_API_URL", "\"http://10.0.2.2:8000\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "DEFAULT_API_URL", "\"$releaseApiUrl\"")
            // Never falls back to the debug key.
            signingConfig = signingConfigs.findByName("upload")
        }
        // QA only: the release build (R8 shrinking, resource shrinking, same rules) signed with
        // the debug key and pointed at the development server, so shrinking problems show up on
        // an emulator without the upload key. Installs beside the other builds; never distribute it.
        create("releaseCheck") {
            initWith(getByName("release"))
            applicationIdSuffix = ".check"
            versionNameSuffix = "-check"
            buildConfigField("String", "DEFAULT_API_URL", "\"http://10.0.2.2:8000\"")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/INDEX.LIST", "/META-INF/DEPENDENCIES")
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

val verifyReleaseSigning = tasks.register("verifyReleaseSigning") {
    group = "verification"
    description = "Stops release packaging when the upload key is not available."
    val problem = releaseSigningProblem
    val apiUrl = releaseApiUrl
    doLast {
        if (problem != null) throw GradleException(problem)
        if (!apiUrl.startsWith("https://")) {
            throw GradleException("Release builds need -Psafestitch.apiUrl=https://... (the production server address).")
        }
    }
}
tasks.configureEach {
    if (name in setOf("packageRelease", "bundleRelease", "assembleRelease")) dependsOn(verifyReleaseSigning)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)
    implementation(libs.androidx.print)
    implementation(libs.okhttp)
    implementation(libs.livekit.android)
    implementation(libs.firebase.messaging)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.work.testing)
}
