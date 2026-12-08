package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NeonBreakerEngineTest {
    @Test
    fun initialWaveCreates35BricksAndOneDockedBall() {
        val engine = NeonBreakerEngine(Random(42))
        assertEquals(GameState.READY, engine.state)
        assertEquals(35, engine.bricks.size)
        assertEquals(1, engine.balls.size)
        assertTrue(engine.balls.first().docked)
    }

    @Test
    fun multiballBrickSpawnsExtraBalls() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        val target = engine.bricks.first { it.multiball }
        val keeper = engine.bricks.first { !it.multiball }
        engine.bricks.retainAll { it == target || it == keeper }
        val ball = engine.balls.first()
        ball.x = target.rect.centerX
        ball.y = target.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
        ball.vx = 0f
        ball.vy = 400f

        repeat(5) { engine.step(0.016f) }
        assertEquals(3, engine.balls.size)
        assertTrue(engine.balls.none { it.docked })
    }

    @Test
    fun ballDestroysBrickAndIncreasesScore() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        val target = engine.bricks.last()
        val ball = engine.balls.first()
        ball.x = target.rect.centerX
        ball.y = target.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
        ball.vx = 0f
        ball.vy = 400f

        repeat(10) { engine.step(0.016f) }
        assertTrue("Expected score > 0 after brick hit", engine.score > 0)
        assertEquals(engine.score, engine.highScore)
        assertEquals(34, engine.bricks.size)
        assertTrue("Expected spark particles on brick break", engine.particles.isNotEmpty())
    }

    @Test
    fun highScorePersistsAcrossRestartsAndResetsExplicitly() {
        val engine = NeonBreakerEngine(Random(42), initialHighScore = 500)
        assertEquals(500, engine.highScore)

        // Score below initial high score keeps high score intact
        engine.startPlay()
        val target = engine.bricks.last()
        val ball = engine.balls.first()
        ball.x = target.rect.centerX
        ball.y = target.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
        ball.vx = 0f
        ball.vy = 400f
        repeat(10) { engine.step(0.016f) }
        assertEquals(100, engine.score)
        assertEquals(500, engine.highScore)

        // Clearing the wave awards +500 bonus (total 600) and updates highScore
        engine.bricks.clear()
        engine.step(0.016f)
        assertEquals(600, engine.score)
        assertEquals(600, engine.highScore)

        // Returning to title resets run state while preserving highScore
        engine.returnToTitle()
        assertEquals(GameState.READY, engine.state)
        assertEquals(0, engine.score)
        assertEquals(600, engine.highScore)
        assertEquals(35, engine.bricks.size)
        assertEquals(1, engine.balls.size)
        assertTrue(engine.balls.first().docked)

        // Explicit reset clears highScore
        engine.resetHighScore()
        assertEquals(0, engine.highScore)

        // setInitialHighScore clamps negative values to 0
        engine.setInitialHighScore(-100)
        assertEquals(0, engine.highScore)
        engine.setInitialHighScore(850)
        assertEquals(850, engine.highScore)
    }

    @Test
    fun bestComboAndAllTimeBestComboTrackAcrossRestartsAndReset() {
        val engine = NeonBreakerEngine(Random(42), initialHighScore = 200, initialBestCombo = 1)
        assertEquals(1, engine.allTimeBestCombo)
        assertEquals(1, engine.runStartBestCombo)
        assertFalse(engine.isNewBestCombo)

        engine.startPlay()
        // Hit two bricks without touching the paddle to build combo = 2
        val firstBrick = engine.bricks.last()
        val secondBrick = engine.bricks[engine.bricks.lastIndex - 1]
        val ball = engine.balls.first()
        ball.x = firstBrick.rect.centerX
        ball.y = firstBrick.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f
        repeat(4) { engine.step(0.016f) }

        ball.x = secondBrick.rect.centerX
        ball.y = secondBrick.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f
        repeat(4) { engine.step(0.016f) }

        assertEquals(2, engine.bestCombo)
        assertEquals(2, engine.allTimeBestCombo)
        assertTrue(engine.isNewBestCombo)

        // Restart preserves allTimeBestCombo and resets run bestCombo
        engine.resetGame(startImmediately = true)
        assertEquals(0, engine.bestCombo)
        assertEquals(2, engine.allTimeBestCombo)
        assertEquals(2, engine.runStartBestCombo)
        assertFalse(engine.isNewBestCombo)

        // Reset clears both highScore and allTimeBestCombo
        engine.resetHighScore()
        assertEquals(0, engine.highScore)
        assertEquals(0, engine.allTimeBestCombo)
        assertEquals(0, engine.runStartHighScore)
        assertEquals(0, engine.runStartBestCombo)

        // applyPersistedRecords restores saved records when READY
        engine.returnToTitle()
        engine.applyPersistedRecords(savedHighScore = 900, savedBestCombo = 5)
        assertEquals(900, engine.highScore)
        assertEquals(5, engine.allTimeBestCombo)
        assertEquals(900, engine.runStartHighScore)
        assertEquals(5, engine.runStartBestCombo)
    }

    @Test
    fun newBestFlagsDistinguishBeatingTieLowerAndFirstRun() {
        // First run with 0 previous records
        val firstRun = NeonBreakerEngine(Random(42))
        assertFalse(firstRun.isNewBestScore)
        assertFalse(firstRun.isNewBestCombo)
        firstRun.startPlay()
        val target = firstRun.bricks.last()
        val ball = firstRun.balls.first()
        ball.x = target.rect.centerX
        ball.y = target.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f
        repeat(4) { firstRun.step(0.016f) }
        assertTrue(firstRun.isNewBestScore)
        assertTrue(firstRun.isNewBestCombo)

        // Exact tie against runStartHighScore (100) and runStartBestCombo (1) is NOT a new best
        val tiedRun = NeonBreakerEngine(Random(42), initialHighScore = 100, initialBestCombo = 1)
        tiedRun.startPlay()
        val tiedTarget = tiedRun.bricks.last()
        val tiedBall = tiedRun.balls.first()
        tiedBall.x = tiedTarget.rect.centerX
        tiedBall.y = tiedTarget.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        tiedBall.vx = 0f
        tiedBall.vy = 450f
        repeat(4) { tiedRun.step(0.016f) }
        assertEquals(100, tiedRun.score)
        assertEquals(1, tiedRun.bestCombo)
        assertFalse(tiedRun.isNewBestScore)
        assertFalse(tiedRun.isNewBestCombo)

        // Lower than previous best is NOT a new best
        val lowerRun = NeonBreakerEngine(Random(42), initialHighScore = 1000, initialBestCombo = 4)
        lowerRun.startPlay()
        val lowerTarget = lowerRun.bricks.last()
        val lowerBall = lowerRun.balls.first()
        lowerBall.x = lowerTarget.rect.centerX
        lowerBall.y = lowerTarget.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        lowerBall.vx = 0f
        lowerBall.vy = 450f
        repeat(4) { lowerRun.step(0.016f) }
        assertFalse(lowerRun.isNewBestScore)
        assertFalse(lowerRun.isNewBestCombo)

        // Wave clear bonus pushes score over runStartHighScore (1000 -> wait: 100 + 500 = 600, so use 550)
        val beatRun = NeonBreakerEngine(Random(42), initialHighScore = 550, initialBestCombo = 1)
        beatRun.startPlay()
        val beatTarget = beatRun.bricks.last()
        val beatBall = beatRun.balls.first()
        beatBall.x = beatTarget.rect.centerX
        beatBall.y = beatTarget.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        beatBall.vx = 0f
        beatBall.vy = 450f
        repeat(4) { beatRun.step(0.016f) }
        assertFalse(beatRun.isNewBestScore)
        beatRun.bricks.clear()
        beatRun.step(0.016f)
        assertEquals(600, beatRun.score)
        assertTrue(beatRun.isNewBestScore)
    }

    @Test
    fun reducedMotionDisablesShakeSparksRingsTrailsAndClearsMidRun() {
        val engine = NeonBreakerEngine(Random(42))
        engine.setReducedMotion(true)
        engine.startPlay()

        // Hit a multiball brick while reducedMotion is true
        val multiballBrick = engine.bricks.first { it.multiball }
        val keeper = engine.bricks.first { !it.multiball }
        engine.bricks.retainAll { it == multiballBrick || it == keeper }
        val ball = engine.balls.first()
        ball.x = multiballBrick.rect.centerX
        ball.y = multiballBrick.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f

        repeat(5) { engine.step(0.016f) }
        assertEquals(3, engine.balls.size)
        assertEquals(0f, engine.shakeIntensity, 0.0001f)
        assertTrue(engine.particles.isEmpty())
        assertTrue(engine.rings.isEmpty())
        assertTrue(engine.balls.all { it.trail.isEmpty() })

        // Turn reducedMotion off, generate effects, then toggle back on mid-run -> clears immediately
        engine.setReducedMotion(false)
        engine.bricks.clear()
        engine.step(0.016f)
        assertTrue(engine.shakeIntensity > 0f)
        val secondWaveMultiball = engine.bricks.first { it.multiball }
        val secondWaveKeeper = engine.bricks.first { !it.multiball }
        engine.bricks.retainAll { it == secondWaveMultiball || it == secondWaveKeeper }
        val b = engine.balls.first()
        b.x = secondWaveMultiball.rect.centerX
        b.y = secondWaveMultiball.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        b.vx = 0f
        b.vy = 450f
        repeat(4) { engine.step(0.016f) }
        assertTrue(engine.particles.isNotEmpty())
        assertTrue(engine.rings.isNotEmpty())
        assertTrue(engine.balls.any { it.trail.isNotEmpty() })

        engine.setReducedMotion(true)
        assertEquals(0f, engine.shakeIntensity, 0.0001f)
        assertEquals(0f, engine.paddleFlash, 0.0001f)
        assertTrue(engine.bricks.all { it.hitFlash == 0f })
        assertTrue(engine.particles.isEmpty())
        assertTrue(engine.rings.isEmpty())
        assertTrue(engine.balls.all { it.trail.isEmpty() })

        // While reducedMotion is active, paddle bounce and brick hit do not trigger strobe flashes
        // and score popups stay stationary vertically instead of floating upward.
        val activeBall = engine.balls.first()
        activeBall.x = engine.paddleX
        activeBall.y = NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H * 0.5f + NeonBreakerEngine.BALL_RADIUS + 1f
        activeBall.vx = 0f
        activeBall.vy = -420f
        engine.step(0.016f)
        assertEquals(0f, engine.paddleFlash, 0.0001f)

        val remainingBrick = engine.bricks.first()
        activeBall.x = remainingBrick.rect.centerX
        activeBall.y = remainingBrick.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        activeBall.vx = 0f
        activeBall.vy = 450f
        repeat(4) { engine.step(0.016f) }
        assertTrue(engine.bricks.all { it.hitFlash == 0f })
        if (engine.popups.isNotEmpty()) {
            val yBefore = engine.popups.first().y
            engine.step(0.016f)
            if (engine.popups.isNotEmpty()) {
                assertEquals(yBefore, engine.popups.first().y, 0.0001f)
            }
        }
    }

    @Test
    fun lifecyclePauseFreezesSimulationAndResumeRestoresExactBallState() {
        val engine = NeonBreakerEngine(Random(42))
        // pauseIfPlaying is a no-op when READY
        assertFalse(engine.pauseIfPlaying())
        assertEquals(GameState.READY, engine.state)

        engine.startPlay()
        repeat(5) { engine.step(0.016f) }

        val ball = engine.balls.first()
        val savedX = ball.x
        val savedY = ball.y
        val savedVx = ball.vx
        val savedVy = ball.vy
        val savedBricks = engine.bricks.size
        val savedLives = engine.lives

        assertTrue(engine.pauseIfPlaying())
        assertEquals(GameState.PAUSED, engine.state)
        assertFalse(engine.pauseIfPlaying())

        // Stepping while paused must keep ball, bricks, and lives frozen
        repeat(30) { engine.step(0.016f) }
        assertEquals(GameState.PAUSED, engine.state)
        assertEquals(1, engine.balls.size)
        assertEquals(savedX, engine.balls.first().x, 0.0001f)
        assertEquals(savedY, engine.balls.first().y, 0.0001f)
        assertEquals(savedVx, engine.balls.first().vx, 0.0001f)
        assertEquals(savedVy, engine.balls.first().vy, 0.0001f)
        assertEquals(savedBricks, engine.bricks.size)
        assertEquals(savedLives, engine.lives)

        // Resume restores PLAYING with exact ball position and velocity intact
        assertTrue(engine.resumeFromPause())
        assertEquals(GameState.PLAYING, engine.state)
        assertFalse(engine.resumeFromPause())
        assertEquals(savedX, engine.balls.first().x, 0.0001f)
        assertEquals(savedY, engine.balls.first().y, 0.0001f)
        assertEquals(savedVx, engine.balls.first().vx, 0.0001f)
        assertEquals(savedVy, engine.balls.first().vy, 0.0001f)
    }

    @Test
    fun gameOverAfterThreeLostLivesPreservesRunSummaryAndRecords() {
        val engine = NeonBreakerEngine(Random(42), initialHighScore = 50, initialBestCombo = 0)
        engine.startPlay()

        // Break one brick so score = 100, bestCombo = 1
        val target = engine.bricks.last()
        val firstBall = engine.balls.first()
        firstBall.x = target.rect.centerX
        firstBall.y = target.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        firstBall.vx = 0f
        firstBall.vy = 450f
        repeat(4) { engine.step(0.016f) }
        assertEquals(100, engine.score)
        assertEquals(1, engine.bestCombo)

        // Lose all 3 lives by dropping the active ball below the playfield bottom
        repeat(3) {
            val activeBall = engine.balls.first()
            activeBall.docked = false
            activeBall.x = 270f
            activeBall.y = NeonBreakerEngine.PLAY_BOTTOM - 30f
            activeBall.vx = 0f
            activeBall.vy = -500f
            engine.step(0.016f)
        }

        assertEquals(GameState.GAME_OVER, engine.state)
        assertEquals(0, engine.lives)
        assertEquals(100, engine.score)
        assertEquals(1, engine.wave)
        assertEquals(1, engine.bestCombo)
        assertEquals(100, engine.highScore)
        assertEquals(1, engine.allTimeBestCombo)
        assertTrue(engine.isNewBestScore)
        assertTrue(engine.isNewBestCombo)
    }

    @Test
    fun simulationEmitsAudioEventsAndDrainsCleanly() {
        val engine = NeonBreakerEngine(Random(42))
        val events = mutableListOf<NeonBreakerEvent>()
        engine.startPlay()
        engine.drainEvents(events)
        assertTrue(events.isEmpty())

        // 1. Paddle bounce emits PaddleHit
        val ball = engine.balls.first()
        ball.x = engine.paddleX + 10f
        ball.y = NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H * 0.5f + NeonBreakerEngine.BALL_RADIUS + 1f
        ball.vx = 0f
        ball.vy = -420f
        engine.step(0.016f)
        engine.drainEvents(events)
        assertTrue("Expected PaddleHit", events.any { it is NeonBreakerEvent.PaddleHit })
        events.clear()

        // Draining again returns nothing
        engine.drainEvents(events)
        assertTrue(events.isEmpty())

        // 2. Armored brick first hit emits ArmoredBrickHit (not BrickBroken)
        val armored = engine.bricks.first { it.maxHp == 2 }
        ball.x = armored.rect.centerX
        ball.y = armored.rect.top + NeonBreakerEngine.BALL_RADIUS + 1f
        ball.vx = 0f
        ball.vy = -450f
        engine.step(0.016f)
        engine.drainEvents(events)
        assertTrue("Expected ArmoredBrickHit", events.any { it is NeonBreakerEvent.ArmoredBrickHit })
        assertFalse("Armored first hit must not break brick", events.any { it is NeonBreakerEvent.BrickBroken })
        events.clear()

        // 3. Normal brick hit emits BrickHit + BrickBroken
        val normal = engine.bricks.last { it.maxHp == 1 && !it.multiball }
        ball.x = normal.rect.centerX
        ball.y = normal.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f
        repeat(4) { engine.step(0.016f) }
        engine.drainEvents(events)
        assertTrue("Expected BrickHit", events.any { it is NeonBreakerEvent.BrickHit })
        assertTrue("Expected BrickBroken", events.any { it is NeonBreakerEvent.BrickBroken && !it.multiball })
        events.clear()

        // 4. Multiball brick emits BrickBroken(multiball=true) + MultiballTriggered
        val multi = engine.bricks.first { it.multiball }
        val keeper = engine.bricks.first { !it.multiball }
        engine.bricks.retainAll { it == multi || it == keeper }
        ball.x = multi.rect.centerX
        ball.y = multi.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f
        repeat(4) { engine.step(0.016f) }
        engine.drainEvents(events)
        assertTrue("Expected BrickBroken(multiball=true)", events.any { it is NeonBreakerEvent.BrickBroken && it.multiball })
        assertTrue("Expected MultiballTriggered", events.any { it is NeonBreakerEvent.MultiballTriggered })
        events.clear()

        // 5. Clearing all bricks emits WaveCleared
        engine.bricks.clear()
        engine.step(0.016f)
        engine.drainEvents(events)
        assertTrue("Expected WaveCleared(2)", events.any { it is NeonBreakerEvent.WaveCleared && it.newWave == 2 })
        events.clear()

        // 6. Losing lives emits LifeLost and on final life emits GameOver
        repeat(3) {
            val active = engine.balls.first()
            active.docked = false
            active.x = 270f
            active.y = NeonBreakerEngine.PLAY_BOTTOM - 30f
            active.vx = 0f
            active.vy = -500f
            engine.step(0.016f)
        }
        engine.drainEvents(events)
        assertEquals(3, events.count { it is NeonBreakerEvent.LifeLost })
        assertTrue("Expected GameOver on 3rd lost life", events.any { it is NeonBreakerEvent.GameOver })
    }
}
