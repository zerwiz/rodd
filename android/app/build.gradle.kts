import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
}

// ---- where the page is, and what signs it: both from outside the repository ------------------
//
// The public tree carries no real address and no key (RULES/04). The house keeps both in the
// private home and points this build at them through two small files the operator owns:
//
//     ~/.config/rodd/android.properties            roddUrl=…  (and optionally hallLoginUrl=…)
//     ~/.config/rodd/android-signing.properties    storeFile=… storePassword=… keyAlias=… keyPassword=…
//
// `-P<name>=<value>` on the command line wins over the file, so a one-off build needs no file.
// With no signing file the build falls back to the Android debug key — installable, but it is
// one machine's key; the house key is what makes a rebuild install *over* the app he already has.
val home: String = System.getProperty("user.home")
val localProps = File("$home/.config/rodd/android.properties")
val local: Properties = Properties().apply {
    if (localProps.isFile) localProps.inputStream().use { load(it) }
}
fun setting(name: String, fallback: String = ""): String =
    (providers.gradleProperty(name).orNull ?: local.getProperty(name) ?: fallback).trim()

val roddUrl: String = setting("roddUrl")
val hallLoginUrl: String = setting("hallLoginUrl")
if (roddUrl.isEmpty()) {
    throw GradleException(
        "roddUrl is not set, so this build would open nothing.\n" +
        "Set it once in ~/.config/rodd/android.properties (`roddUrl=https://…/`),\n" +
        "or pass -ProddUrl=https://…/ to this build. See android/README.md."
    )
}

val signingFile = File(
    System.getenv("RODD_SIGNING_PROPERTIES") ?: "$home/.config/rodd/android-signing.properties"
)
val houseSigning: Properties? = if (signingFile.isFile) Properties().apply {
    signingFile.inputStream().use { load(it) }
} else null

android {
    namespace = "org.zerwiz.rodd"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.zerwiz.rodd"
        minSdk = 26            // Android 8: a WebView with AudioWorklet, getUserMedia and cookies persisted
        targetSdk = 34
        versionCode = 10
        versionName = "0.5.4"

        buildConfigField("String", "RODD_URL", "\"$roddUrl\"")
        buildConfigField("String", "HALL_LOGIN_URL", "\"$hallLoginUrl\"")
        // Chrome for Android is the WebView's own engine; the embedded marker Google refuses inside
        // an app is what we drop, so the hall's Google sign-in is not mistaken for a webview (README).
        buildConfigField("boolean", "CHROME_LIKE_UA", setting("chromeLikeUserAgent", "true"))
    }

    signingConfigs {
        if (houseSigning != null) {
            create("house") {
                storeFile = File(houseSigning.getProperty("storeFile"))
                storePassword = houseSigning.getProperty("storePassword")
                keyAlias = houseSigning.getProperty("keyAlias")
                keyPassword = houseSigning.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // A signed debug build is the phase-1 artifact: debuggable, but carrying the house key so
        // the next build installs over it instead of forcing an uninstall.
        getByName("debug") {
            isDebuggable = true
            isMinifyEnabled = false
            signingConfig = if (houseSigning != null) signingConfigs.getByName("house")
                            else signingConfigs.getByName("debug")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = if (houseSigning != null) signingConfigs.getByName("house")
                            else signingConfigs.getByName("debug")
        }
    }

    // one speech model ships inside the APK, fetched at build time and never committed
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("wake-assets"))
    defaultConfig.ndk.abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// ---- the wake word's model (plan 433): Vosk, small English, Apache-2.0 ---------------------------
val wakeModel = "vosk-model-small-en-us-0.15"
val wakeSha = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"
val wakeZip = layout.buildDirectory.file("wake-download/$wakeModel.zip")

val fetchWakeModel by tasks.registering {
    outputs.file(wakeZip)
    doLast {
        val zip = wakeZip.get().asFile
        fun sha(): String = MessageDigest.getInstance("SHA-256")
            .digest(zip.readBytes()).joinToString("") { b -> "%02x".format(b) }
        if (!zip.isFile || sha() != wakeSha) {
            zip.parentFile.mkdirs()
            uri("https://alphacephei.com/vosk/models/$wakeModel.zip").toURL().openStream().use { input ->
                zip.outputStream().use { input.copyTo(it) }
            }
        }
        if (sha() != wakeSha) throw GradleException("the wake model's checksum does not match")
    }
}

val unpackWakeModel by tasks.registering(Sync::class) {
    dependsOn(fetchWakeModel)
    from(zipTree(wakeZip)) {
        eachFile { relativePath = RelativePath(true, "model-en", *relativePath.segments.drop(1).toTypedArray()) }
        includeEmptyDirs = false
    }
    into(layout.buildDirectory.dir("wake-assets"))
}

tasks.named("preBuild") { dependsOn(unpackWakeModel) }

dependencies {
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.18.1@aar")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
