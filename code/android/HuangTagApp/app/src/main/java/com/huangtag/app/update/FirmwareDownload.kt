package com.huangtag.app.update

import com.huangtag.app.data.FirmwareBundle
import com.huangtag.app.data.FirmwareEndpoint
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONObject

/** The same bounded downloader is used by the Android app and host integration tests. */
class FirmwareDownload(private val key: ByteArray) {
    fun download(raw: String, stage: (String) -> Unit): FirmwareBundle {
        val url = FirmwareEndpoint.checked(raw)
        stage("正在检查标签固件")
        val (activeManifestUri, manifestBytes) = fetchWithChinaMirrors(url, 8192)
        val info = JSONObject(manifestBytes.toString(Charsets.UTF_8))
        require(info.getString("format") == "HTF1" && info.getString("board") == "HT11" &&
            info.getString("chip") == "CH592F") { "该清单与 R1.1 标签不匹配" }
        val size = info.getInt("size")
        require(size in 1..FirmwareBundle.MAX) { "清单文件大小无效" }
        stage("正在下载并校验签名")
        val binFileName = info.getString("url")
        // Verify filename safety against the original URI first, then fetch via the reachable mirror (with fallback).
        val primaryBinUri = FirmwareEndpoint.file(url, binFileName)
        val preferredBinUri = FirmwareEndpoint.file(activeManifestUri, binFileName)
        val (_, bytes) = fetchWithChinaMirrors(primaryBinUri, size, preferredFirst = preferredBinUri)
        val bundle = FirmwareBundle.verify(bytes, key)
        require(bundle.bytes == size && info.getString("sha256").equals(bundle.sha256, true) &&
            bundle.versionCode == info.getInt("versionCode") && bundle.version == info.getString("versionName")) {
            "签名包与清单不一致，请重新下载"
        }
        return bundle
    }

    /**
     * 国内免代理自动加速：当固件源位于 raw.githubusercontent.com 时，自动按国内实测直通 HTTPS 节点
     * （testingcf.jsdelivr / gcore.jsdelivr / gh-proxy / jsd.onmicrosoft -> 原源）依次尝试；
     * 所有节点仍严格禁止重定向并经 ECDSA P-256 公钥 + SHA-256 双重验签。
     * 局域网/自定义地址仅直连目标 URI，不做任何改写。
     */
    private fun fetchWithChinaMirrors(primary: URI, maxBytes: Int, preferredFirst: URI? = null): Pair<URI, ByteArray> {
        val candidates = buildMirrorUris(primary, preferredFirst)
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                return candidate to fetch(candidate, maxBytes)
            } catch (e: Exception) {
                lastError = e
                if (candidates.size == 1) throw e
            }
        }
        throw lastError ?: IllegalStateException("暂时无法连接标签固件服务器，请检查网络或改用本地文件")
    }

    private fun buildMirrorUris(primary: URI, preferredFirst: URI?): List<URI> {
        val list = LinkedHashSet<URI>()
        if (preferredFirst != null && preferredFirst.scheme == "https") {
            list.add(preferredFirst)
        }
        val clean = primary.toASCIIString()
        val rawPrefix = "https://raw.githubusercontent.com/"
        if (clean.startsWith(rawPrefix)) {
            val rest = clean.removePrefix(rawPrefix)
            val parts = rest.split("/", limit = 4)
            if (parts.size == 4) {
                val (owner, repo, branch, path) = parts
                val jsdPath = "gh/$owner/$repo@$branch/$path"
                list.add(URI("https://testingcf.jsdelivr.net/$jsdPath"))
                list.add(URI("https://gcore.jsdelivr.net/$jsdPath"))
                list.add(URI("https://gh-proxy.com/$clean"))
                list.add(URI("https://jsd.onmicrosoft.cn/$jsdPath"))
            }
        }
        list.add(primary)
        return list.toList()
    }

    private fun fetch(uri: URI, maxBytes: Int): ByteArray {
        val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 12000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            val status = conn.responseCode
            if (status == 404) error("该地址还没有发布标签固件，可改用局域网或本地文件")
            check(status == 200) { "下载失败，服务器返回 $status" }
            require(conn.contentLengthLong <= maxBytes) { "服务器文件过大" }
            return conn.inputStream.use { FirmwareBundle.readBounded(it, maxBytes) }
        } finally {
            conn.disconnect()
        }
    }
}
