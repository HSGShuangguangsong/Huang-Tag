package com.huangtag.app.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigInteger
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** 只接受本项目发布密钥签过的 R1.1 双槽包。USB HEX、APK 和单槽裸镜像均不能进入刷写流程。 */
class FirmwareBundle private constructor(
    val versionCode: Int,
    val bytes: Int,
    val sha256: String,
    private val slots: Map<Int, Image>,
) {
    class Image(val base: Int, val header: ByteArray, val data: ByteArray)
    val version get() = "${versionCode ushr 8}.${versionCode and 255}"
    fun forTarget(base: Int) = slots[base] ?: error("标签返回了未知的写入区域")

    fun isNewerThan(current: String): Boolean {
        val fields = current.split('.').mapNotNull { it.toIntOrNull() }
        require(fields.size == 2 && fields.all { it in 0..255 } &&
            current == "${fields[0]}.${fields[1]}") { "请先连接标签并读取版本" }
        return versionCode > fields[0] * 256 + fields[1]
    }
    fun checkUpgrade(current: String, mv: Int) {
        check(isNewerThan(current)) { "当前为 $current，此包版本 $version 无需升级" }
        check(mv in 2800..3600) { "电压不足或读数异常。请更换电池后重试" }
    }

    companion object {
        const val HEADER = 128
        const val MAX = 2 * (TagProtocol.OTA_MAX_IMAGE_BYTES + HEADER)
        fun readBounded(input: InputStream, limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (true) {
                val n = input.read(buf)
                if (n < 0) return out.toByteArray()
                require(n > 0 && n <= limit - out.size()) { "文件过大或读取失败" }
                out.write(buf, 0, n)
            }
        }
        private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
        private fun derSignature(header: ByteArray): ByteArray {
            fun integer(offset: Int): ByteArray {
                val x = BigInteger(1, header.copyOfRange(offset, offset + 32)).toByteArray()
                return byteArrayOf(2, x.size.toByte()) + x
            }
            val sig = integer(64) + integer(96)
            return byteArrayOf(0x30, sig.size.toByte()) + sig
        }

        fun verify(bytes: ByteArray, derKey: ByteArray): FirmwareBundle {
            require(bytes.size in 2 * (HEADER + TagProtocol.OTA_MIN_IMAGE_BYTES)..MAX) { "请选择标签固件 .bin 文件" }
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(derKey))
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val images = linkedMapOf<Int, Image>()
            var ver = 0
            for (base in intArrayOf(TagProtocol.OTA_IMAGE_A_BASE_ADDR, TagProtocol.OTA_IMAGE_B_BASE_ADDR)) {
                require(buffer.remaining() >= HEADER) { "固件包不完整" }
                val header = ByteArray(HEADER).also { buffer.get(it) }
                val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                require(String(header, 0, 8, Charsets.US_ASCII) == "HTF1HT11" && fields.getInt(8) == base &&
                    String(header, 24, 8, Charsets.US_ASCII) == "CH592F\u0000\u0000" && fields.getInt(20) == 0x10001
                ) { "仅支持 Huang-Tag R1.1 的签名固件包" }
                val n = fields.getInt(12)
                val version = fields.getInt(16)
                require(n in TagProtocol.OTA_MIN_IMAGE_BYTES..TagProtocol.OTA_MAX_IMAGE_BYTES &&
                    n % 16 == 0 && buffer.remaining() >= n && version in 256..65535 &&
                    (ver == 0 || version == ver)) { "固件长度或版本不一致" }
                val verifier = Signature.getInstance("SHA256withECDSA")
                verifier.initVerify(key)
                verifier.update(header, 0, 64)
                require(verifier.verify(derSignature(header))) { "签名无效，已阻止升级" }
                val data = ByteArray(n).also { buffer.get(it) }
                require(MessageDigest.isEqual(header.copyOfRange(32, 64), digest(data))) { "文件内容损坏，请重新下载" }
                images[base] = Image(base, header, data)
                ver = version
            }
            require(!buffer.hasRemaining()) { "固件尾部存在多余数据" }
            return FirmwareBundle(ver, bytes.size, digest(bytes).joinToString("") { "%02x".format(it) }, images)
        }
    }
}

object FirmwareEndpoint {
    // 仅允许 HTTPS 或直连本地电脑的私有 IPv4。固件始终需要签名，下载不接受重定向。
    fun checked(raw: String): URI {
        val url = URI(raw.trim())
        val host = requireNotNull(url.host) { "地址缺少主机名" }
        val octets = host.split('.').mapNotNull { it.toIntOrNull() }
        val local = octets.size == 4 && octets.joinToString(".") == host && octets.all { it in 0..255 } &&
            (octets[0] in setOf(10, 127) || octets[0] == 192 && octets[1] == 168 ||
                octets[0] == 172 && octets[1] in 16..31)
        require((url.scheme == "https" || url.scheme == "http" && local) && url.userInfo == null &&
            url.fragment == null && (url.port == -1 || url.port in 1..65535) &&
            url.path?.endsWith(".json") == true) { "请输入 HTTPS 清单地址，或同一 Wi-Fi 下电脑的局域网清单地址" }
        return url
    }
    fun file(manifest: URI, filename: String): URI {
        require(Regex("[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,96}\\.bin").matches(filename)) { "固件必须与清单同目录" }
        return manifest.resolve(filename)
    }
}
