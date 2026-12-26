package com.huangtag.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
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

/**
 * Huang-Tag GitHub 云端 / 局域网实时自更新器（纯标准库，零额外依赖）。
 *
 * - 默认直连 GitHub 仓库：https://github.com/HSGShuangguangsong/Huang-Tag
 * - 自动多线路兜底：若国内移动网络直连 raw.githubusercontent.com 超时，自动切换加速镜像与 jsDelivr CDN，
 *   确保手机端在 4G/5G/Wi-Fi 下点击「检查更新」都能快速拉取最新 APK、校验 SHA-256 并覆盖安装！
 */
class AppCloudUpdater(private val context: Context) {
    private val prefs = context.getSharedPreferences("huang_tag_updater_v2", Context.MODE_PRIVATE)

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
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "2.3"
        } catch (_: Exception) {
            "2.3"
        }
    }

    suspend fun checkForUpdate(manifestUrl: String): AppUpdateState = withContext(Dispatchers.IO) {
        val trimmed = manifestUrl.trim()
        if (trimmed.isEmpty() || (!trimmed.startsWith("http://") && !trimmed.startsWith("https://"))) {
            return@withContext AppUpdateState.Error("请先填写有效的云端或局域网 update_manifest.json 链接（http/https）")
        }
        saveManifestUrl(trimmed)

        val candidates = buildCandidateUrls(trimmed)
        var lastError = "网络连接超时，请检查网络后重试"

        for (candidate in candidates) {
            try {
                // 追加时间戳避免 CDN/代理缓存旧清单，保证推送 GitHub 后手机端实时感知更新
                val freshUrl = appendCacheBuster(candidate)
                val conn = (URL(freshUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7_500
                    readTimeout = 8_500
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Cache-Control", "no-cache")
                    setRequestProperty("User-Agent", "Huang-Tag-Android/${currentVersionName()}")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    lastError = "云端响应异常 (HTTP $code)"
                    continue
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()

                // 解析时以原始 trimmed 为基准 URL，确保后续下载 APK 同样支持多线路兜底
                val manifest = parseManifestJson(body, trimmed)
                if (manifest == null) {
                    lastError = "更新清单 JSON 格式无效"
                    continue
                }

                return@withContext if (manifest.versionCode > currentVersionCode()) {
                    AppUpdateState.Available(manifest)
                } else {
                    AppUpdateState.UpToDate(currentVersionName())
                }
            } catch (e: Exception) {
                lastError = e.message ?: "网络连接超时"
            }
        }
        AppUpdateState.Error("检查云端更新失败：$lastError")
    }

    suspend fun downloadApk(
        manifest: UpdateManifest,
        onProgress: (AppUpdateState.Downloading) -> Unit,
    ): AppUpdateState = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, "Huang-Tag-update.apk")
        val candidates = buildCandidateUrls(manifest.apkUrl)
        var lastError = "下载连接中断"

        for (candidate in candidates) {
            try {
                if (outFile.exists()) outFile.delete()
                val conn = (URL(candidate).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 25_000
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Huang-Tag-Android/${currentVersionName()}")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    lastError = "下载安装包失败 (HTTP $code)"
                    continue
                }

                val totalBytes = conn.contentLengthLong.coerceAtLeast(0L)
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastEmitMs = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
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
                conn.disconnect()

                // 防止代理节点返回 HTML 错误页而非真实 APK（APK 本质是 ZIP，至少 > 100KB 且以 'PK' 开头）
                if (outFile.length() < 100_000L) {
                    outFile.delete()
                    lastError = "镜像节点返回文件不完整，尝试切换线路..."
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

                return@withContext AppUpdateState.ReadyToInstall(outFile.absolutePath, manifest)
            } catch (e: Exception) {
                lastError = e.message ?: "下载超时"
            }
        }
        AppUpdateState.Error("下载更新失败：$lastError")
    }

    /** 拉起系统安装包安装程序（兼容 Android 8~16 / 荣耀 / 鸿蒙 / 三星 / 小米）。 */
    fun launchInstaller(apkPath: String): String? {
        val file = File(apkPath)
        if (!file.exists()) return "安装包缓存已清理，请重新下载"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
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
        const val DEFAULT_GITHUB_MANIFEST_URL =
            "https://raw.githubusercontent.com/HSGShuangguangsong/Huang-Tag/main/code/android/update_manifest.json"

        /**
         * 若链接指向 GitHub Raw，自动构造多条国内外高速兜底线路，确保国内直连稳定可用。
         */
        fun buildCandidateUrls(primaryUrl: String): List<String> {
            val clean = primaryUrl.trim()
            val list = LinkedHashSet<String>()
            list.add(clean)
            val rawPrefix = "https://raw.githubusercontent.com/"
            if (clean.startsWith(rawPrefix)) {
                val rest = clean.removePrefix(rawPrefix)
                // 国内高速 GitHub 代理镜像
                list.add("https://ghfast.top/$clean")
                list.add("https://gh-proxy.com/$clean")
                // jsDelivr 全球 + 亚太 CDN（格式：owner/repo/branch/path -> owner/repo@branch/path）
                val parts = rest.split("/", limit = 4)
                if (parts.size == 4) {
                    val (owner, repo, branch, path) = parts
                    list.add("https://cdn.jsdelivr.net/gh/$owner/$repo@$branch/$path")
                }
            }
            return list.toList()
        }

        private fun appendCacheBuster(url: String): String {
            val sep = if (url.contains("?")) "&" else "?"
            return "${url}${sep}_t=${System.currentTimeMillis() / 1000L}"
        }

        /**
         * 解析云端 JSON 清单（纯 Kotlin 解析，兼容所有 Android 机型与本地 JVM 单测）；
         * 支持相对路径 apkUrl（自动相对 manifestUrl 拼接）。
         */
        fun parseManifestJson(rawJson: String, baseManifestUrl: String = ""): UpdateManifest? {
            return try {
                val code = extractJsonInt(rawJson, "versionCode") ?: return null
                val name = extractJsonString(rawJson, "versionName")?.trim().orEmpty()
                val rawApk = extractJsonString(rawJson, "apkUrl")?.trim().orEmpty()
                if (code <= 0 || name.isEmpty() || rawApk.isEmpty()) return null
                val resolvedApk = if (rawApk.startsWith("http://") || rawApk.startsWith("https://")) {
                    rawApk
                } else if (baseManifestUrl.startsWith("http://") || baseManifestUrl.startsWith("https://")) {
                    URL(URL(baseManifestUrl), rawApk).toString()
                } else {
                    return null
                }
                val changelog = extractJsonString(rawJson, "changelog")?.trim()
                    .takeUnless { it.isNullOrEmpty() } ?: "优化界面视觉与蓝牙连接稳定性"
                val sha256 = extractJsonString(rawJson, "sha256")?.trim()?.ifEmpty { null }
                UpdateManifest(
                    versionCode = code,
                    versionName = name,
                    apkUrl = resolvedApk,
                    changelog = changelog,
                    sha256 = sha256,
                )
            } catch (_: Exception) {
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
