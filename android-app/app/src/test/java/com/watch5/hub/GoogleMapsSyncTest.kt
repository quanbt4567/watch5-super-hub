package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoogleMapsSyncTest {

    @Before
    fun setup() {
        WatchHubEngine.resetForTest()
        WatchHubEngine.selectMode(WatchMode.NAVIGATION, announce = false)
    }

    @Test
    fun parseGoogleMapsExtras_parsesRealEmptyTitleHyperOsMapsNotification() {
        val parsed = MusicNotificationListener.parseGoogleMapsExtras(
            title = "",
            text = "Đi về hướng Tây Bắc",
            subText = "10 giờ 41 phút · 706 km · Dự kiến 17:51",
            bigText = null,
            isOngoing = true
        )
        assertNotNull(parsed)
        assertEquals("Đi về hướng Tây Bắc", parsed!!.instruction)
        assertEquals("Đi về hướng Tây Bắc", parsed.detail)
        assertEquals("10 giờ 41 phút · 706 km · Dự kiến 17:51", parsed.etaSub)
    }

    @Test
    fun parseGoogleMapsExtras_parsesVietnameseNavigationCard() {
        val parsed = MusicNotificationListener.parseGoogleMapsExtras(
            title = "200 m",
            text = "Rẽ phải vào đường Nguyễn Văn Linh",
            subText = "12 phút • 4,2 km • 07:15",
            bigText = null,
            isOngoing = true
        )
        assertNotNull(parsed)
        assertEquals("200 m — Rẽ phải vào đường Nguyễn Văn Linh", parsed!!.instruction)
        assertEquals("Rẽ phải vào đường Nguyễn Văn Linh", parsed.detail)
        assertEquals("12 phút • 4,2 km • 07:15", parsed.etaSub)
    }

    @Test
    fun parseGoogleMapsExtras_ignoresNonOngoingAndOfflineMapDownloads() {
        assertNull(
            MusicNotificationListener.parseGoogleMapsExtras(
                title = "Đánh giá quán cà phê",
                text = "Chia sẻ trải nghiệm của bạn",
                subText = null,
                bigText = null,
                isOngoing = false
            )
        )
        assertNull(
            MusicNotificationListener.parseGoogleMapsExtras(
                title = "Đang tải xuống bản đồ ngoại tuyến",
                text = "Đà Nẵng 45%",
                subText = null,
                bigText = null,
                isOngoing = true
            )
        )
    }

    @Test
    fun liveSync_updatesWatchDisplayAndDebouncesSameTurnWhileAlertingNewTurns() {
        val alerts = mutableListOf<Pair<String, String>>()
        WatchHubEngine.onWatchNotificationRequest = { t, b -> alerts.add(t to b) }

        // First turn -> immediate alert
        WatchHubEngine.onGoogleMapsNotificationUpdate(
            primary = "350 m — Rẽ phải vào Lê Duẩn",
            detail = "Rẽ phải vào Lê Duẩn",
            etaSub = "8 phút • 2,4 km",
            nowMs = 1_000L
        )
        assertTrue(WatchHubEngine.gmapsLiveActive)
        assertEquals(1, alerts.size)
        val disp = WatchHubEngine.getDisplay()
        assertEquals("GMAPS LIVE", disp.modeTag)
        assertTrue(disp.title.contains("Re phai vao Le Duan"))

        // Same turn distance countdown 3s later -> NO spam alert!
        WatchHubEngine.onGoogleMapsNotificationUpdate(
            primary = "250 m — Rẽ phải vào Lê Duẩn",
            detail = "Rẽ phải vào Lê Duẩn",
            etaSub = "7 phút • 2,3 km",
            nowMs = 4_000L
        )
        assertEquals(1, alerts.size)

        // New turn instruction 2s later -> immediate alert!
        WatchHubEngine.onGoogleMapsNotificationUpdate(
            primary = "120 m — Rẽ trái vào Trần Phú",
            detail = "Rẽ trái vào Trần Phú",
            etaSub = "6 phút • 2,0 km",
            nowMs = 6_000L
        )
        assertEquals(2, alerts.size)
        assertTrue(alerts.last().second.contains("Trần Phú"))

        // Same turn after 16s cooldown -> periodic refresh alert
        WatchHubEngine.onGoogleMapsNotificationUpdate(
            primary = "40 m — Rẽ trái vào Trần Phú",
            detail = "Rẽ trái vào Trần Phú",
            etaSub = "5 phút • 1,9 km",
            nowMs = 22_500L
        )
        assertEquals(3, alerts.size)
    }

    @Test
    fun liveSync_centerButtonRepeatsCurrentTurnAndStopClearsState() {
        val alerts = mutableListOf<String>()
        WatchHubEngine.onWatchNotificationRequest = { _, b -> alerts.add(b) }

        WatchHubEngine.onGoogleMapsNotificationUpdate(
            primary = "150 m — Vào vòng xoay",
            detail = "Vào vòng xoay",
            etaSub = "4 phút • 1,1 km",
            nowMs = 10_000L
        )
        assertEquals(1, alerts.size)

        WatchHubEngine.handleButton("center", "watch")
        assertEquals(2, alerts.size)
        assertTrue(alerts.last().contains("Vào vòng xoay"))

        WatchHubEngine.onGoogleMapsNavigationStopped()
        assertFalse(WatchHubEngine.gmapsLiveActive)
        assertEquals("CHI DUONG", WatchHubEngine.getDisplay().modeTag)
    }

    @Test
    fun liveSync_disabledIgnoresIncomingMapsUpdates() {
        WatchHubEngine.setGoogleMapsLiveSync(false)
        WatchHubEngine.onGoogleMapsNotificationUpdate(
            primary = "100 m — Rẽ trái",
            detail = "Rẽ trái",
            etaSub = "3 phút",
            nowMs = 10_000L
        )
        assertFalse(WatchHubEngine.gmapsLiveActive)
    }
}
