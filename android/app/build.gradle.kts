import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val productVersions = Properties().apply {
    rootProject.file("../version.properties").inputStream().use(::load)
}
val appVersion = productVersions.getProperty("appVersion")
val appVersionCode = productVersions.getProperty("appVersionCode").toInt()
val engineVersion = productVersions.getProperty("engineVersion")
val engineVersionCode = productVersions.getProperty("engineVersionCode").toInt()
val appPatchRevision = productVersions.getProperty("appPatchRevision").toInt()
val patchDate = productVersions.getProperty("patchDate")

android {
    ndkVersion = "30.0.16248370"
    namespace = "com.runtimevulkan.android"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.runtimevulkan.android"
        minSdk = 31
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
        buildConfigField("String", "PATCH_DATE", "\"$patchDate\"")
        buildConfigField("String", "ENGINE_VERSION_TARGET", "\"$engineVersion\"")
        buildConfigField("int", "ENGINE_VERSION_CODE", engineVersionCode.toString())
        buildConfigField("int", "ENGINE_API_VERSION", "1")
        buildConfigField("int", "APP_PATCH_REVISION", appPatchRevision.toString())
        manifestPlaceholders["patchDate"] = patchDate
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        getByName("debug") {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        getByName("release") {
            ndk { abiFilters += listOf("arm64-v8a") }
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets["test"].resources.directories.add("../../tests/fixtures/scenes")
}

val releaseTrustRootAsset = file("src/release/assets/runtime-package-trust-root.txt")
val reviewedTrustRootKeyId = providers.gradleProperty("runtimeTrustRootKeyId")
val reviewedTrustRootFingerprint = providers.gradleProperty("runtimeTrustRootFingerprint")
val checkReleaseTrustRoot = tasks.register("checkReleaseTrustRoot") {
    group = "verification"
    description = "Checks the reviewed release RVTR-ASSET-1 trust-root resource when configured."
    doLast {
        val keyId = reviewedTrustRootKeyId.orNull
        val fingerprint = reviewedTrustRootFingerprint.orNull
        val resourceExists = releaseTrustRootAsset.isFile
        if (!resourceExists && keyId == null && fingerprint == null) {
            logger.lifecycle("Release runtime trust root is intentionally unconfigured; managed execution remains disabled.")
            return@doLast
        }
        require(resourceExists) {
            "Release trust-root resource is required when runtimeTrustRootKeyId/runtimeTrustRootFingerprint is configured."
        }
        require(!keyId.isNullOrBlank() && !fingerprint.isNullOrBlank()) {
            "Both runtimeTrustRootKeyId and runtimeTrustRootFingerprint are required for a release trust root."
        }
        val text = releaseTrustRootAsset.readText(Charsets.US_ASCII)
        val lines = text.split('\n')
        require(text.endsWith('\n') && !text.contains('\r') && lines.size == 5) {
            "Release trust-root resource must be canonical LF text with exactly four fields."
        }
        require(lines[0] == "RVTR-ASSET-1") { "Release trust-root resource header is invalid." }
        require(lines[1] == "keyId=$keyId") { "Release trust-root keyId does not match the reviewed Gradle property." }
        require(lines[2] == "spkiSha256=$fingerprint") {
            "Release trust-root SPKI fingerprint does not match the reviewed Gradle property."
        }
        require(lines[3].startsWith("spkiBase64=") && lines[3].length > "spkiBase64=".length) {
            "Release trust-root SPKI payload is missing."
        }
        logger.lifecycle("Release runtime trust root matches reviewed keyId=$keyId fingerprint=$fingerprint.")
    }
}

tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach {
    dependsOn(checkReleaseTrustRoot)
}

dependencies {
    implementation(project(":engine-api"))
    implementation(project(":engine-runtime"))
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test")
    testImplementation("org.robolectric:robolectric:4.16.1")
}
