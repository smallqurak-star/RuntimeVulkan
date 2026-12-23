package com.runtimevulkan.android

import android.content.Context
import com.runtimevulkan.engine.EngineUpdateStore

data class EnginePackageStatus(
    val versionName: String,
    val versionCode: Int,
    val patchRevision: Int,
    val patchDate: String,
    val hotPatched: Boolean,
) {
    val sourceLabel: String
        get() = if (hotPatched) "应用内热更新" else "APK 内置引擎"
}

object EnginePackageInspector {
    fun inspect(context: Context): EnginePackageStatus = EngineUpdateStore.current(context).let {
        EnginePackageStatus(it.versionName, it.versionCode, it.patchRevision, it.patchDate, it.hotPatched)
    }
}
