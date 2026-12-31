package com.directgames.core

import android.os.Build
import android.os.StatFs
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Amphora is a complete Android Wine host, not a WineDirect component.
 *
 * Keep its archive and extracted runtime outside Components/WINE: the current DirectGames
 * Runner does not implement Amphora's SessionService/SurfaceHost protocol.
 */
object AmphoraRuntime {
    private const val RECIPE_URL =
        "https://raw.githubusercontent.com/bandicox/amphora/main/sdk/src/main/assets/amphora/recipe.json"
    private const val MAX_ARCHIVE_BYTES = 512L * 1024 * 1024
    private const val MAX_UNPACKED_BYTES = 4L * 1024 * 1024 * 1024
    private const val EXTRA_SPACE_BYTES = 96L * 1024 * 1024

    data class Installed(
        val name: String,
        val wineVersion: String,
        val minSdk: Int,
        val directory: File,
        val archive: File,
        val sha256: String,
    )

    private val root get() = File(Paths.files, "amphora")
    private val archives get() = File(root, "archives")
    private val runtimes get() = File(root, "runtimes")
    private val activeFile get() = File(root, "active")

    /** The installed Amphora bundle, if its manifest and critical runtime files are intact. */
    fun installed(): Installed? = runCatching {
        val name = activeFile.takeIf { it.isFile }?.readText()?.trim().orEmpty()
        require(validName(name)) { "No active Amphora runtime" }
        val archive = File(archives, "$name.tar.xz")
        val hashFile = File(archives, "$name.tar.xz.sha256")
        inspect(File(runtimes, name), name).copy(archive = archive, sha256 = hashFile.takeIf { it.isFile }?.readText()?.trim().orEmpty())
    }.getOrNull()

    /**
     * Fetch the pinned recipe, download its immutable archive, verify SHA-256, then unpack
     * it with DirectGames' traversal-safe tar.xz reader. The compressed archive is retained.
     */
    fun installLatest(progress: (Float, String) -> Unit = { _, _ -> }): Installed {
        require(Build.VERSION.SDK_INT >= 31) { "Amphora requires Android 12 (API 31) or newer" }
        require(Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }) { "Amphora requires arm64-v8a" }

        root.mkdirs()
        archives.mkdirs()
        runtimes.mkdirs()
        progress(0f, "Reading Amphora recipe")
        val recipe = JSONObject(readText(RECIPE_URL, 2 * 1024 * 1024))
        require(recipe.optString("target") == "android-arm64-bionic") { "Recipe is not for Android ARM64" }

        val artifact = recipe.optJSONObject("runtime") ?: error("Recipe has no runtime artifact")
        val name = artifact.optString("name")
        require(validName(name)) { "Invalid runtime name in recipe" }
        val url = artifact.optString("url")
        require(url.startsWith("https://github.com/")) { "Unexpected runtime download host" }
        val expectedHash = artifact.optString("sha256").lowercase()
        require(expectedHash.matches(Regex("[0-9a-f]{64}"))) { "Invalid runtime SHA-256 in recipe" }
        val archiveBytes = artifact.optLong("size")
        val unpackedBytes = artifact.optLong("bytes")
        require(archiveBytes in 1..MAX_ARCHIVE_BYTES) { "Runtime archive size is outside the allowed range" }
        require(unpackedBytes in 1..MAX_UNPACKED_BYTES) { "Runtime extracted size is outside the allowed range" }
        val available = StatFs(Paths.files.absolutePath).availableBytes
        require(available >= archiveBytes + unpackedBytes + EXTRA_SPACE_BYTES) {
            "Not enough free storage: Amphora needs about ${formatBytes(archiveBytes + unpackedBytes + EXTRA_SPACE_BYTES)} free"
        }

        val archive = File(archives, "$name.tar.xz")
        if (!archive.isFile || sha256(archive) != expectedHash) {
            archive.delete()
            progress(0f, "Downloading runtime archive")
            download(url, archive, archiveBytes, expectedHash) { fraction ->
                progress(fraction * 0.28f, "Downloading runtime archive")
            }
        } else {
            progress(0.28f, "Verified cached archive")
        }
        File(archives, "$name.tar.xz.sha256").writeText(expectedHash)

        val existing = runCatching { inspect(File(runtimes, name), name) }.getOrNull()
        if (existing != null) {
            activeFile.writeText(name)
            progress(1f, "Amphora runtime is already installed")
            return existing.copy(archive = archive, sha256 = expectedHash)
        }

        val staging = File(runtimes, ".staging-$name")
        Wipe.folder(staging)
        return try {
            progress(0.30f, "Extracting runtime")
            archive.inputStream().buffered().use { input ->
                Archive.unpack(input, staging) { read ->
                    val ratio = (read.toDouble() / archiveBytes.toDouble()).coerceIn(0.0, 1.0)
                    progress((0.30 + ratio * 0.68).toFloat(), "Extracting runtime")
                }
            }
            val info = inspect(staging, name)
            require(info.minSdk <= Build.VERSION.SDK_INT) {
                "This runtime needs Android API ${info.minSdk}; this device has API ${Build.VERSION.SDK_INT}"
            }
            val destination = File(runtimes, name)
            Wipe.folder(destination)
            destination.parentFile?.mkdirs()
            check(staging.renameTo(destination)) { "Could not finalize the extracted runtime" }
            activeFile.writeText(name)
            progress(1f, "Amphora runtime installed")
            inspect(destination, name).copy(archive = archive, sha256 = expectedHash)
        } catch (e: Exception) {
            Wipe.folder(staging)
            throw e
        }
    }

    /** Delete only the staged Amphora runtime; DirectGames components and game prefixes are untouched. */
    fun remove() {
        val installed = installed()
        if (installed != null) Wipe.folder(installed.directory)
        installed?.archive?.delete()
        installed?.let { File(archives, "${it.name}.tar.xz.sha256").delete() }
        activeFile.delete()
    }

    internal fun inspect(directory: File, expectedName: String): Installed {
        require(directory.isDirectory) { "Runtime directory is missing" }
        val manifestFile = File(directory, "amphora-runtime.json")
        require(manifestFile.isFile) { "Missing amphora-runtime.json" }
        val manifest = JSONObject(manifestFile.readText())
        require(manifest.optString("target") == "android-arm64-bionic") { "Unsupported Amphora target" }
        require(manifest.optString("abi") == "arm64-v8a") { "Unsupported Amphora ABI" }
        val name = manifest.optString("name")
        require(name == expectedName && validName(name)) { "Runtime name does not match the recipe" }
        val minSdk = manifest.optInt("minSdk", Int.MAX_VALUE)
        require(minSdk > 0) { "Invalid runtime minSdk" }

        fun required(relative: String) {
            require(relative.isNotBlank() && !relative.startsWith("/") && '\\' !in relative &&
                relative.split('/').none { it == ".." || it.isEmpty() }) { "Unsafe path in runtime manifest" }
            require(File(directory, relative).isFile) { "Incomplete Amphora runtime: $relative is missing" }
        }

        val loader = manifest.optString("loader")
        val server = manifest.optString("server")
        required(loader)
        required(server)
        required("lib/wine/aarch64-windows/ntdll.dll")
        required("lib/wine/aarch64-windows/kernelbase.dll")
        required("lib/wine/aarch64-unix/libarm64ecfex.so")
        required("lib/wine/aarch64-unix/libwow64fex.so")
        required("lib/wine/aarch64-windows/libarm64ecfex.dll")
        required("lib/wine/aarch64-windows/libwow64fex.dll")
        required("lib/libvulkan_wrapper.so")
        val mesa = manifest.optJSONObject("mesa") ?: error("Runtime has no graphics section")
        required(mesa.optString("vulkanWrapper"))
        val wine = manifest.optJSONObject("wine") ?: error("Runtime has no Wine section")
        return Installed(
            name = name,
            wineVersion = wine.optString("version").ifEmpty { "Unknown" },
            minSdk = minSdk,
            directory = directory,
            archive = File(archives, "$name.tar.xz"),
            sha256 = "",
        )
    }

    private fun validName(name: String) =
        name.startsWith("amphora-wine-") && name.length <= 180 &&
            name.matches(Regex("[A-Za-z0-9._-]+"))

    private fun readText(url: String, limit: Int): String {
        val connection = connect(url)
        return try {
            require(connection.contentLengthLong <= limit || connection.contentLengthLong < 0) {
                "Recipe is unexpectedly large"
            }
            connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= limit) { "Recipe is unexpectedly large" }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun download(
        url: String,
        destination: File,
        expectedBytes: Long,
        expectedHash: String,
        progress: (Float) -> Unit,
    ) {
        val connection = connect(url)
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            val contentLength = connection.contentLengthLong
            require(contentLength < 0 || contentLength == expectedBytes) { "Runtime download size does not match the recipe" }
            BufferedInputStream(connection.inputStream, 128 * 1024).use { input ->
                FileOutputStream(destination).buffered(128 * 1024).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= expectedBytes && total <= MAX_ARCHIVE_BYTES) { "Runtime archive is larger than expected" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        progress((total.toDouble() / expectedBytes).toFloat().coerceIn(0f, 1f))
                    }
                }
            }
            require(total == expectedBytes) { "Runtime download is incomplete" }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(actual == expectedHash) { "Runtime SHA-256 verification failed" }
        } catch (e: Exception) {
            destination.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    private fun connect(address: String): HttpURLConnection {
        var current = URL(address)
        repeat(7) {
            require(current.protocol == "https") { "Only HTTPS downloads are allowed" }
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 90_000
            connection.instanceFollowRedirects = false
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> return connection
                HttpURLConnection.HTTP_MOVED_PERM,
                HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_SEE_OTHER,
                307, 308 -> {
                    val location = connection.getHeaderField("Location")
                        ?: throw IllegalStateException("Download redirect has no location")
                    connection.disconnect()
                    current = URL(current, location)
                }
                else -> {
                    connection.disconnect()
                    throw IllegalStateException("Download failed (HTTP $code)")
                }
            }
        }
        error("Too many download redirects")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> "%.2f GiB".format(bytes.toDouble() / (1024.0 * 1024 * 1024))
        else -> "%.0f MiB".format(bytes.toDouble() / (1024.0 * 1024))
    }
}
