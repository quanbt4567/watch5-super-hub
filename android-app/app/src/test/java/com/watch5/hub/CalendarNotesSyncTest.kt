package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar

class CalendarNotesSyncTest {

    @Before
    fun setup() {
        WatchHubEngine.resetForTest()
    }

    private fun epochOf(year: Int, month1Based: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            clear()
            set(year, month1Based - 1, day, hour, minute, 0)
        }.timeInMillis
    }

    @Test
    fun formatFullDateTime_formatsVietnameseWeekdayDateAndTime() {
        // 2026-12-25 is Friday (Thứ 6 = T6)
        val ms = epochOf(2026, 12, 25, 8, 30)
        assertEquals("T6 25/12 • 08:30", WatchHubEngine.formatFullDateTime(ms, includeYear = false))
        assertEquals("T6 25/12/2026 • 08:30", WatchHubEngine.formatFullDateTime(ms, includeYear = true))
        assertEquals("25/12 08:30", WatchHubEngine.formatCompactDateTime(ms))
    }

    @Test
    fun formatEventDateTimeRange_sameDayMultiDayAndAllDay() {
        val start = epochOf(2026, 12, 25, 8, 30)
        val endSame = epochOf(2026, 12, 25, 10, 0)
        val endNextDay = epochOf(2026, 12, 26, 17, 15)

        assertEquals(
            "T6 25/12 • 08:30–10:00",
            WatchHubEngine.formatEventDateTimeRange(start, endSame, allDay = false, showEndTime = true, includeYear = false)
        )
        assertEquals(
            "T6 25/12 • 08:30",
            WatchHubEngine.formatEventDateTimeRange(start, endSame, allDay = false, showEndTime = false, includeYear = false)
        )
        assertEquals(
            "T6 25/12/2026 • Cả ngày",
            WatchHubEngine.formatEventDateTimeRange(start, endSame, allDay = true, showEndTime = true, includeYear = true)
        )
        assertEquals(
            "T6 25/12 08:30 → T7 26/12 17:15",
            WatchHubEngine.formatEventDateTimeRange(start, endNextDay, allDay = false, showEndTime = true, includeYear = false)
        )
    }

    @Test
    fun parseVietnameseDateTime_parsesAllSupportedFormats() {
        val baseNow = epochOf(2026, 12, 25, 6, 0)

        val full = WatchHubEngine.parseVietnameseDateTime("26/12/2026 14:30", baseNow)
        assertEquals(epochOf(2026, 12, 26, 14, 30), full)

        val shortDateTime = WatchHubEngine.parseVietnameseDateTime("28/12 09:15", baseNow)
        assertEquals(epochOf(2026, 12, 28, 9, 15), shortDateTime)

        val dateOnly = WatchHubEngine.parseVietnameseDateTime("30/12", baseNow)
        assertEquals(epochOf(2026, 12, 30, 9, 0), dateOnly)

        val timeOnly = WatchHubEngine.parseVietnameseDateTime("19:45", baseNow)
        assertEquals(epochOf(2026, 12, 25, 19, 45), timeOnly)

        assertEquals(0L, WatchHubEngine.parseVietnameseDateTime("99/99 25:70", baseNow))
        assertEquals(0L, WatchHubEngine.parseVietnameseDateTime("không phải ngày", baseNow))
    }

    @Test
    fun notesCrudPinDoneAndFiltersWorkCorrectly() {
        val t1 = epochOf(2026, 12, 25, 7, 0)
        val t2 = epochOf(2026, 12, 25, 8, 0)
        val due = epochOf(2026, 12, 26, 14, 0)

        val n1 = WatchHubEngine.addOrUpdateNote("Mua đồ", "Sữa + Bánh mì", "Cá nhân", pinned = false, dueAtMs = 0L, nowMs = t1)
        val n2 = WatchHubEngine.addOrUpdateNote("Nộp báo cáo", "Gửi slide cho nhóm", "Công việc", pinned = true, dueAtMs = due, nowMs = t2)

        // Pinned note sorts first
        assertEquals(n2.id, WatchHubEngine.hubNotes.first().id)

        // Filter pinned only
        WatchHubEngine.saveCalendarNotesPrefs(filter = "pinned")
        val pinnedItems = WatchHubEngine.getCombinedAgendaItems()
        assertEquals(1, pinnedItems.size)
        assertTrue(pinnedItems[0].headerDateTime.contains("26/12 • 14:00"))

        // Toggle done pushes note to bottom
        WatchHubEngine.toggleNoteDone(n2.id)
        assertTrue(WatchHubEngine.hubNotes.find { it.id == n2.id }!!.done)
        assertEquals(n1.id, WatchHubEngine.hubNotes.first().id)

        // Delete
        WatchHubEngine.deleteNote(n1.id)
        assertEquals(1, WatchHubEngine.hubNotes.size)
    }

    @Test
    fun calendarAndNotes_threeButtonNavigationAndNtfyPush() {
        WatchHubEngine.comboMenuEnabled = false
        WatchHubEngine.selectMode(WatchMode.CALENDAR_NOTES, announce = false)
        val evStart = epochOf(2026, 12, 25, 9, 0)
        val evEnd = epochOf(2026, 12, 25, 10, 30)
        WatchHubEngine.updateSyncedCalendarEvents(
            listOf(
                SyncedCalendarEvent("ev1", 1L, "Google", "Họp sprint", evStart, evEnd, false, "Phòng 301")
            ),
            syncedAtMs = evStart
        )
        WatchHubEngine.addOrUpdateNote("Ghi chú nhanh", "Kiểm tra máy chủ", "Công việc", nowMs = evStart)

        val items = WatchHubEngine.getCombinedAgendaItems()
        assertEquals(2, items.size)
        assertTrue(items[0].isEvent)
        assertEquals("T6 25/12 • 09:00–10:30", items[0].headerDateTime)

        val disp0 = WatchHubEngine.getDisplay()
        assertEquals("LICH MAY", disp0.modeTag)
        assertTrue(disp0.title.contains("25/12 09:00"))

        // Next -> Note
        WatchHubEngine.handleButton("next", "watch")
        assertEquals(1, WatchHubEngine.calNotesIdx)
        assertEquals("GHI CHU", WatchHubEngine.getDisplay().modeTag)

        // Center -> Pushes full dated/timed details
        var pushedTitle = ""
        var pushedBody = ""
        WatchHubEngine.onWatchNotificationRequest = { t, b -> pushedTitle = t; pushedBody = b }
        WatchHubEngine.handleButton("center", "watch")
        assertTrue(pushedTitle.contains("Ghi chú nhanh"))
        assertTrue(pushedBody.contains("25/12"))
    }

    @Test
    fun calendarReminders_fireOnceWithinLeadWindowForBothEventsAndDueNotes() {
        val now = epochOf(2026, 12, 25, 8, 50)
        val evStart = epochOf(2026, 12, 25, 9, 0) // 10 minutes from now (within 15m lead)
        val evEnd = epochOf(2026, 12, 25, 10, 0)
        val farStart = epochOf(2026, 12, 25, 15, 0) // 6 hours from now

        WatchHubEngine.saveCalendarNotesPrefs(syncEnabled = true, remindLeadMin = 15)
        WatchHubEngine.updateSyncedCalendarEvents(
            listOf(
                SyncedCalendarEvent("ev_soon", 1L, "Work", "Daily Standup", evStart, evEnd, false, "Zoom"),
                SyncedCalendarEvent("ev_far", 1L, "Work", "Chiều họp", farStart, farStart + 3600_000L, false)
            ),
            syncedAtMs = now
        )
        WatchHubEngine.addOrUpdateNote("Gọi khách hàng", "Chốt lịch giao", "Công việc", dueAtMs = epochOf(2026, 12, 25, 8, 55), nowMs = now)

        val alerts = mutableListOf<String>()
        WatchHubEngine.onWatchNotificationRequest = { title, body -> alerts.add("$title | $body") }

        val firedFirst = WatchHubEngine.checkCalendarReminders(now)
        assertEquals(2, firedFirst)
        assertEquals(2, alerts.size)
        assertTrue(alerts.any { it.contains("Daily Standup") && it.contains("09:00–10:00") })
        assertTrue(alerts.any { it.contains("Gọi khách hàng") && it.contains("08:55") })

        // Calling again should NOT duplicate alerts
        val firedSecond = WatchHubEngine.checkCalendarReminders(now + 15_000L)
        assertEquals(0, firedSecond)
    }

    @Test
    fun parseMarkdownNoteFile_extractsHeadingChecklistAndTimestamp() {
        val ts = epochOf(2026, 12, 25, 6, 45)
        val openNote = PhoneCalendarNotesSync.parseMarkdownNoteFile(
            "shopping.md",
            "# Danh sách đi chợ\n- [x] Mua rau\n- [ ] Mua cá",
            ts
        )
        assertNotNull(openNote)
        assertEquals("Danh sách đi chợ", openNote!!.title)
        assertFalse(openNote.done)
        assertEquals(ts, openNote.updatedAtMs)

        val doneNote = PhoneCalendarNotesSync.parseMarkdownNoteFile(
            "tasks.txt",
            "- [x] Hoàn thành báo cáo",
            ts
        )
        assertNotNull(doneNote)
        assertEquals("tasks", doneNote!!.title)
        assertTrue(doneNote.done)
    }
}
