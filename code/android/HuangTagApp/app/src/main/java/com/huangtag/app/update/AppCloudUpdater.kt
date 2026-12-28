package com.huangtag.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.huangtag.app.data.FirmwareBundle
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelog: String,
    val sha256: String? = null,
    val guideVideoUrl: String? = null,
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data class UpToDate(val versionName: String) : AppUpdateState()
    data class Available(val manifest: UpdateManifest) : AppUpdateState()
    data class Downloading(val progress: Float, val downloadedKb: Int, val totalKb: Int) : AppUpdateState()
    data class ReadyToInstall(val apkPath: String, val manifest: UpdateManifest) : AppUpdateState()
    data class Error(val message: String) : AppUpdateState()
}

sealed class GuideVideoState {
    data object Idle : GuideVideoState()
    data class Downloading(val progress: Float, val downloadedKb: Int, val totalKb: Int) : GuideVideoState()
    data class Ready(val localPath: String) : GuideVideoState()
    data class Error(val message: String) : GuideVideoState()
}

/**
 * Huang-Tag 国内免代理直连云端自更新 & 使用视频高速缓存器（纯标准库，零额外依赖）。
 *
 * 针对中国大陆移动/联通/电信网络（无需梯子）专项优化：
 * - 更新清单检查：优先并发探测已实测国内免代理直通的实时线路（gh-proxy / hk.gh-proxy / testingcf.jsdelivr / gcore.jsdelivr / jsd.onmicrosoft），
 *   约 1.5~2.5 秒即可完成版本检测，不卡死在被墙域名上；
 * - APK 与教程视频下载：优先走国内免代理高速边缘节点（testingcf.jsdelivr / gcore.jsdelivr / hk.gh-proxy / gh-proxy），
 *   支持跨域名 301/302 重定向、文件头完整性校验（PK/MP4）与 SHA-256 校验。
 */
class AppCloudUpdater(private val context: Context) {
    private val prefs = context.getSharedPreferences("huang_tag_updater_v3", Context.MODE_PRIVATE)

    fun loadManifestUrl(): String = prefs.getString(KEY_MANIFEST_URL, DEFAULT_GITHUB_MANIFEST_URL)
        ?.takeIf { it.isNotBlank() } ?: DEFAULT_GITHUB_MANIFEST_URL

    fun saveManifestUrl(url: String) {
        prefs.edit().putString(KEY_MANIFEST_URL, url.trim()).apply()
    }

    fun currentVersionCode(): Int {
        return try {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode.toInt()
            else @Suppress("DEPRECATION") pi.versionCode
        } catch (_: Exception) {
            1
        }
    }

    fun currentVersionName(): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "3.0"
        } catch (_: Exception) {
            "3.0"
        }
    }

    suspend fun checkForUpdate(manifestUrl: String = loadManifestUrl()): AppUpdateState = withContext(Dispatchers.IO) {
        val trimmed = manifestUrl.trim()
        if (trimmed.isEmpty() || (!trimmed.startsWith("http://") && !trimmed.startsWith("https://"))) {
            return@withContext AppUpdateState.Error("更新源地址无效，请检查设置")
        }
        saveManifestUrl(trimmed)

        val candidates = buildCandidateUrls(trimmed, preferCdnForBinary = false)

        // 第一阶段：并发竞速前 4 条国内免代理线路，取最高版本号（防止个别 CDN 短暂缓存旧 JSON）
        val fastBatch = candidates.take(4)
        val fastManifests = coroutineScope {
            fastBatch.map { url ->
                async(Dispatchers.IO) { fetchManifestSingle(url, trimmed) }
            }.awaitAll().filterNotNull()
        }

        val bestManifest = fastManifests.maxByOrNull { it.versionCode } ?: run {
            // 第二阶段：顺序尝试剩余备用线路（含直连 GitHub Raw）
            var found: UpdateManifest? = null
            for (url in candidates.drop(4)) {
                found = fetchManifestSingle(url, trimmed)
                if (found != null) break
            }
            found
        }

        if (bestManifest == null) {
            return@withContext AppUpdateState.Error("暂时无法连接更新服务器，请检查手机网络后重试")
        }

        // 当远端清单版本不低于当前版本时，同步记住最新的说明视频地址（支持以后仅更新视频也能动态拉取）
        if (bestManifest.versionCode >= currentVersionCode() && !bestManifest.guideVideoUrl.isNullOrBlank()) {
            prefs.edit().putString(KEY_GUIDE_VIDEO_URL, bestManifest.guideVideoUrl).apply()
        }

        if (bestManifest.versionCode > currentVersionCode()) {
            AppUpdateState.Available(bestManifest)
        } else {
            AppUpdateState.UpToDate(currentVersionName())
        }
    }

    private fun fetchManifestSingle(candidateUrl: String, baseManifestUrl: String): UpdateManifest? {
        var conn: HttpURLConnection? = null
        return try {
            val freshUrl = appendCacheBuster(candidateUrl)
            conn = openFollowingRedirects(
                urlStr = freshUrl,
                connectTimeoutMs = 5_500,
                readTimeoutMs = 6_500,
                accept = "application/json,text/plain,*/*",
            ) ?: return null
            val body = conn.inputStream.use { FirmwareBundle.readBounded(it, 32 * 1024).toString(Charsets.UTF_8) }
            parseManifestJson(body, baseManifestUrl)
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun downloadApk(
        manifest: UpdateManifest,
        onProgress: (AppUpdateState.Downloading) -> Unit,
    ): AppUpdateState = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, "Huang-Tag-update.apk")
        val candidates = buildCandidateUrls(manifest.apkUrl, preferCdnForBinary = true)
        var lastError = "下载连接中断"

        for (candidate in candidates) {
            var conn: HttpURLConnection? = null
            try {
                if (outFile.exists()) outFile.delete()
                conn = openFollowingRedirects(candidate, connectTimeoutMs = 8_000, readTimeoutMs = 25_000)
                if (conn == null) {
                    lastError = "当前加速节点暂不可达，自动切换下一节点..."
                    continue
                }

                val totalBytes = conn.contentLengthLong.coerceAtLeast(0L)
                val maxBytes = 128L * 1024 * 1024
                check(totalBytes <= maxBytes) { "安装包过大" }
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastEmitMs = 0L
                var firstBytes = ByteArray(2)
                var headerRead = 0

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            if (headerRead < 2) {
                                val take = minOf(2 - headerRead, read)
                                System.arraycopy(buf, 0, firstBytes, headerRead, take)
                                headerRead += take
                            }
                            check(downloaded + read <= maxBytes) { "安装包过大" }
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 120L || (totalBytes > 0 && downloaded >= totalBytes)) {
                                lastEmitMs = now
                                val frac = if (totalBytes > 0) (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0.5f
                                onProgress(
                                    AppUpdateState.Downloading(
                                        progress = frac,
                                        downloadedKb = (downloaded / 1024L).toInt(),
                                        totalKb = (totalBytes / 1024L).toInt(),
                                    )
                                )
                            }
                        }
                        output.flush()
                    }
                }

                // 校验有效 APK（ZIP 魔数 'PK' 且大于 500 KB）
                val isZip = headerRead == 2 && firstBytes[0] == 0x50.toByte() && firstBytes[1] == 0x4B.toByte()
                if (!isZip || outFile.length() < 500_000L) {
                    outFile.delete()
                    lastError = "节点返回数据异常，切换备用节点..."
                    continue
                }

                if (!manifest.sha256.isNullOrBlank()) {
                    val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualHex.equals(manifest.sha256.trim(), ignoreCase = true)) {
                        outFile.delete()
                        lastError = "安装包 SHA-256 校验未通过"
                        continue
                    }
                }

                check(isMatchingApk(outFile, manifest.versionCode)) { "应用包名、版本或签名不一致，已阻止安装" }
                return@withContext AppUpdateState.ReadyToInstall(outFile.absolutePath, manifest)
            } catch (e: Exception) {
                outFile.delete()
                lastError = e.message ?: "下载超时"
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
        AppUpdateState.Error("下载更新失败：$lastError")
    }

    /**
     * 拉取并缓存「Huang-Tag 使用说明视频」（国内免代理高速直连 + 本地离线秒播缓存）。
     */
    suspend fun ensureGuideVideo(
        forceRefresh: Boolean = false,
        onProgress: (GuideVideoState.Downloading) -> Unit,
    ): GuideVideoState = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "guide").apply { mkdirs() }
        // 自动清理旧版本缓存视频，确保始终播放最新趣味宣传版卡通火柴人视频
        File(dir, "huang_tag_guide_v1.mp4").delete()
        File(dir, "huang_tag_guide_3d_v2.mp4").delete()
        File(dir, "huang_tag_guide_3d_v3.mp4").delete()
        File(dir, "huang_tag_guide_stickman_v4.mp4").delete()
        File(dir, "huang_tag_guide_cartoon_v5.mp4").delete()
        val targetVideoUrl = prefs.getString(KEY_GUIDE_VIDEO_URL, null)
            ?.takeIf { it.startsWith("https://") && it.endsWith(".mp4") }
            ?: DEFAULT_GUIDE_VIDEO_URL
        val dynamicCacheName = targetVideoUrl.substringAfterLast('/').takeIf {
            it.matches(Regex("[a-zA-Z0-9._-]{4,80}\\.mp4"))
        }?.let { "v6_$it" } ?: GUIDE_VIDEO_CACHE_NAME
        val localFile = File(dir, dynamicCacheName)
        if (!forceRefresh && localFile.exists() && localFile.length() > 200_000L) {
            return@withContext GuideVideoState.Ready(localFile.absolutePath)
        }

        val candidates = buildCandidateUrls(targetVideoUrl, preferCdnForBinary = true)
        val tmpFile = File(dir, "$dynamicCacheName.part")
        var lastError = "视频下载连接超时"

        for (candidate in candidates) {
            var conn: HttpURLConnection? = null
            try {
                if (tmpFile.exists()) tmpFile.delete()
                conn = openFollowingRedirects(candidate, connectTimeoutMs = 8_000, readTimeoutMs = 25_000)
                if (conn == null) {
                    lastError = "视频加速节点暂不可用"
                    continue
                }
                val totalBytes = conn.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L
                var lastEmitMs = 0L
                val head = ByteArray(12)
                var headLen = 0

                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            if (headLen < 12) {
                                val take = minOf(12 - headLen, read)
                                System.arraycopy(buf, 0, head, headLen, take)
                                headLen += take
                            }
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 120L || (totalBytes > 0 && downloaded >= totalBytes)) {
                                lastEmitMs = now
                                val frac = if (totalBytes > 0) (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0.5f
                                onProgress(
                                    GuideVideoState.Downloading(
                                        progress = frac,
                                        downloadedKb = (downloaded / 1024L).toInt(),
                                        totalKb = (totalBytes / 1024L).toInt(),
                                    )
                                )
                            }
                        }
                        output.flush()
                    }
                }

                // 校验有效 MP4 文件头（bytes 4..7 == "ftyp"）且大于 200 KB
                val isMp4 = headLen >= 8 &&
                    head[4] == 'f'.code.toByte() &&
                    head[5] == 't'.code.toByte() &&
                    head[6] == 'y'.code.toByte() &&
                    head[7] == 'p'.code.toByte()
                if (!isMp4 || tmpFile.length() < 200_000L) {
                    tmpFile.delete()
                    lastError = "视频节点返回不完整"
                    continue
                }

                if (localFile.exists()) localFile.delete()
                tmpFile.renameTo(localFile)
                return@withContext GuideVideoState.Ready(localFile.absolutePath)
            } catch (e: Exception) {
                lastError = e.message ?: "视频加载中断"
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
        GuideVideoState.Error("加载使用说明视频失败：$lastError")
    }

    /** 显式处理跨域名 301/302/307/308 重定向，解决部分加速节点跳转丢包问题。 */
    private fun openFollowingRedirects(
        urlStr: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        accept: String = "*/*",
    ): HttpURLConnection? {
        var current = urlStr
        repeat(5) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Huang-Tag/${currentVersionName()}")
            }
            val code = conn.responseCode
            if (code in 200..299) return conn
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return null
                current = URL(URL(current), loc).toString()
            } else {
                conn.disconnect()
                return null
            }
        }
        return null
    }

    // Check all signer certificates of the installed app, not just the manifest digest.
    @Suppress("DEPRECATION")
    private fun isMatchingApk(file: File, expected: Int? = null): Boolean = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val current = pm.getPackageInfo(context.packageName, flags)
        val next = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        fun signers(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners?.toSet().orEmpty() else info.signatures?.toSet().orEmpty()
        val code = if (Build.VERSION.SDK_INT >= 28) next.longVersionCode else next.versionCode.toLong()
        val trusted = signers(current)
        next.packageName == context.packageName && code > currentVersionCode() &&
            (expected == null || code == expected.toLong()) && trusted.isNotEmpty() && trusted == signers(next)
    }.getOrDefault(false)

    /** 拉起系统安装包安装程序（兼容 Android 8~16 / 荣耀 / 鸿蒙 / 三星 / 小米）。 */
    fun launchInstaller(apkPath: String): String? {
        val file = File(apkPath)
        if (!file.exists()) return "安装包缓存已清理，请重新下载"

        if (!isMatchingApk(file)) return "应用包名、版本或签名不一致，已阻止安装"
        if (!context.packageManager.canRequestPackageInstalls()) {
            return try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                "请在系统设置中允许「Huang-Tag」安装应用，返回后再点一次立即安装"
            } catch (_: Exception) {
                "请在系统设置中为「Huang-Tag」开启安装未知应用权限"
            }
        }

        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            null
        } catch (e: Exception) {
            "无法打开系统安装器：${e.message}"
        }
    }

    companion object {
        private const val KEY_MANIFEST_URL = "manifest_url"
        private const val KEY_GUIDE_VIDEO_URL = "guide_video_url_v6"
        private const val GUIDE_VIDEO_CACHE_NAME = "huang_tag_guide_promo_v6.mp4"
        const val DEFAULT_GITHUB_MANIFEST_URL =
            "https://raw.githubusercontent.com/HSGShuangguangsong/Huang-Tag/main/code/android/update_manifest.json"
        const val DEFAULT_GUIDE_VIDEO_URL =
            "https://raw.githubusercontent.com/HSGShuangguangsong/Huang-Tag/main/code/media/huang_tag_guide_promo.mp4"

        /**
         * 构造中国大陆免代理直通多线路列表：
         * - 清单检查（preferCdnForBinary=false）：优先 gh-proxy / hk.gh-proxy 实时源 + testingcf/gcore/jsd.onmicrosoft 实测直通节点；
         * - 大文件下载（APK/MP4，preferCdnForBinary=true）：优先 testingcf.jsdelivr / gcore.jsdelivr / hk.gh-proxy / gh-proxy 实测高速节点。
         */
        fun buildCandidateUrls(primaryUrl: String, preferCdnForBinary: Boolean = false): List<String> {
            val clean = primaryUrl.trim()
            val list = LinkedHashSet<String>()
            val rawPrefix = "https://raw.githubusercontent.com/"
            if (clean.startsWith(rawPrefix)) {
                val rest = clean.removePrefix(rawPrefix)
                val parts = rest.split("/", limit = 4)
                val jsdPath = if (parts.size == 4) {
                    val (owner, repo, branch, path) = parts
                    "gh/$owner/$repo@$branch/$path"
                } else null

                if (preferCdnForBinary) {
                    if (jsdPath != null) {
                        list.add("https://testingcf.jsdelivr.net/$jsdPath")
                        list.add("https://gcore.jsdelivr.net/$jsdPath")
                    }
                    list.add("https://hk.gh-proxy.com/$clean")
                    list.add("https://gh-proxy.com/$clean")
                    list.add(clean)
                } else {
                    list.add("https://gh-proxy.com/$clean")
                    list.add("https://hk.gh-proxy.com/$clean")
                    if (jsdPath != null) {
                        list.add("https://testingcf.jsdelivr.net/$jsdPath")
                        list.add("https://gcore.jsdelivr.net/$jsdPath")
                        list.add("https://jsd.onmicrosoft.cn/$jsdPath")
                        list.add("https://fastly.jsdelivr.net/$jsdPath")
                    }
                    list.add(clean)
                }
            } else {
                list.add(clean)
            }
            return list.toList()
        }

        private fun appendCacheBuster(url: String): String {
            val sep = if (url.contains("?")) "&" else "?"
            return "${url}${sep}_t=${System.currentTimeMillis() / 1000L}"
        }

        fun parseManifestJson(rawJson: String, baseManifestUrl: String = ""): UpdateManifest? {
            return try {
                val code = extractJsonInt(rawJson, "versionCode") ?: return null
                val name = extractJsonString(rawJson, "versionName")?.trim().orEmpty()
                val rawApk = extractJsonString(rawJson, "apkUrl")?.trim().orEmpty()
                if (code <= 0 || name.isEmpty() || rawApk.isEmpty()) return null
                val resolvedApk = resolveRelativeUrl(rawApk, baseManifestUrl) ?: return null
                val rawVideo = extractJsonString(rawJson, "guideVideoUrl")?.trim().orEmpty()
                val resolvedVideo = if (rawVideo.isNotEmpty()) resolveRelativeUrl(rawVideo, baseManifestUrl) else null
                val changelog = extractJsonString(rawJson, "changelog")?.trim()
                    .takeUnless { it.isNullOrEmpty() } ?: "优化界面视觉与蓝牙连接稳定性"
                val sha256 = extractJsonString(rawJson, "sha256")?.trim()?.ifEmpty { null }
                UpdateManifest(
                    versionCode = code,
                    versionName = name,
                    apkUrl = resolvedApk,
                    changelog = changelog,
                    sha256 = sha256,
                    guideVideoUrl = resolvedVideo,
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun resolveRelativeUrl(raw: String, baseUrl: String): String? {
            return if (raw.startsWith("http://") || raw.startsWith("https://")) {
                raw
            } else if (baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
                URL(URL(baseUrl), raw).toString()
            } else {
                null
            }
        }

        private fun extractJsonInt(json: String, key: String): Int? {
            val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(-?\\d+)")
            return regex.find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        private fun extractJsonString(json: String, key: String): String? {
            val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
            val raw = regex.find(json)?.groupValues?.getOrNull(1) ?: return null
            return raw
                .replace("\\n", "\n")
                .replace("\\r", "")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\/", "/")
        }
    }
}
