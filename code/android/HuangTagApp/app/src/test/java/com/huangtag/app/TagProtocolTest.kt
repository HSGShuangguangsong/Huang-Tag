package com.huangtag.app

import com.huangtag.app.data.AppSeason
import com.huangtag.app.data.BuzzerMode
import com.huangtag.app.data.RadarZone
import com.huangtag.app.data.RssiRadarFilter
import com.huangtag.app.data.SeasonPreference
import com.huangtag.app.data.TagCategory
import com.huangtag.app.data.TagProtocol
import com.huangtag.app.update.AppCloudUpdater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagProtocolTest {

    @Test
    fun parseManufacturerData_decodesValidHuangTagFrame() {
        val payload = byteArrayOf(
            0x48, 0x54,
            0x01,
            0x05,
            85.toByte(),
            0x86.toByte(), 0x0B,
            (-59).toByte(),
            0x3A, 0x9F.toByte(),
        )
        val parsed = TagProtocol.parseManufacturerData(payload)
        assertNotNull(parsed)
        parsed!!
        assertEquals(1, parsed.protocolVersion)
        assertTrue(parsed.isRinging)
        assertFalse(parsed.isLowBattery)
        assertTrue(parsed.otaReady)
        assertEquals(85, parsed.batteryPercent)
        assertEquals(2950, parsed.batteryMv)
        assertEquals(-59, parsed.txPowerAt1m)
        assertEquals(0x9F3A, parsed.shortId)
    }

    @Test
    fun parseManufacturerData_flagsLowBatteryWhenPercentBelow20() {
        val payload = byteArrayOf(
            0x48, 0x54,
            0x01,
            0x04, // lowBattery bit not set, but pct = 15%
            15.toByte(),
            0x28, 0x0A, // 2600 mV
            (-59).toByte(),
            0x01, 0x00,
        )
        val parsed = TagProtocol.parseManufacturerData(payload)!!
        assertTrue(parsed.isLowBattery)
        assertEquals(2600, parsed.batteryMv)
    }

    @Test
    fun parseManufacturerData_rejectsForeignMagicOrShortPayload() {
        assertNull(TagProtocol.parseManufacturerData(byteArrayOf(0x00, 0x01, 0x02)))
        assertNull(TagProtocol.parseManufacturerData(ByteArray(10) { 0x00 }))
    }

    @Test
    fun encodeBuzzerCommand_clampsTimeoutAndFrequency() {
        val cmdDefault = TagProtocol.encodeBuzzerCommand(BuzzerMode.FAST, timeoutSec = 30, freqHz = 0)
        assertArrayEquals(byteArrayOf(3, 30, 0, 0), cmdDefault)

        val cmdTuned = TagProtocol.encodeBuzzerCommand(BuzzerMode.RAPID, timeoutSec = 999, freqHz = 4060)
        assertArrayEquals(byteArrayOf(4, 30, 0xDC.toByte(), 0x0F), cmdTuned)
    }

    @Test
    fun parseTelemetry_decodesBatteryAndVersion() {
        val raw = byteArrayOf(0x40, 0x0B, 65, 2, 0xD2.toByte(), 0x0F, 1, 2)
        val tel = TagProtocol.parseTelemetry(raw)
        assertNotNull(tel)
        tel!!
        assertEquals(2880, tel.batteryMv)
        assertEquals(65, tel.batteryPercent)
        assertEquals(BuzzerMode.MEDIUM, tel.buzzerMode)
        assertEquals(4050, tel.resonantFreqHz)
        assertEquals("1.2", tel.firmwareVersion)
    }

    @Test
    fun voltageCurve_matchesCr2032Table() {
        assertEquals(100, TagProtocol.voltageToPercent(3100))
        assertEquals(85, TagProtocol.voltageToPercent(2950))
        assertEquals(45, TagProtocol.voltageToPercent(2800))
        assertEquals(10, TagProtocol.voltageToPercent(2550))
        assertEquals(0, TagProtocol.voltageToPercent(2300))
    }

    @Test
    fun distanceEstimation_isMonotonicWithRssi() {
        val near = TagProtocol.estimateDistanceMeters(-48.0, -59)
        val mid = TagProtocol.estimateDistanceMeters(-65.0, -59)
        val far = TagProtocol.estimateDistanceMeters(-85.0, -59)
        assertTrue(near < mid && mid < far)
        assertEquals(1.0, TagProtocol.estimateDistanceMeters(-59.0, -59), 0.05)
    }

    @Test
    fun radarFilter_appliesHysteresisWithoutChatter() {
        val filter = RssiRadarFilter(alpha = 1.0, hysteresisDb = 3.0)
        assertEquals(RadarZone.FAR, filter.update(-85).second)
        assertEquals(RadarZone.FAR, filter.update(-77).second)
        assertEquals(RadarZone.MEDIUM, filter.update(-75).second)
        assertEquals(RadarZone.MEDIUM, filter.update(-79).second)
        assertEquals(RadarZone.IMMEDIATE, filter.update(-48).second)
    }

    @Test
    fun tagCategory_fallbackWorksCleanly() {
        assertEquals(TagCategory.WALLET, TagCategory.fromCode("wallet"))
        assertEquals(TagCategory.KEYS, TagCategory.fromCode("unknown"))
        assertEquals(TagCategory.BAG, TagCategory.fromWireCode(1))
        assertEquals(TagCategory.KEYS, TagCategory.fromWireCode(99))
    }

    @Test
    fun hardwareAlias_encodesDecodesAndTruncatesUtf8Safely() {
        val encoded = TagProtocol.encodeHardwareAlias("钥匙", TagCategory.KEYS)
        assertEquals(7, encoded.size) // 1B category + 6B UTF-8
        assertEquals(0, encoded[0].toInt())
        val parsed = TagProtocol.parseHardwareAlias(encoded)
        assertNotNull(parsed)
        assertEquals(TagCategory.KEYS, parsed!!.category)
        assertEquals("钥匙", parsed.name)

        // 7 Chinese characters (21 UTF-8 bytes) must truncate cleanly to 6 Chinese characters (18 bytes) without breaking UTF-8.
        val longEncoded = TagProtocol.encodeHardwareAlias("电瓶车备用大门钥匙", TagCategory.BAG)
        assertEquals(19, longEncoded.size)
        val longParsed = TagProtocol.parseHardwareAlias(longEncoded)!!
        assertEquals(TagCategory.BAG, longParsed.category)
        assertEquals("电瓶车备用大", longParsed.name)

        // Clearing alias preserves category and sets name to null.
        val cleared = TagProtocol.encodeHardwareAlias("   ", TagCategory.REMOTE)
        assertEquals(1, cleared.size)
        val parsedCleared = TagProtocol.parseHardwareAlias(cleared)!!
        assertEquals(TagCategory.REMOTE, parsedCleared.category)
        assertNull(parsedCleared.name)

        // Reject out-of-range category, oversize payload, and control characters.
        assertNull(TagProtocol.parseHardwareAlias(byteArrayOf()))
        assertNull(TagProtocol.parseHardwareAlias(byteArrayOf(5, 'A'.code.toByte())))
        assertNull(TagProtocol.parseHardwareAlias(ByteArray(20) { 0x41 }))
        assertNull(TagProtocol.parseHardwareAlias(byteArrayOf(0, 'A'.code.toByte(), 0x00, 'B'.code.toByte())))
    }

    @Test
    fun wchOtaCommands_encodeCorrectLittleEndianHeaders() {
        val erase = TagProtocol.buildOtaEraseCmd(0x00040000, 12)
        assertArrayEquals(
            byteArrayOf(TagProtocol.CMD_IAP_ERASE, 0x02, 0x00, 0x40, 0x0C, 0x00),
            erase,
        )
        val chunk = ByteArray(16) { it.toByte() }
        assertArrayEquals(byteArrayOf(TagProtocol.CMD_IAP_PROM, 16, 1, 0x40) + chunk,
            TagProtocol.buildOtaProgramCmd(0x40010, chunk))
        assertArrayEquals(byteArrayOf(TagProtocol.CMD_IAP_VERIFY, 16, 1, 1) + chunk,
            TagProtocol.buildOtaVerifyCmd(0x1010, chunk))
        assertArrayEquals(byteArrayOf(TagProtocol.CMD_IAP_AUTH, 16, 7, 0) + chunk,
            TagProtocol.buildOtaAuthCmd(112, chunk))
        assertArrayEquals("OTA!".toByteArray(), TagProtocol.OTA_TRIGGER_MAGIC)
        assertArrayEquals(byteArrayOf(0x84.toByte(), 0, 0, 0), TagProtocol.buildOtaInfoCmd())
        assertArrayEquals(byteArrayOf(0x83.toByte(), 0, 0, 0), TagProtocol.buildOtaEndCmd())
    }

    @Test fun nearbyRing_isShortAndDistinctFromAutomaticRadar() {
        assertArrayEquals(byteArrayOf(6, 3, 0xa0.toByte(), 0x0f),
            TagProtocol.encodeBuzzerCommand(BuzzerMode.ALERT_TRIPLE, freqHz = 4000))
        assertEquals(1, TagProtocol.ringTimeout(BuzzerMode.SINGLE_CHIRP))
        assertEquals(30, TagProtocol.ringTimeout(BuzzerMode.MEDIUM))
        assertEquals(0, TagProtocol.encodeBuzzerCommand(BuzzerMode.OFF)[0].toInt())
        val f = RssiRadarFilter()
        f.update(-80)
        assertEquals(-74.0, f.update(-60).first, 1e-6)
    }

    @Test fun rejectsOldLayoutAndUnalignedChunks() {
        for (base in listOf(0, 0x38000, 0x4e000, 0x50000, 0x40001, 0x400f0)) {
            assertTrue(runCatching { TagProtocol.buildOtaProgramCmd(base, ByteArray(32)) }.isFailure)
            assertTrue(runCatching { TagProtocol.buildOtaVerifyCmd(base, ByteArray(32)) }.isFailure)
            assertTrue(runCatching { TagProtocol.buildOtaEraseCmd(base, 1) }.isFailure)
        }
        assertTrue(runCatching { TagProtocol.buildOtaAuthCmd(128, ByteArray(16)) }.isFailure)
    }

    @Test
    fun calendarSeason_mapsAllTwelveMonthsAndPolarityCorrectly() {
        assertEquals(AppSeason.WINTER, AppSeason.fromCalendarMonth(12))
        assertEquals(AppSeason.WINTER, AppSeason.fromCalendarMonth(1))
        assertEquals(AppSeason.WINTER, AppSeason.fromCalendarMonth(2))
        assertFalse(AppSeason.WINTER.isLight)

        assertEquals(AppSeason.SPRING, AppSeason.fromCalendarMonth(3))
        assertEquals(AppSeason.SPRING, AppSeason.fromCalendarMonth(4))
        assertEquals(AppSeason.SPRING, AppSeason.fromCalendarMonth(5))
        assertTrue(AppSeason.SPRING.isLight)

        assertEquals(AppSeason.SUMMER, AppSeason.fromCalendarMonth(6))
        assertEquals(AppSeason.SUMMER, AppSeason.fromCalendarMonth(7))
        assertEquals(AppSeason.SUMMER, AppSeason.fromCalendarMonth(8))
        assertTrue(AppSeason.SUMMER.isLight)

        assertEquals(AppSeason.AUTUMN, AppSeason.fromCalendarMonth(9))
        assertEquals(AppSeason.AUTUMN, AppSeason.fromCalendarMonth(10))
        assertEquals(AppSeason.AUTUMN, AppSeason.fromCalendarMonth(11))
        assertFalse(AppSeason.AUTUMN.isLight)

        assertEquals(SeasonPreference.AUTO, SeasonPreference.fromCode("invalid"))
        assertEquals(AppSeason.SPRING, SeasonPreference.SPRING.resolve())
        assertEquals(AppSeason.WINTER, SeasonPreference.WINTER.resolve())
    }

    @Test
    fun cloudUpdater_parsesAbsoluteAndRelativeManifest() {
        val json = """
            {
              "versionCode": 4,
              "versionName": "2.3-LiquidGlass",
              "apkUrl": "Huang-tag-v2.3.apk",
              "changelog": "优化春季落樱与蓝牙稳定性",
              "sha256": "abcdef1234"
            }
        """.trimIndent()
        val parsed = AppCloudUpdater.parseManifestJson(json, "https://example.com/releases/update_manifest.json")
        assertNotNull(parsed)
        parsed!!
        assertEquals(4, parsed.versionCode)
        assertEquals("2.3-LiquidGlass", parsed.versionName)
        assertEquals("https://example.com/releases/Huang-tag-v2.3.apk", parsed.apkUrl)
        assertEquals("abcdef1234", parsed.sha256)

        val manifestRoutes = AppCloudUpdater.buildCandidateUrls(AppCloudUpdater.DEFAULT_GITHUB_MANIFEST_URL, preferCdnForBinary = false)
        assertTrue(manifestRoutes.size >= 5)
        assertTrue(manifestRoutes[0].startsWith("https://gh-proxy.com/"))
        assertTrue(manifestRoutes.any { it.contains("testingcf.jsdelivr.net/gh/HSGShuangguangsong/Huang-Tag@main/code/android/update_manifest.json") })

        val binaryRoutes = AppCloudUpdater.buildCandidateUrls(AppCloudUpdater.DEFAULT_GUIDE_VIDEO_URL, preferCdnForBinary = true)
        assertTrue(binaryRoutes[0].startsWith("https://testingcf.jsdelivr.net/"))
        assertTrue(binaryRoutes.any { it.startsWith("https://gh-proxy.com/") })
    }
}
