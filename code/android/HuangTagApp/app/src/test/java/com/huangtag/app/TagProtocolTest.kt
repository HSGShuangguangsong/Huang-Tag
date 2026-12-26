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
        assertArrayEquals(byteArrayOf(4, 120, 0xDC.toByte(), 0x0F), cmdTuned)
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
    }

    @Test
    fun wchOtaCommands_encodeCorrectLittleEndianHeaders() {
        val erase = TagProtocol.buildOtaEraseCmd(0x00038000, 12)
        assertArrayEquals(
            byteArrayOf(TagProtocol.CMD_IAP_ERASE, 0x02, 0x00, 0x38, 0x0C, 0x00),
            erase,
        )
        val prom = TagProtocol.buildOtaProgramCmd(0x00038010, byteArrayOf(0xAA.toByte(), 0xBB.toByte()))
        assertArrayEquals(
            byteArrayOf(TagProtocol.CMD_IAP_PROM, 0x02, 0x01, 0x38, 0xAA.toByte(), 0xBB.toByte()),
            prom,
        )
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

        val routes = AppCloudUpdater.buildCandidateUrls(AppCloudUpdater.DEFAULT_GITHUB_MANIFEST_URL)
        assertTrue(routes.size >= 4)
        assertEquals(AppCloudUpdater.DEFAULT_GITHUB_MANIFEST_URL, routes[0])
        assertTrue(routes.any { it.contains("cdn.jsdelivr.net/gh/HSGShuangguangsong/Huang-Tag@main/code/android/update_manifest.json") })
    }
}
