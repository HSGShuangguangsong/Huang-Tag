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
        val info = JSONObject(fetch(url, 8192).toString(Charsets.UTF_8))
        require(info.getString("format") == "HTF1" && info.getString("board") == "HT11" &&
            info.getString("chip") == "CH592F") { "该清单与 R1.1 标签不匹配" }
        val size = info.getInt("size")
        require(size in 1..FirmwareBundle.MAX) { "清单文件大小无效" }
        stage("正在下载并校验签名")
        val bytes = fetch(FirmwareEndpoint.file(url, info.getString("url")), size)
        val bundle = FirmwareBundle.verify(bytes, key)
        require(bundle.bytes == size && info.getString("sha256").equals(bundle.sha256, true) &&
            bundle.versionCode == info.getInt("versionCode") && bundle.version == info.getString("versionName")) {
            "签名包与清单不一致，请重新下载"
        }
        return bundle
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
