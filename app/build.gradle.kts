import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
}

// Ship a known yt-dlp in the signed APK. This resource overrides the library's
// older res/raw/ytdlp so the phone never needs to fetch executable updates.
val ytDlpVersion = "2026.12.12"
val ytDlpSha256 = "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
val ytDlpResources = layout.buildDirectory.dir("generated/yt-dlp/res")
val prepareYtDlp by tasks.registering {
    val url = "https://github.com/yt-dlp/yt-dlp/releases/download/$ytDlpVersion/yt-dlp"
    val target = ytDlpResources.get().file("raw/ytdlp").asFile
    val expected = ytDlpSha256
    inputs.property("url", url)
    inputs.property("sha256", expected)
    outputs.file(target)
    doLast {
        fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(it) }
        if (target.isFile && digest(target.readBytes()) == expected) return@doLast
        val connection = URI(url).toURL().openConnection().apply {
            connectTimeout = 15_000
            readTimeout = 60_000
        }
        val bytes = connection.getInputStream().use { it.readBytes() }
        check(digest(bytes) == expected) { "yt-dlp com SHA-256 diferente do esperado" }
        target.parentFile.mkdirs()
        target.writeBytes(bytes)
    }
}

tasks.named("preBuild").configure { dependsOn(prepareYtDlp) }

android {
    namespace = "com.harshRajpurohit.musicPlayer"
    compileSdk = 35
    sourceSets["main"].res.srcDir(ytDlpResources)

    defaultConfig {
        applicationId = "br.com.yagoluucas.muusica"
        minSdk = 24
        targetSdk = 34
        versionCode = 18
        versionName = "2.4.0"
        buildConfigField("String", "YTDLP_SHA256", "\"$ytDlpSha256\"")

        // For showing build version name
        buildConfigField("String", "VERSION_NAME", "\"$versionName\"")

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/libc++_shared.so", "**/libjsc.so")
        }
    }


    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isDebuggable = false
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }

    buildFeatures{
        // For viewBinding
        viewBinding = true

        // For showing build version name
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation("androidx.recyclerview:recyclerview:1.4.0")

    // Pull to Refresh
    implementation(libs.legacy.support)

    // Glide for image loading
    implementation(libs.glide)

    // For storing objects in shared preferences
    implementation(libs.gson)

    // Notification
    implementation(libs.androidx.media)

    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    testImplementation("junit:junit:4.13.2")

    implementation ("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
}

android.testOptions.unitTests.isIncludeAndroidResources = true

dependencies {
    testImplementation("org.robolectric:robolectric:4.14.1")
}
