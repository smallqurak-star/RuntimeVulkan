plugins {
    id("com.android.library")
}

android {
    namespace = "com.runtimevulkan.engine.api"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig { minSdk = 31 }
    buildFeatures { aidl = true }
}
