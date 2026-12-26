plugins {
    id("com.android.application")
}

val userProfile = System.getenv("USERPROFILE") ?: error("USERPROFILE is not set")
val runtimeRoot = file("$userProfile/.nuget/packages/microsoft.netcore.app.runtime.android-arm64/11.0.1/runtimes/android-arm64")
val managedOutput = file("../../coreclr-native-probe/managed/bin/Release/net11.0")
val roslynDirectory = file("${System.getenv("ProgramFiles")}\\dotnet\\sdk\\11.0.101\\Roslyn\\bincore")
val generatedRoot = layout.buildDirectory.dir("generated/coreclr-host-inputs")
val generatedAssets = generatedRoot.map { it.dir("assets") }
val generatedJniLibs = generatedRoot.map { it.dir("jniLibs") }

val stageCoreClrInputs = tasks.register<Sync>("stageCoreClrInputs") {
    from(runtimeRoot.resolve("lib/net11.0")) {
        into("assets/runtime/android-arm64/lib/net11.0")
    }
    from(managedOutput) {
        include(
            "CoreClrManagedProbe.dll",
            "CoreClrManagedProbe.deps.json",
            "CoreClrManagedProbe.runtimeconfig.json",
        )
        into("assets/app")
    }
    from(roslynDirectory) {
        include(
            "Microsoft.CodeAnalysis.dll",
            "Microsoft.CodeAnalysis.CSharp.dll",
        )
        into("assets/app")
    }
    from(runtimeRoot.resolve("lib/net11.0/System.Private.CoreLib.dll")) {
        into("jniLibs/arm64-v8a")
    }
    from(runtimeRoot.resolve("native")) {
        include("*.so")
        into("jniLibs/arm64-v8a")
    }
    from(runtimeRoot.resolve("native")) {
        include("*.so")
        into("assets/runtime/android-arm64/native")
    }
    into(generatedRoot)
    doFirst {
        require(runtimeRoot.resolve("lib/net11.0/Microsoft.NETCore.App.deps.json").isFile) {
            "Pinned Android runtime package is missing; run the installed .NET Android workload checks first."
        }
        require(runtimeRoot.resolve("lib/net11.0/System.Private.CoreLib.dll").isFile) {
            "Pinned Android runtime package is missing System.Private.CoreLib.dll."
        }
        require(managedOutput.resolve("CoreClrManagedProbe.dll").isFile) {
            "Build the offline managed probe before assembling this APK."
        }
    }
}

android {
    namespace = "com.runtimevulkan.coreclrhostprobe"
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.runtimevulkan.coreclrhostprobe"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1"
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20", "-Wall", "-Wextra", "-Wpedantic", "-Werror")
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    sourceSets.getByName("main").assets.srcDir(generatedAssets.get().asFile)
    sourceSets.getByName("main").jniLibs.srcDir(generatedJniLibs.get().asFile)

    externalNativeBuild {
        cmake {
            path = file("../CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }
}

tasks.named("preBuild").configure { dependsOn(stageCoreClrInputs) }
