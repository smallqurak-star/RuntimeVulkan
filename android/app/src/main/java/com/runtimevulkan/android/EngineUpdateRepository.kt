package com.runtimevulkan.android

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.runtimevulkan.engine.EngineUpdateInfo
import com.runtimevulkan.engine.EngineUpdateStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.Properties
import java.util.jar.JarFile

object EngineUpdateRepository {
    private const val METADATA_ENTRY = "engine-update.properties"
    private const val LIBRARY_ENTRY = "lib/arm64-v8a/libruntime_android.so"
    private const val MAX_METADATA_BYTES = 16 * 1024
    private const val MAX_LIBRARY_BYTES = 128 * 1024 * 1024
    private const val MAX_PACKAGE_BYTES = MAX_LIBRARY_BYTES + 1024 * 1024

    fun apply(context: Context, input: InputStream): EngineUpdateInfo {
        val temporaryPackage = File(context.cacheDir, "engine-update-${System.nanoTime()}.rvengine")
        val root = File(context.filesDir, "engine-updates").canonicalFile
        val staging = File(root, ".incoming-${System.nanoTime()}")
        var installedDirectory: File? = null
        var committed = false
        try {
            input.use { source ->
                FileOutputStream(temporaryPackage).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_PACKAGE_BYTES) { "引擎补丁包超过大小限制。" }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            val trustedSigners = ownSignerDigests(context)
            require(trustedSigners.isNotEmpty()) { "无法读取当前应用签名，已拒绝引擎补丁。" }
            var metadata: Properties? = null
            var libraryBytes: ByteArray? = null
            JarFile(temporaryPackage, true).use { archive ->
                val entries = Collections.list(archive.entries())
                require(entries.size <= 16) { "补丁包条目数量异常。" }
                val payload = entries.filterNot { it.isDirectory || it.name.startsWith("META-INF/") }
                require(
                    payload.size == 2 &&
                        payload.map { it.name }.toSet() == setOf(METADATA_ENTRY, LIBRARY_ENTRY),
                ) {
                    "补丁包内容不符合引擎补丁格式。"
                }
                payload.forEach { entry ->
                    val maximum = if (entry.name == METADATA_ENTRY) MAX_METADATA_BYTES else MAX_LIBRARY_BYTES
                    val bytes = archive.getInputStream(entry).use { readBounded(it, maximum) }
                    val certificates = entry.certificates.orEmpty().map { fingerprint(it.encoded) }.toSet()
                    require(certificates.isNotEmpty() && certificates.any(trustedSigners::contains)) {
                        "引擎补丁签名与当前应用签名不一致。"
                    }
                    if (entry.name == METADATA_ENTRY) {
                        metadata = Properties().apply { load(bytes.inputStream()) }
                    } else {
                        libraryBytes = bytes
                    }
                }
            }

            val fields = requireNotNull(metadata) { "补丁清单缺失。" }
            val version = fields.getProperty("engineVersion") ?: error("补丁版本号缺失。")
            val versionCode = fields.getProperty("engineVersionCode")?.toIntOrNull() ?: error("补丁版本代码无效。")
            val revision = fields.getProperty("patchRevision")?.toIntOrNull() ?: error("补丁修订号无效。")
            val patchDate = fields.getProperty("patchDate") ?: error("补丁日期缺失。")
            val apiVersion = fields.getProperty("apiVersion")?.toIntOrNull() ?: error("引擎接口版本无效。")
            require(version.matches(Regex("\\d+\\.\\d+\\.\\d+"))) { "引擎版本必须采用三段式数字版本。" }
            require(versionCode > 0 && revision > 0) { "引擎版本代码或补丁修订号无效。" }
            require(patchDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) { "补丁日期必须为 YYYY-MM-DD。" }
            require(apiVersion == BuildConfig.ENGINE_API_VERSION) { "该补丁需要不同版本的引擎接口。" }
            require(fields.getProperty("abi") == "arm64-v8a") { "该补丁不适用于当前设备 ABI。" }

            val current = EngineUpdateStore.current(context)
            require(versionCode > current.versionCode || (versionCode == current.versionCode && revision > current.patchRevision)) {
                "补丁版本不高于当前引擎，已拒绝覆盖。"
            }

            val safeDirectory = "$version-$revision"
            staging.mkdirs()
            val libraryFile = File(staging, LIBRARY_ENTRY)
            libraryFile.parentFile?.mkdirs()
            check(libraryFile.createNewFile()) { "无法创建引擎补丁库文件。" }
            FileOutputStream(libraryFile).use { output ->
                check(libraryFile.setReadOnly()) { "无法将引擎补丁库设为只读。" }
                output.write(requireNotNull(libraryBytes))
                output.fd.sync()
            }
            val destination = File(root, safeDirectory)
            require(!destination.exists()) { "该补丁版本已存在，请先回退到 APK 内置引擎。" }
            require(staging.renameTo(destination)) { "无法提交引擎补丁文件。" }
            installedDirectory = destination
            EngineUpdateStore.activate(context, version, versionCode, revision, patchDate)
            committed = true
            return EngineUpdateStore.current(context)
        } finally {
            if (!committed) installedDirectory?.deleteRecursively()
            staging.takeIf(File::exists)?.deleteRecursively()
            temporaryPackage.delete()
        }
    }

    private fun ownSignerDigests(context: Context): Set<String> {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES.toLong()
        val info = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, flags.toInt())
        }
        return info.signingInfo?.apkContentsSigners.orEmpty().map { fingerprint(it.toByteArray()) }.toSet()
    }

    private fun fingerprint(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }

    private fun readBounded(input: InputStream, maximum: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maximum, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maximum) { "引擎补丁条目超过大小限制。" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
