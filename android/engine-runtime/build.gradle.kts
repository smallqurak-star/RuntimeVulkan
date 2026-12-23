import java.util.Properties
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.library")
}

val productVersions = Properties().apply {
    rootProject.file("../version.properties").inputStream().use(::load)
}
val engineVersion = productVersions.getProperty("engineVersion")
val engineVersionCode = productVersions.getProperty("engineVersionCode").toInt()
val enginePatchVersion = productVersions.getProperty("enginePatchVersion")
val enginePatchVersionCode = productVersions.getProperty("enginePatchVersionCode").toInt()
val enginePatchRevision = productVersions.getProperty("enginePatchRevision").toInt()
val patchDate = productVersions.getProperty("patchDate")

android {
    ndkVersion = "30.0.16248370"
    namespace = "com.runtimevulkan.engine"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig {
        minSdk = 31
        buildConfigField("String", "ENGINE_VERSION", "\"$engineVersion\"")
        buildConfigField("int", "ENGINE_VERSION_CODE", engineVersionCode.toString())
        buildConfigField("int", "ENGINE_PATCH_REVISION", "0")
        buildConfigField("String", "PATCH_DATE", "\"$patchDate\"")
        buildConfigField("int", "ENGINE_API_VERSION", "1")
        manifestPlaceholders["patchDate"] = patchDate
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        getByName("debug") {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        getByName("release") {
            ndk { abiFilters += listOf("arm64-v8a") }
        }
    }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":engine-api"))
}

tasks.register("packageEnginePatch") {
    dependsOn("externalNativeBuildDebug")
    doLast {
        val nativeRoot = layout.buildDirectory.dir("intermediates/cxx/Debug").get().asFile
        val libraries = fileTree(nativeRoot).matching {
            include("**/obj/arm64-v8a/libruntime_android.so")
        }.files
        if (libraries.size != 1) {
            throw GradleException("Expected one arm64 engine library under $nativeRoot; found ${libraries.size}.")
        }

        val outputDir = layout.buildDirectory.dir("outputs/engine-patch").get().asFile
        outputDir.mkdirs()
        val unsigned = outputDir.resolve("runtimevulkan-engine-$enginePatchVersion-$enginePatchRevision-unsigned.rvengine")
        val signed = outputDir.resolve("runtimevulkan-engine-$enginePatchVersion-$enginePatchRevision.rvengine")
        val metadata = "engineVersion=$enginePatchVersion\n" +
            "engineVersionCode=$enginePatchVersionCode\n" +
            "patchRevision=$enginePatchRevision\n" +
            "patchDate=$patchDate\n" +
            "apiVersion=1\n" +
            "abi=arm64-v8a\n"
        ZipOutputStream(unsigned.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("engine-update.properties"))
            zip.write(metadata.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("lib/arm64-v8a/libruntime_android.so"))
            libraries.single().inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }

        val debugKey = File(System.getProperty("user.home"), ".android/debug.keystore")
        val signingKey = System.getenv("RV_ENGINE_PATCH_KEYSTORE")?.let(::File) ?: debugKey
        val storePassword = System.getenv("RV_ENGINE_PATCH_STORE_PASSWORD") ?: "android"
        val keyPassword = System.getenv("RV_ENGINE_PATCH_KEY_PASSWORD") ?: storePassword
        val alias = System.getenv("RV_ENGINE_PATCH_KEY_ALIAS") ?: "androiddebugkey"
        if (!signingKey.isFile) throw GradleException("Engine patch signing key is missing: $signingKey")
        val javaBin = File(System.getProperty("java.home"), "bin")
        val jarSigner = sequenceOf(javaBin.resolve("jarsigner.exe"), javaBin.resolve("jarsigner"))
            .firstOrNull { it.isFile } ?: throw GradleException("jarsigner was not found in $javaBin")
        val signer = ProcessBuilder(
            jarSigner.absolutePath,
            "-keystore", signingKey.absolutePath,
            "-storepass", storePassword,
            "-keypass", keyPassword,
            "-sigalg", "SHA256withRSA",
            "-digestalg", "SHA-256",
            "-signedjar", signed.absolutePath,
            unsigned.absolutePath,
            alias,
        ).redirectErrorStream(true).start()
        val signerOutput = signer.inputStream.bufferedReader().use { it.readText() }
        if (signer.waitFor() != 0) throw GradleException("Engine patch signing failed: $signerOutput")
        logger.info(signerOutput)
        unsigned.delete()
        logger.lifecycle("Engine patch ready: ${signed.absolutePath}")
    }
}
