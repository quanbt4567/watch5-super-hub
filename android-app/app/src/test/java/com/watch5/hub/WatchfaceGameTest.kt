package com.watch5.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WatchfaceGameTest {

    @Before
    fun setup() {
        WatchHubEngine.resetForTest()
        WatchHubEngine.selectMode(WatchMode.WATCHFACE_GAME, announce = false)
    }

    @Test
    fun petMode_feedPlaySleepViaMediaController() {
        WatchHubEngine.setWatchfaceGameSubMode("pet")
        WatchHubEngine.wfPetHunger = 50
        WatchHubEngine.wfPetHappy = 50
        WatchHubEngine.wfPetEnergy = 60

        // Prev = Feed
        WatchHubEngine.handleButton("prev", "watch")
        assertEquals(74, WatchHubEngine.wfPetHunger)
        assertEquals("eat", WatchHubEngine.wfPetActionAnim)
        assertTrue(WatchHubEngine.wfPetXp > 0)

        // Center = Play / Train
        val xpBefore = WatchHubEngine.wfPetXp
        val coinsBefore = WatchHubEngine.wfPetCoins
        WatchHubEngine.handleButton("center", "watch")
        assertEquals("play", WatchHubEngine.wfPetActionAnim)
        assertTrue(WatchHubEngine.wfPetHappy > 50)
        assertTrue(WatchHubEngine.wfPetEnergy < 60)
        assertEquals(coinsBefore + 5, WatchHubEngine.wfPetCoins)
        assertTrue(WatchHubEngine.wfPetXp > xpBefore || WatchHubEngine.wfPetLevel > 1)

        // Next = Sleep / Rest
        val energyBefore = WatchHubEngine.wfPetEnergy
        WatchHubEngine.handleButton("next", "watch")
        assertEquals("sleep", WatchHubEngine.wfPetActionAnim)
        assertTrue(WatchHubEngine.wfPetEnergy > energyBefore)
    }

    @Test
    fun petMode_preventsPlayWhenEnergyTooLow() {
        WatchHubEngine.setWatchfaceGameSubMode("pet")
        WatchHubEngine.wfPetEnergy = 5
        val coinsBefore = WatchHubEngine.wfPetCoins
        WatchHubEngine.handleButton("center", "watch")
        assertEquals("sleep", WatchHubEngine.wfPetActionAnim)
        assertEquals(coinsBefore, WatchHubEngine.wfPetCoins)
    }

    @Test
    fun petMode_tapOnWatchfacePetsDragon() {
        WatchHubEngine.setWatchfaceGameSubMode("pet")
        WatchHubEngine.wfPetHappy = 60
        WatchHubEngine.petDragonOnWatchface()
        assertEquals(70, WatchHubEngine.wfPetHappy)
        assertEquals("pet", WatchHubEngine.wfPetActionAnim)
    }

    @Test
    fun petMode_evolvesAcrossAllFiveStages() {
        WatchHubEngine.setWatchfaceGameSubMode("pet")
        WatchHubEngine.wfPetLevel = 1
        assertEquals(0, WatchHubEngine.getPetStage())
        assertEquals("Trứng Rồng", WatchHubEngine.getPetStageName())

        WatchHubEngine.wfPetLevel = 2
        assertEquals(1, WatchHubEngine.getPetStage())
        assertEquals("Rồng Con", WatchHubEngine.getPetStageName())

        WatchHubEngine.wfPetLevel = 5
        assertEquals(2, WatchHubEngine.getPetStage())
        assertEquals("Hỏa Long", WatchHubEngine.getPetStageName())

        WatchHubEngine.wfPetLevel = 8
        assertEquals(3, WatchHubEngine.getPetStage())
        assertEquals("Lôi Long", WatchHubEngine.getPetStageName())

        WatchHubEngine.wfPetLevel = 12
        assertEquals(4, WatchHubEngine.getPetStage())
        assertEquals("Thần Long Apex", WatchHubEngine.getPetStageName())
    }

    @Test
    fun petMode_evolutionTriggersAlertAndWatchDisplay() {
        WatchHubEngine.setWatchfaceGameSubMode("pet")
        var evolvedAlert = false
        WatchHubEngine.onWatchNotificationRequest = { t, _ ->
            if (t.contains("tiến hóa")) evolvedAlert = true
        }
        WatchHubEngine.wfPetLevel = 1
        WatchHubEngine.wfPetXp = WatchHubEngine.getPetXpTarget(1) - 5
        WatchHubEngine.handleButton("prev", "watch") // +12 XP -> level 2 (stage 0 -> stage 1)
        assertEquals(2, WatchHubEngine.wfPetLevel)
        assertEquals(1, WatchHubEngine.getPetStage())
        assertEquals("evolve", WatchHubEngine.wfPetActionAnim)
        assertTrue(evolvedAlert)

        val disp = WatchHubEngine.getDisplay()
        assertEquals("WF PET", disp.modeTag)
        assertTrue(disp.title.contains("LV2"))
        assertTrue(disp.title.contains("["))
        assertEquals(WatchHubEngine.wfPetXp.toLong() * 1000L, disp.progressCurrentMs)
        assertEquals(WatchHubEngine.getPetXpTarget().toLong() * 1000L, disp.progressTotalMs)
    }

    @Test
    fun dodgeMode_startsMovesClampsLanesAndFiresLaser() {
        WatchHubEngine.setWatchfaceGameSubMode("dodge")
        assertFalse(WatchHubEngine.wfDodgeRunning)

        // Start via center button
        WatchHubEngine.handleButton("center", "watch")
        assertTrue(WatchHubEngine.wfDodgeRunning)
        assertEquals(1, WatchHubEngine.wfDodgeLane)

        // Move left twice -> clamps at 0
        WatchHubEngine.handleButton("prev", "watch")
        assertEquals(0, WatchHubEngine.wfDodgeLane)
        WatchHubEngine.handleButton("prev", "watch")
        assertEquals(0, WatchHubEngine.wfDodgeLane)

        // Move right three times -> clamps at 2
        WatchHubEngine.handleButton("next", "watch")
        WatchHubEngine.handleButton("next", "watch")
        WatchHubEngine.handleButton("next", "watch")
        assertEquals(2, WatchHubEngine.wfDodgeLane)

        // Place obstacle in lane 2 and blast it with center button
        WatchHubEngine.wfDodgeObstacles.clear()
        WatchHubEngine.wfDodgeObstacles.add(DodgeObstacle(2, 1))
        val blastsBefore = WatchHubEngine.wfDodgeBlasts
        val scoreBefore = WatchHubEngine.wfDodgeScore
        WatchHubEngine.handleButton("center", "watch")
        assertEquals(blastsBefore - 1, WatchHubEngine.wfDodgeBlasts)
        assertEquals(scoreBefore + 3, WatchHubEngine.wfDodgeScore)
        assertTrue(WatchHubEngine.wfDodgeObstacles.isEmpty())
    }

    @Test
    fun dodgeMode_collisionTriggersGameOverAndRestart() {
        WatchHubEngine.setWatchfaceGameSubMode("dodge")
        WatchHubEngine.startOrRestartDodgeGame()
        WatchHubEngine.wfDodgeLane = 1
        WatchHubEngine.wfDodgeObstacles.clear()
        WatchHubEngine.wfDodgeObstacles.add(DodgeObstacle(1, 2)) // Next tick moves to row 3 -> collision!

        WatchHubEngine.tickWatchfaceGameOneSecond()
        assertTrue(WatchHubEngine.wfDodgeGameOver)
        assertFalse(WatchHubEngine.wfDodgeRunning)
        assertTrue(WatchHubEngine.getDisplay().title.contains("GAME OVER"))

        // Center restarts
        WatchHubEngine.handleButton("center", "watch")
        assertTrue(WatchHubEngine.wfDodgeRunning)
        assertFalse(WatchHubEngine.wfDodgeGameOver)
        assertEquals(0, WatchHubEngine.wfDodgeScore)
    }

    @Test
    fun dodgeMode_survivingTickIncrementsScoreAndFormatsRadar() {
        WatchHubEngine.setWatchfaceGameSubMode("dodge")
        WatchHubEngine.startOrRestartDodgeGame()
        WatchHubEngine.wfDodgeLane = 0
        WatchHubEngine.wfDodgeObstacles.clear()
        WatchHubEngine.wfDodgeObstacles.add(DodgeObstacle(2, 1))

        WatchHubEngine.tickWatchfaceGameOneSecond()
        assertFalse(WatchHubEngine.wfDodgeGameOver)
        assertEquals(1, WatchHubEngine.wfDodgeScore)

        val disp = WatchHubEngine.getDisplay()
        assertEquals("WF DODGE", disp.modeTag)
        assertTrue(disp.title.contains("^"))
        assertTrue(disp.title.contains("!"))
    }
}
