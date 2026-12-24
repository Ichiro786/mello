import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

// Derive versionCode from version.properties so it stays in sync with versionName.
val versionProps = Properties().apply {
    load(file("../version.properties").inputStream())
}
val appVersionMajor = versionProps.getProperty("VERSION_MAJOR").toInt()
val appVersionMinor = versionProps.getProperty("VERSION_MINOR").toInt()
val appVersionPatch = versionProps.getProperty("VERSION_PATCH").toInt()
val appVersionCode = appVersionMajor * 10_000 + appVersionMinor * 100 + appVersionPatch
val appVersionName = "$appVersionMajor.$appVersionMinor.$appVersionPatch"

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.protobufPlugin)
}

val melloMusicMl = providers.gradleProperty("melloMusicMl").map(String::toBooleanStrict).orElse(false)
val includesMusicMl = melloMusicMl.get()
val musicAiSource = if (includesMusicMl) "src/fullMusicAi" else "src/liteMusicAi"

// KGP's own source set is available with android.builtInKotlin=false. Using
// the legacy typed Android library source set instead crashes on AGP 9.3.1.
kotlin.sourceSets.named("main") {
    kotlin.srcDir("$musicAiSource/kotlin")
}

android {
    namespace = "com.convx.music"
    compileSdk = 37
    ndkVersion = "27.0.12077973"

    defaultConfig {
        resValue("string", "tubio_music_package_id", "app.tubio")
        minSdk = 26
        if (providers.gradleProperty("tubioArmv7").orNull == "true") {
            ndk.abiFilters += "armeabi-v7a"
        } else if (providers.gradleProperty("tubioArm64").orNull == "true") {
            ndk.abiFilters += "arm64-v8a"
        }
        val nightlyRunForVersion = (project.findProperty("nightlyRun") as String?)?.toIntOrNull() ?: 0
        require(nightlyRunForVersion in 0..9_998) { "Nightly run number exceeds the updater version-code range" }
        val musicVersionCode = appVersionCode * 10_000 + if (nightlyRunForVersion == 0) 9_999 else nightlyRunForVersion
        buildConfigField("String", "VERSION_NAME", "\"$appVersionName\"")
        buildConfigField("int", "VERSION_CODE", "$musicVersionCode")
        buildConfigField("String", "FLAVOR", "\"universalFoss\"")
        buildConfigField("String", "ARCHITECTURE", "\"universal\"")
        buildConfigField("Boolean", "CAST_AVAILABLE", "false")
        buildConfigField("Boolean", "GITHUB_UPDATER_ENABLED", "false")
        buildConfigField("boolean", "MELLO_MUSIC_ML", includesMusicMl.toString())

        testInstrumentationRunner = providers.gradleProperty("convxTestRunner")
            .orElse("androidx.test.runner.AndroidJUnitRunner").get()
        consumerProguardFiles("proguard-rules.pro")
        if (includesMusicMl) consumerProguardFiles("src/fullMusicAi/onnx-proguard.pro")

        externalNativeBuild {
            cmake {
                arguments("-DANDROID_STL=c++_static")
            }
        }

        // LastFM API keys from local.properties or environment variables
        val lastFmKey = localProperties.getProperty("LASTFM_API_KEY") ?: System.getenv("LASTFM_API_KEY") ?: ""
        val lastFmSecret = localProperties.getProperty("LASTFM_SECRET") ?: System.getenv("LASTFM_SECRET") ?: ""

        buildConfigField("String", "LASTFM_API_KEY", "\"$lastFmKey\"")
        buildConfigField("String", "LASTFM_SECRET", "\"$lastFmSecret\"")

        val isNightly = project.hasProperty("nightly") && project.property("nightly") == "true"
        buildConfigField("Boolean", "IS_NIGHTLY", isNightly.toString())
        val nightlyRun = (project.findProperty("nightlyRun") as String?)?.toIntOrNull() ?: 0
        buildConfigField("int", "NIGHTLY_RUN", nightlyRun.toString())
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            consumerProguardFiles("proguard-rules.pro")
        }
        debug {
            resValue("string", "tubio_music_package_id", "app.tubio.debug")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // JVM unit tests touch framework stubs (ColorUtils in tint math). Return
    // defaults instead of throwing — Robolectric would be heavier than these
    // token tests warrant.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    kotlin {
        jvmToolchain(21)
        compilerOptions {
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    lint {
        lintConfig = file("lint.xml")
        warningsAsErrors = false
        abortOnError = false
        checkDependencies = false
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/analyzer/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            keepDebugSymbols += listOf(
                "**/libandroidx.graphics.path.so",
                "**/libdatastore_shared_counter.so"
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/NOTICE.md"
            excludes += "META-INF/CONTRIBUTORS.md"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/io.netty.versions.properties"
        }
    }
}

// The public AGP variant API avoids the legacy AndroidLibrarySourceSet cast
// and never contributes the opt-in assets to a Lite variant.
androidComponents {
    onVariants { variant ->
        if (includesMusicMl) {
            checkNotNull(variant.sources.assets).addStaticSourceDirectory("src/fullMusicAi/assets")
        }
    }
}

// Catch models restored by the old checkout helper or a custom local task: a Lite
// build must not silently package a legacy asset. Missing opt-in models also fail.
val legacyModelFiles = fileTree("src/main/assets") { include("**/*.onnx") }
val optInModelFiles = files(
    "src/fullMusicAi/assets/beat_this_u8.onnx",
    "src/fullMusicAi/assets/uvr_mdxnet_9482.onnx",
)
val verifyMusicAiAssets by tasks.registering {
    inputs.property("melloMusicMl", includesMusicMl)
    inputs.files(legacyModelFiles)
    if (includesMusicMl) inputs.files(optInModelFiles)
    doLast {
        check(legacyModelFiles.isEmpty) {
            "Unexpected models in src/main/assets. Restore optional models into src/fullMusicAi/assets."
        }
        if (includesMusicMl) check(optInModelFiles.files.all { it.isFile && it.length() > 0L }) {
            "Opt-in Music AI models are missing. Run tools/mello-models.sh from the checkout root."
        }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(verifyMusicAiAssets)
}

composeCompiler {
    // :innertube ships no Compose metadata, so its models default to unstable
    // and every YouTube row/tile was unskippable. See compose_stability.conf.
    stabilityConfigurationFiles.add(
        layout.projectDirectory.file("compose_stability.conf")
    )
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.get()}"
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") {
                    option("lite")
                }
                create("kotlin") {
                    option("lite")
                }
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=kotlin.RequiresOptIn"
        )
        suppressWarnings.set(false)
    }
}

dependencies {
    implementation(libs.androidx.material3)
    implementation(libs.guava)
    implementation(libs.coroutines.guava)
    implementation(libs.concurrent.futures)

    implementation(libs.activity)
    implementation(libs.datastore)
    implementation(libs.mmkv.legacy)
    implementation(libs.webkit)

    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.util)
    implementation(libs.compose.animation)

    implementation(libs.viewmodel)

    implementation(libs.material3)


    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)





    implementation(libs.media3)
    implementation(libs.media3.session)
    implementation(libs.media3.hls)
    implementation(libs.media3.okhttp)
    // FFmpeg audio decoder fallback for local files the platform MediaCodec can't
    // decode (e.g. ALAC — no AOSP device ships a decoder for it). Only engages when
    // the platform has no decoder for a format; every existing decode path is untouched.
    implementation(libs.nextlib.media3ext)

    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.room.ktx)

    implementation(libs.apache.lang3)

    implementation(libs.koin.android)

    implementation(project(":innertube"))
    implementation(project(":lyrics-data"))
    implementation(project(":integrations"))
    implementation(project(":playback-core"))
    implementation(project(":history-core"))
    implementation(project(":listen-together-core"))
    implementation(project(":library-core"))
    implementation(project(":design-system"))


    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.client.encoding)

    // Protobuf for message serialization (lite version for Android)
    implementation(libs.protobuf.javalite)
    implementation(libs.protobuf.kotlin.lite)

    coreLibraryDesugaring(libs.desugaring)
    implementation(libs.timber)


    // The runtime and models are absent from Mello Lite's default dependency graph.
    if (includesMusicMl) implementation(libs.onnxruntime)

    testImplementation(libs.junit)
    testImplementation(libs.koin.test)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit)
}



/**
 * `./gradlew bumpVersion -Ppart=patch|minor|major` — the whole release-versioning
 * mechanism. Increments the requested part of version.properties (patch/minor reset
 * the parts below them to 0, same as semver), leaves everything else untouched, and
 * prints the tag to push. Nothing auto-commits or auto-tags: git stays a manual,
 * reviewable step.
 *
 * `part` defaults to "patch" since that's what almost every release here has been —
 * bugfix passes, not new features.
 */
tasks.register("bumpVersion") {
    group = "versioning"
    description = "Bumps version.properties (patch/minor/major) — the single source for versionCode/versionName."
    doLast {
        val part = (project.findProperty("part") as String?)?.lowercase() ?: "patch"
        var major = appVersionMajor
        var minor = appVersionMinor
        var patch = appVersionPatch
        when (part) {
            "major" -> { major += 1; minor = 0; patch = 0 }
            "minor" -> { minor += 1; patch = 0 }
            "patch" -> { patch += 1 }
            else -> throw GradleException("Unknown part '$part' — use major, minor, or patch.")
        }

        val versionFile = rootProject.file("version.properties")
        versionFile.writeText(
            "VERSION_MAJOR=$major\nVERSION_MINOR=$minor\nVERSION_PATCH=$patch\n"
        )

        val newVersionName = "$major.$minor.$patch"
        val newVersionCode = major * 10_000 + minor * 100 + patch
        println("Bumped $part: $appVersionName ($appVersionCode) -> $newVersionName ($newVersionCode)")
        println()
        println("Next steps:")
        println("  git add version.properties")
        println("  git commit -m \"chore: bump version to $newVersionName\"")
        println("  git tag v$newVersionName")
        println("  git push && git push --tags   # tag push triggers release.yml")
    }
}
