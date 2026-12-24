package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WatchHubEngineModesTest {

    @Before
    fun setup() {
        WatchHubEngine.resetForTest()
    }

    @Test
    fun toWatchText_stripsVietnameseDiacriticsWhenAsciiSafe() {
        WatchHubEngine.asciiSafe = true
        assertEquals("Chi duong den Cho Ben Thanh - Da Nang", WatchHubEngine.toWatchText("Chỉ đường đến Chợ Bến Thành - Đà Nẵng"))
        WatchHubEngine.asciiSafe = false
        assertEquals("Đà Nẵng", WatchHubEngine.toWatchText("Đà Nẵng"))
    }

    @Test
    fun miniOsMenu_opensAfterThreeCenterTapsAndNavigates() {
        WatchHubEngine.selectMode(WatchMode.RPG, announce = false)
        assertFalse(WatchHubEngine.wristMenuOpen)
        repeat(3) { WatchHubEngine.handleButton("center", "test") }
        assertTrue(WatchHubEngine.wristMenuOpen)

        val startIdx = WatchHubEngine.wristMenuIdx
        WatchHubEngine.handleButton("next", "test")
        assertEquals((startIdx + 1) % WatchMode.values().size, WatchHubEngine.wristMenuIdx)

        WatchHubEngine.handleButton("prev", "test")
        assertEquals(startIdx, WatchHubEngine.wristMenuIdx)

        WatchHubEngine.handleButton("center", "test")
        assertFalse(WatchHubEngine.wristMenuOpen)
    }

    @Test
    fun miniOsMenu_doubleCenterModeOpensInTwoTaps() {
        WatchHubEngine.saveMenuTriggerMode("double_center")
        WatchHubEngine.selectMode(WatchMode.RPG, announce = false)
        WatchHubEngine.handleButton("center", "test")
        assertFalse(WatchHubEngine.wristMenuOpen)
        WatchHubEngine.handleButton("center", "test")
        assertTrue(WatchHubEngine.wristMenuOpen)
    }

    @Test
    fun miniOsMenu_requiresFourTapsInMusicPassMode() {
        WatchHubEngine.selectMode(WatchMode.MUSIC_PASS, announce = false)
        repeat(3) { WatchHubEngine.handleButton("center", "test") }
        assertFalse(WatchHubEngine.wristMenuOpen)
        WatchHubEngine.handleButton("center", "test")
        assertTrue(WatchHubEngine.wristMenuOpen)
    }

    @Test
    fun miniOsMenu_comboPrevNextOpensMenuOutsideMusicPass() {
        WatchHubEngine.comboMenuEnabled = true
        WatchHubEngine.selectMode(WatchMode.COUNTER, announce = false)
        WatchHubEngine.handleButton("prev", "test")
        WatchHubEngine.handleButton("next", "test")
        assertTrue(WatchHubEngine.wristMenuOpen)
    }

    @Test
    fun miniOsMenu_comboDisabledInWatchfaceGameMode() {
        WatchHubEngine.comboMenuEnabled = true
        WatchHubEngine.selectMode(WatchMode.WATCHFACE_GAME, announce = false)
        WatchHubEngine.setWatchfaceGameSubMode("dodge")
        WatchHubEngine.startOrRestartDodgeGame()
        WatchHubEngine.handleButton("prev", "test")
        WatchHubEngine.handleButton("next", "test")
        assertFalse(WatchHubEngine.wristMenuOpen)
        assertEquals(1, WatchHubEngine.wfDodgeLane)
    }

    @Test
    fun miniOsMenu_comboDisabledInMusicPassMode() {
        WatchHubEngine.comboMenuEnabled = true
        WatchHubEngine.selectMode(WatchMode.MUSIC_PASS, announce = false)
        WatchHubEngine.handleButton("prev", "test")
        WatchHubEngine.handleButton("next", "test")
        assertFalse(WatchHubEngine.wristMenuOpen)
    }

    @Test
    fun rpg_combatShopAndResetFlow() {
        WatchHubEngine.selectMode(WatchMode.RPG, announce = false)
        val initEnemyHp = WatchHubEngine.rpgEnemyHp
        WatchHubEngine.handleButton("prev", "test") // Attack
        assertTrue(WatchHubEngine.rpgEnemyHp < initEnemyHp)

        // Kill enemy to enter shop
        WatchHubEngine.rpgEnemyHp = 1
        WatchHubEngine.handleButton("prev", "test")
        assertEquals("shop", WatchHubEngine.rpgPhase)
        assertTrue(WatchHubEngine.rpgGold > 0)

        // Advance to floor 2
        WatchHubEngine.handleButton("center", "test")
        assertEquals(2, WatchHubEngine.rpgFloor)
        assertEquals("combat", WatchHubEngine.rpgPhase)

        // Death and restart
        WatchHubEngine.rpgPhase = "dead"
        WatchHubEngine.handleButton("center", "test")
        assertEquals(1, WatchHubEngine.rpgFloor)
        assertEquals("combat", WatchHubEngine.rpgPhase)
    }

    @Test
    fun flashcard_flipMasterAndRequeue() {
        WatchHubEngine.comboMenuEnabled = false
        WatchHubEngine.selectMode(WatchMode.FLASHCARD, announce = false)
        val initialSize = WatchHubEngine.fcQueue.size
        val firstCard = WatchHubEngine.fcQueue.first()

        // Flip card
        WatchHubEngine.handleButton("center", "test")
        assertTrue(WatchHubEngine.fcFlipped)

        // Requeue (prev)
        WatchHubEngine.handleButton("prev", "test")
        assertFalse(WatchHubEngine.fcFlipped)
        assertEquals(initialSize, WatchHubEngine.fcQueue.size)
        assertEquals(firstCard, WatchHubEngine.fcQueue.last())

        // Master (next)
        WatchHubEngine.handleButton("next", "test")
        assertEquals(1, WatchHubEngine.fcMastered)
        assertEquals(initialSize - 1, WatchHubEngine.fcQueue.size)
    }

    @Test
    fun flashcard_twoButtonModeFlipsOnPrev() {
        WatchHubEngine.selectMode(WatchMode.FLASHCARD, announce = false)
        WatchHubEngine.fcPrevFlips = true
        WatchHubEngine.handleButton("prev", "test")
        assertTrue(WatchHubEngine.fcFlipped)
    }

    @Test
    fun scoreboard_incrementUndoAndReset() {
        WatchHubEngine.comboMenuEnabled = false
        WatchHubEngine.selectMode(WatchMode.SCORE, announce = false)
        WatchHubEngine.scoreIsGym = false
        WatchHubEngine.handleButton("prev", "test")
        WatchHubEngine.handleButton("prev", "test")
        WatchHubEngine.handleButton("next", "test")
        assertEquals(2, WatchHubEngine.scoreA)
        assertEquals(1, WatchHubEngine.scoreB)

        // Undo last (B)
        WatchHubEngine.handleButton("center", "test")
        assertEquals(2, WatchHubEngine.scoreA)
        assertEquals(0, WatchHubEngine.scoreB)

        WatchHubEngine.resetScore()
        assertEquals(0, WatchHubEngine.scoreA)
        assertEquals(0, WatchHubEngine.scoreB)
    }

    @Test
    fun gym_restTimerTicksDownAndAlerts() {
        WatchHubEngine.selectMode(WatchMode.SCORE, announce = false)
        WatchHubEngine.scoreIsGym = true
        WatchHubEngine.gymRestDefault = 2
        var alerted = false
        WatchHubEngine.onWatchNotificationRequest = { title, _ ->
            if (title.contains("Gym")) alerted = true
        }
        WatchHubEngine.handleButton("next", "test") // +1 set, starts rest
        assertEquals(1, WatchHubEngine.gymSet)
        assertTrue(WatchHubEngine.gymResting)

        WatchHubEngine.onOneSecondTick()
        assertEquals(1, WatchHubEngine.gymRestRemaining)
        WatchHubEngine.onOneSecondTick()
        assertFalse(WatchHubEngine.gymResting)
        assertTrue(alerted)
    }

    @Test
    fun pomodoro_ticksAndSwitchesPhase() {
        WatchHubEngine.selectMode(WatchMode.POMODORO, announce = false)
        WatchHubEngine.pomoRemainingSec = 2
        WatchHubEngine.pomoRunning = true
        WatchHubEngine.onOneSecondTick()
        assertEquals(1, WatchHubEngine.pomoRemainingSec)
        assertTrue(WatchHubEngine.pomoIsFocus)

        WatchHubEngine.onOneSecondTick()
        assertFalse(WatchHubEngine.pomoIsFocus)
        assertEquals(WatchHubEngine.pomoBreakMin * 60, WatchHubEngine.pomoRemainingSec)
    }

    @Test
    fun speedMath_alwaysGeneratesThreeDistinctNonNegativeChoices() {
        WatchHubEngine.selectMode(WatchMode.SPEED_MATH, announce = false)
        repeat(50) {
            WatchHubEngine.nextMathQuestion()
            assertEquals(3, WatchHubEngine.mathChoices.size)
            assertEquals(3, WatchHubEngine.mathChoices.toSet().size)
            assertTrue(WatchHubEngine.mathCorrectIdx in 0..2)
            assertTrue(WatchHubEngine.mathChoices.all { it >= 0 })
        }
    }

    @Test
    fun speedMath_correctAnswerIncrementsStreakAndWrongResets() {
        WatchHubEngine.selectMode(WatchMode.SPEED_MATH, announce = false)
        val rightBtn = when (WatchHubEngine.mathCorrectIdx) {
            0 -> "prev"
            1 -> "center"
            else -> "next"
        }
        WatchHubEngine.handleButton(rightBtn, "test")
        assertEquals(1, WatchHubEngine.mathStreak)
        assertEquals(1, WatchHubEngine.mathBestStreak)

        val wrongBtn = when ((WatchHubEngine.mathCorrectIdx + 1) % 3) {
            0 -> "prev"
            1 -> "center"
            else -> "next"
        }
        WatchHubEngine.handleButton(wrongBtn, "test")
        assertEquals(0, WatchHubEngine.mathStreak)
        assertEquals(1, WatchHubEngine.mathBestStreak)
    }

    @Test
    fun counter_stepTargetAlertAndCycle() {
        WatchHubEngine.selectMode(WatchMode.COUNTER, announce = false)
        WatchHubEngine.counters.clear()
        WatchHubEngine.counters.add(CounterItem("Nước", 0, 2))
        WatchHubEngine.counters.add(CounterItem("Đọc sách", 0, 5))
        var targetHit = false
        WatchHubEngine.onWatchNotificationRequest = { t, _ -> if (t.contains("mục tiêu")) targetHit = true }

        WatchHubEngine.stepCounter(1)
        assertFalse(targetHit)
        WatchHubEngine.stepCounter(1)
        assertTrue(targetHit)

        // Decrement clamps at 0
        WatchHubEngine.stepCounter(-10)
        assertEquals(0, WatchHubEngine.counters[0].count)

        // Cycle to next counter
        WatchHubEngine.handleButton("next", "test")
        assertEquals(1, WatchHubEngine.counterIdx)
    }

    @Test
    fun reminder_validatesHourAndMinute() {
        assertTrue(WatchHubEngine.addReminder("8:05", "Uống nước", "1 cốc"))
        assertEquals("08:05", WatchHubEngine.reminders.first().time)
        assertFalse(WatchHubEngine.addReminder("24:00", "Bad", ""))
        assertFalse(WatchHubEngine.addReminder("12:60", "Bad", ""))
        assertFalse(WatchHubEngine.addReminder("99:99", "Bad", ""))
        assertFalse(WatchHubEngine.addReminder("abc", "Bad", ""))
        assertEquals(1, WatchHubEngine.reminders.size)
    }

    @Test
    fun teleprompter_navigatesAndWraps() {
        WatchHubEngine.comboMenuEnabled = false
        WatchHubEngine.selectMode(WatchMode.TELEPROMPTER, announce = false)
        WatchHubEngine.saveTeleprompter("Line 1\nLine 2\nLine 3", false)
        assertEquals(0, WatchHubEngine.teleprompterIdx)

        WatchHubEngine.handleButton("prev", "test")
        assertEquals(2, WatchHubEngine.teleprompterIdx)

        WatchHubEngine.handleButton("next", "test")
        assertEquals(0, WatchHubEngine.teleprompterIdx)
    }

    @Test
    fun batteryAlert_hysteresisFiresOnceAndResetsProperly() {
        val alerts = mutableListOf<String>()
        WatchHubEngine.onWatchNotificationRequest = { title, _ -> alerts.add(title) }
        WatchHubEngine.saveBatteryAlertPrefs(true, 90, 15)

        WatchHubEngine.onPhoneBatteryUpdate(90, true)
        WatchHubEngine.onPhoneBatteryUpdate(95, true)
        assertEquals(1, alerts.size)

        // Unplug resets high flag
        WatchHubEngine.onPhoneBatteryUpdate(88, false)
        WatchHubEngine.onPhoneBatteryUpdate(91, true)
        assertEquals(2, alerts.size)

        // Low battery alert once
        WatchHubEngine.onPhoneBatteryUpdate(15, false)
        WatchHubEngine.onPhoneBatteryUpdate(12, false)
        assertEquals(3, alerts.size)
    }

    @Test
    fun parseTimetableJson_handlesMarkdownFenceAndProse() {
        val raw = """
            Đây là kết quả thời khóa biểu của bạn:
            ```json
            [
              {"dow": 2, "h": 7, "m": 30, "subject": "Giải tích 2", "room": "B204"},
              {"dow": 8, "h": 14, "m": 0, "subject": "Lập trình Kotlin", "room": "Lab 3"},
              {"dow": 99, "h": 30, "m": 75, "subject": "Clamped", "room": ""}
            ]
            ```
        """.trimIndent()
        val parsed = WatchHubEngine.parseTimetableJson(raw)
        assertNotNull(parsed)
        assertEquals(3, parsed!!.size)
        assertEquals(2, parsed[0].dayOfWeek)
        assertEquals("Giải tích 2", parsed[0].subject)
        assertEquals("B204", parsed[0].room)
        assertEquals(8, parsed[1].dayOfWeek)
        // Clamped out-of-range values
        assertEquals(8, parsed[2].dayOfWeek)
        assertEquals(23, parsed[2].hour)
        assertEquals(59, parsed[2].minute)
    }

    @Test
    fun parseTimetableJson_returnsNullForNonJsonErrorText() {
        assertNull(WatchHubEngine.parseTimetableJson("Xin lỗi, tôi không thể đọc được ảnh này."))
    }

    @Test
    fun importIcsTimetable_parsesRecurringAndEscapedFields() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            SUMMARY:Giải tích\, Chương 1
            LOCATION:Phòng A1\; Tầng 2
            DTSTART:20261221T073000
            RRULE:FREQ=WEEKLY;BYDAY=MO,WE
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val added = WatchHubEngine.importIcsTimetable(ics)
        assertEquals(2, added)
        assertEquals(2, WatchHubEngine.timetable.size)
        assertEquals("Giải tích, Chương 1", WatchHubEngine.timetable[0].subject)
        assertEquals("Phòng A1; Tầng 2", WatchHubEngine.timetable[0].room)
        assertEquals(2, WatchHubEngine.timetable[0].dayOfWeek)
        assertEquals(4, WatchHubEngine.timetable[1].dayOfWeek)
        assertEquals(7, WatchHubEngine.timetable[0].hour)
        assertEquals(30, WatchHubEngine.timetable[0].minute)
    }

    @Test
    fun dayOfWeekLabel_mapsAllDaysCorrectly() {
        assertEquals("T2", WatchHubEngine.dayOfWeekLabel(2))
        assertEquals("T3", WatchHubEngine.dayOfWeekLabel(3))
        assertEquals("T4", WatchHubEngine.dayOfWeekLabel(4))
        assertEquals("T5", WatchHubEngine.dayOfWeekLabel(5))
        assertEquals("T6", WatchHubEngine.dayOfWeekLabel(6))
        assertEquals("T7", WatchHubEngine.dayOfWeekLabel(7))
        assertEquals("CN", WatchHubEngine.dayOfWeekLabel(8))
    }

    @Test
    fun sseEvents_updateTelemetryHudApprovalAndPages() {
        WatchHubEngine.onSseEvent(
            "telemetry",
            """{"telemetry":{"hostname":"MyPC","cpu":42,"ramPercent":68,"ramUsedGb":10.8,"ramTotalGb":16.0,"batteryPercent":85},"remoteProfile":"scroll"}"""
        )
        assertTrue(WatchHubEngine.pcConnected)
        assertEquals("MyPC", WatchHubEngine.pcHostname)
        assertEquals(42, WatchHubEngine.pcCpu)
        assertEquals(68, WatchHubEngine.pcRamPct)
        assertEquals("Pin 85%", WatchHubEngine.pcBatteryText)
        assertEquals("scroll", WatchHubEngine.pcRemoteProfile)

        WatchHubEngine.onSseEvent(
            "ask_watch",
            """{"id":"req1","question":"Run deploy?","detail":"prod build","left":"No","center":"View","right":"Yes"}"""
        )
        assertNotNull(WatchHubEngine.activeApproval)
        assertEquals("req1", WatchHubEngine.activeApproval?.id)
        assertTrue(WatchHubEngine.getDisplay().isApproval)

        WatchHubEngine.onSseEvent("ask_resolved", """{"id":"req1"}""")
        assertNull(WatchHubEngine.activeApproval)

        WatchHubEngine.onSseEvent(
            "push_pages",
            """{"source":"Agent","pages":[{"title":"P1","artist":"Body1"},{"title":"P2","artist":"Body2"}]}"""
        )
        assertEquals("Agent", WatchHubEngine.feedSource)
        assertEquals(2, WatchHubEngine.feedPages.size)
    }

    @Test
    fun webhook_addCycleAndDelete() {
        WatchHubEngine.comboMenuEnabled = false
        WatchHubEngine.selectMode(WatchMode.WEBHOOK, announce = false)
        WatchHubEngine.addWebhook("Đèn phòng", "http://ha.local/api/light", "POST")
        WatchHubEngine.addWebhook("Quạt", "http://ha.local/api/fan", "POST")
        assertEquals(2, WatchHubEngine.webhooks.size)
        assertEquals(1, WatchHubEngine.webhookIdx)

        WatchHubEngine.handleButton("prev", "test")
        assertEquals(0, WatchHubEngine.webhookIdx)

        WatchHubEngine.deleteWebhook(0)
        assertEquals(1, WatchHubEngine.webhooks.size)
        assertEquals("Quạt", WatchHubEngine.webhooks[0].name)
    }

    @Test
    fun gps_updatesSpeedMaxAndTripAndResets() {
        WatchHubEngine.selectMode(WatchMode.GPS_SPEED, announce = false)
        WatchHubEngine.gpsActive = true
        WatchHubEngine.updateGps(10f, 100f) // 36 km/h, 0.1 km
        assertTrue(WatchHubEngine.gpsHasFix)
        assertEquals(36, WatchHubEngine.gpsSpeedKmh)
        assertEquals(36, WatchHubEngine.gpsMaxKmh)
        assertEquals(0.1, WatchHubEngine.gpsTripKm, 0.001)

        WatchHubEngine.resetGpsTrip()
        assertEquals(0, WatchHubEngine.gpsSpeedKmh)
        assertEquals(0, WatchHubEngine.gpsMaxKmh)
        assertEquals(0.0, WatchHubEngine.gpsTripKm, 0.001)
    }

    @Test
    fun listeners_allowConcurrentAddRemoveDuringNotify() {
        var called = 0
        lateinit var l1: () -> Unit
        l1 = {
            called++
            WatchHubEngine.removeListener(l1)
        }
        WatchHubEngine.addListener(l1)
        WatchHubEngine.addListener { called++ }
        WatchHubEngine.notifyChanged()
        assertEquals(2, called)
        WatchHubEngine.notifyChanged()
        assertEquals(3, called)
    }
}
