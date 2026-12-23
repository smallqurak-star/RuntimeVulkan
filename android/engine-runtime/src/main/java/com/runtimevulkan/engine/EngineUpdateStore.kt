package com.runtimevulkan.engine

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.Properties

data class EngineUpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val patchRevision: Int,
    val patchDate: String,
    val hotPatched: Boolean,
)

object EngineUpdateStore {
    private const val UPDATE_ROOT = "engine-updates"
    private const val ACTIVE_FILE = "active.properties"

    fun current(context: Context): EngineUpdateInfo {
        val active = readActive(context.filesDir)
        val library = active?.let { libraryFor(context.filesDir, it) }
        if (active != null && library?.isFile == true) {
            return EngineUpdateInfo(
                active.getProperty("engineVersion"),
                active.getProperty("engineVersionCode").toInt(),
                active.getProperty("patchRevision").toInt(),
                active.getProperty("patchDate"),
                true,
            )
        }
        return EngineUpdateInfo(
            BuildConfig.ENGINE_VERSION,
            BuildConfig.ENGINE_VERSION_CODE,
            BuildConfig.ENGINE_PATCH_REVISION,
            BuildConfig.PATCH_DATE,
            false,
        )
    }

    fun activeLibrary(filesDir: File): File? {
        val properties = readActive(filesDir) ?: return null
        return libraryFor(filesDir, properties)?.takeIf(File::isFile)
    }

    fun activate(context: Context, versionName: String, versionCode: Int, patchRevision: Int, patchDate: String) {
        val directoryName = directoryName(versionName, patchRevision)
        val library = File(File(File(context.filesDir, UPDATE_ROOT), directoryName), "lib/arm64-v8a/libruntime_android.so")
        require(library.isFile) { "Verified engine library was not staged." }
        val root = File(context.filesDir, UPDATE_ROOT)
        val values = Properties().apply {
            setProperty("directory", directoryName)
            setProperty("engineVersion", versionName)
            setProperty("engineVersionCode", versionCode.toString())
            setProperty("patchRevision", patchRevision.toString())
            setProperty("patchDate", patchDate)
        }
        val active = File(root, ACTIVE_FILE)
        val atomic = AtomicFile(active)
        val output = atomic.startWrite()
        try {
            values.store(output, null)
            atomic.finishWrite(output)
        } catch (error: Throwable) {
            atomic.failWrite(output)
            throw error
        }
    }

    fun clearActive(context: Context) {
        AtomicFile(File(File(context.filesDir, UPDATE_ROOT), ACTIVE_FILE)).delete()
    }

    private fun readActive(filesDir: File): Properties? {
        val file = File(File(filesDir, UPDATE_ROOT), ACTIVE_FILE)
        if (!file.isFile) return null
        return runCatching {
            Properties().also { properties -> AtomicFile(file).openRead().use(properties::load) }
        }.getOrNull()?.takeIf { properties ->
            runCatching {
                properties.getProperty("directory") == directoryName(
                    properties.getProperty("engineVersion"),
                    properties.getProperty("patchRevision").toInt(),
                ) && properties.getProperty("engineVersionCode").toInt() > 0 &&
                    properties.getProperty("patchDate").matches(Regex("\\d{4}-\\d{2}-\\d{2}"))
            }.getOrDefault(false)
        }
    }

    private fun libraryFor(filesDir: File, properties: Properties): File? = runCatching {
        val root = File(filesDir, UPDATE_ROOT).canonicalFile
        val candidate = File(root, properties.getProperty("directory") + "/lib/arm64-v8a/libruntime_android.so").canonicalFile
        candidate.takeIf { it.path.startsWith(root.path + File.separator) }
    }.getOrNull()

    private fun directoryName(version: String, revision: Int): String {
        require(version.matches(Regex("\\d+\\.\\d+\\.\\d+")) && revision > 0)
        return "$version-$revision"
    }
}
