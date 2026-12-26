package com.huangtag.app.update

import android.content.Context
import android.net.Uri
import com.huangtag.app.R
import com.huangtag.app.data.FirmwareBundle
import com.huangtag.app.data.FirmwareEndpoint

class TagFirmwareSource(private val context: Context) {
    private val prefs = context.getSharedPreferences("tag_firmware", Context.MODE_PRIVATE)
    val savedUrl: String get() = prefs.getString("manifest", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_URL
    private val key by lazy { context.resources.openRawResource(R.raw.huang_tag_signer).use { it.readBytes() } }

    fun fromFile(uri: Uri): FirmwareBundle {
        val bytes = context.contentResolver.openInputStream(uri)?.use {
            FirmwareBundle.readBounded(it, FirmwareBundle.MAX)
        } ?: error("无法打开固件文件")
        return FirmwareBundle.verify(bytes, key)
    }

    fun download(raw: String, stage: (String) -> Unit): FirmwareBundle {
        val url = FirmwareEndpoint.checked(raw)
        val bundle = FirmwareDownload(key).download(url.toASCIIString(), stage)
        if (url.query == null) prefs.edit().putString("manifest", url.toASCIIString()).apply()
        return bundle
    }

    companion object {
        const val DEFAULT_URL = "https://raw.githubusercontent.com/HSGShuangguangsong/Huang-Tag/main/code/firmware/ch592f_tag/dist/ota/firmware.json"
    }
}
