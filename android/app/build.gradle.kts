import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// The version of the release tag (make dist VERSION=1.2.3, or 1.2.3-rc1); a local build is 0.0.0-dev. The version code
// grows with every release: 1.2.3 is 1020399, its pre-release 1.2.3-rc2 is 1020302, so the release replaces it.
// Without the property (F-Droid runs Gradle itself) it is the version of version.properties, which git release writes
// with scripts/version.sh, and its version code must be the computed one.
val versionFile = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val linkrotVersion = (findProperty("linkrotVersion") as String?)?.let { if (it == "dev") "0.0.0-dev" else it }
    ?: versionFile.getProperty("versionName")
val linkrotVersionCode = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)(?:-\\D*(\\d*).*)?$").matchEntire(linkrotVersion)?.let { m ->
    val (major, minor, patch) = m.groupValues.drop(1).take(3).map { it.toInt() }
    require(major < 2000 && minor < 100 && patch < 100) { "version $linkrotVersion is out of the range of a version code" }
    val pre = if (m.groups[4] == null) 99 else (m.groupValues[4].toIntOrNull() ?: 0).coerceAtMost(98)
    if (linkrotVersion.endsWith("-dev")) 1 else major * 1_000_000 + minor * 10_000 + patch * 100 + pre
} ?: error("version $linkrotVersion is not MAJOR.MINOR.PATCH[-suffix]")
if (linkrotVersion == versionFile.getProperty("versionName")) {
    require(linkrotVersionCode.toString() == versionFile.getProperty("versionCode")) {
        "version.properties has the version code ${versionFile.getProperty("versionCode")} for $linkrotVersion, not $linkrotVersionCode"
    }
}

android {
    namespace = "io.github.schorsch3000.linkrot"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.schorsch3000.linkrot"
        minSdk = 26
        targetSdk = 37
        versionCode = linkrotVersionCode
        versionName = linkrotVersion
    }

    // a release is signed with the key named in app/keystore.properties (storeFile, storePassword, keyAlias, keyPassword),
    // which stays out of git; without it the release APK is unsigned
    val keystore = rootProject.file("app/keystore.properties").takeIf { it.isFile }?.let { file ->
        Properties().apply { file.inputStream().use { load(it) } }
    }
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // new library versions are Dependabot's job, not the lint's
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // the screenshots of ScreenshotTest land in app/build/outputs/roborazzi, to look at
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("roborazzi.record.filePathStrategy", "relativePathFromRoborazziContextOutputDirectory")
        }
    }

    // no dependency metadata in the signing block: it is encrypted for Google Play only, F-Droid refuses it
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources.excludes += setOf("META-INF/*.version", "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "DebugProbesKt.bin")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.zxing.embedded)
    implementation(libs.zxing.core)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}
