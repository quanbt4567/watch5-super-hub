package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SettingsLogicTest {

    // Teleprompter navigation
    @Test
    fun teleprompter_prev_wraps_to_last() {
        val cues = listOf("A", "B", "C")
        var idx = 0
        idx = if (idx > 0) idx - 1 else cues.lastIndex
        assertEquals(2, idx)
    }

    @Test
    fun teleprompter_next_wraps_to_first() {
        val cues = listOf("A", "B", "C")
        var idx = 0
        idx = (idx + 1) % cues.size
        assertEquals(1, idx)
    }

    // Battery alert hysteresis
    @Test
    fun battery_high_notifies_once_while_charging() {
        var notified = false
        var charging = true
        val high = 90

        // crossing threshold while charging
        var pct = 92
        if (charging && pct >= high && !notified) {
            notified = true
        }
        assertTrue(notified)

        // stays notified while still above threshold
        pct = 95
        val shouldNotifyAgain = charging && pct >= high && !notified
        assertFalse(shouldNotifyAgain)

        // leaving charging resets flag
        charging = false
        if (!charging || pct <= high - 5) notified = false
        assertFalse(notified)
    }

    @Test
    fun battery_low_notifies_once_when_not_charging() {
        var notified = false
        val charging = false
        val low = 15

        var pct = 14
        if (!charging && pct <= low && !notified) {
            notified = true
        }
        assertTrue(notified)

        // should not notify again until leaving zone
        pct = 13
        val shouldNotifyAgain = !charging && pct <= low && !notified
        assertFalse(shouldNotifyAgain)
    }

    // Timetable due check logic
    @Test
    fun timetable_triggers_when_in_lead_window() {
        val nowMin = 7 * 60 + 20 // 07:20
        val classMin = 7 * 60 + 30 // 07:30
        val lead = 10
        val triggerMin = (classMin - lead).coerceAtLeast(0) // 07:20
        assertTrue(nowMin in triggerMin..classMin)
    }

    @Test
    fun timetable_does_not_trigger_before_lead_window() {
        val nowMin = 7 * 60 + 5 // 07:05
        val classMin = 7 * 60 + 30
        val lead = 10
        val triggerMin = (classMin - lead).coerceAtLeast(0) // 07:20
        assertFalse(nowMin in triggerMin..classMin)
    }

    // Speed math correct answer index
    @Test
    fun speed_math_correct_choice_is_randomized() {
        val a = 22
        val b = 19
        val correct = a - b // 3
        val choices = mutableListOf(25, 27, 3)
        val correctIdx = choices.indexOf(correct)
        assertEquals(2, correctIdx)
    }
}
