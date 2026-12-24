package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Gen2WatchfaceStudioTest {

    @Test
    fun buildVietQrPayload_staticQrHasValidEmvStructureAndCrc() {
        val payload = Gen2WatchfaceStudio.buildVietQrPayload(
            bankBin = "970422",
            accountNumber = "0987 654 321"
        )
        assertTrue(payload.startsWith("000201010211")) // Static QR (11)
        assertTrue(payload.contains("A000000727"))
        assertTrue(payload.contains("970422"))
        assertTrue(payload.contains("0987654321"))
        assertTrue(payload.contains("53037045802VN")) // Currency VND directly followed by VN (no Tag 54 amount)
        // Verify CRC16-CCITT tag 6304 + 4 hex chars
        val crcTagIdx = payload.length - 8
        assertEquals("6304", payload.substring(crcTagIdx, crcTagIdx + 4))
        val crcHex = payload.substring(payload.length - 4)
        assertTrue(Regex("^[0-9A-F]{4}$").matches(crcHex))
    }

    @Test
    fun buildVietQrPayload_dynamicQrIncludesAmountAndAsciiMemo() {
        val payload = Gen2WatchfaceStudio.buildVietQrPayload(
            bankBin = "970436",
            accountNumber = "123456789",
            amountVnd = "50,000 VND",
            memo = "Cà phê sáng ĐN"
        )
        assertTrue(payload.startsWith("000201010212")) // Dynamic QR (12)
        assertTrue(payload.contains("540550000")) // Tag 54, length 05, value 50000
        assertTrue(payload.contains("Ca phe sang DN"))
    }

    @Test
    fun buildWifiQrPayload_escapesSpecialCharsAndHandlesOpenWifi() {
        val wpa = Gen2WatchfaceStudio.buildWifiQrPayload("My;Home:WiFi", "p@ss,word\\1")
        assertEquals("WIFI:T:WPA;S:My\\;Home\\:WiFi;P:p@ss\\,word\\\\1;;", wpa)

        val open = Gen2WatchfaceStudio.buildWifiQrPayload("CafeFree", "")
        assertEquals("WIFI:T:nopass;S:CafeFree;P:;;", open)
    }

    @Test
    fun vnBanksList_hasUniqueValidSixDigitBins() {
        assertTrue(Gen2WatchfaceStudio.VN_BANKS.size >= 20)
        val bins = Gen2WatchfaceStudio.VN_BANKS.map { it.bin }
        assertEquals(bins.size, bins.toSet().size)
        assertTrue(bins.all { Regex("^\\d{6}$").matches(it) })
    }
}
