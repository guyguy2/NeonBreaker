package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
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
        val target = engine.bricks.first { it.type == BrickType.MULTIBALL }
        val keeper = engine.bricks.first { it.type == BrickType.NORMAL }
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
        val multiballBrick = engine.bricks.first { it.type == BrickType.MULTIBALL }
        val keeper = engine.bricks.first { it.type == BrickType.NORMAL }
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
        val secondWaveMultiball = engine.bricks.first { it.type == BrickType.MULTIBALL }
        val secondWaveKeeper = engine.bricks.first { it.type == BrickType.NORMAL }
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
        val normal = engine.bricks.last { it.type == BrickType.NORMAL }
        ball.x = normal.rect.centerX
        ball.y = normal.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f
        repeat(4) { engine.step(0.016f) }
        engine.drainEvents(events)
        assertTrue("Expected BrickHit", events.any { it is NeonBreakerEvent.BrickHit })
        assertTrue("Expected BrickBroken(NORMAL)", events.any { it is NeonBreakerEvent.BrickBroken && it.brickType == BrickType.NORMAL })
        events.clear()

        // 4. Multiball brick emits BrickBroken(MULTIBALL) + MultiballTriggered
        val multi = engine.bricks.first { it.type == BrickType.MULTIBALL }
        val keeper = engine.bricks.first { it.type == BrickType.NORMAL }
        engine.bricks.retainAll { it == multi || it == keeper }
        ball.x = multi.rect.centerX
        ball.y = multi.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 450f
        repeat(4) { engine.step(0.016f) }
        engine.drainEvents(events)
        assertTrue("Expected BrickBroken(MULTIBALL)", events.any { it is NeonBreakerEvent.BrickBroken && it.brickType == BrickType.MULTIBALL })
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

    @Test
    fun seededEnginesProduceIdenticalInitialAndSteppedState() {
        val engineA = NeonBreakerEngine(Random(1337))
        val engineB = NeonBreakerEngine(Random(1337))

        assertEquals(engineA.stars, engineB.stars)
        assertEquals(engineA.bricks, engineB.bricks)

        engineA.startPlay()
        engineB.startPlay()

        assertEquals(engineA.balls.first().vx, engineB.balls.first().vx, 0.0001f)
        assertEquals(engineA.balls.first().vy, engineB.balls.first().vy, 0.0001f)

        // Drive identical paddle inputs and force a brick break so spark RNG is exercised too.
        val targetA = engineA.bricks.last()
        val targetB = engineB.bricks.last()
        engineA.balls.first().apply {
            x = targetA.rect.centerX
            y = targetA.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
            vx = 45f
            vy = 480f
        }
        engineB.balls.first().apply {
            x = targetB.rect.centerX
            y = targetB.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
            vx = 45f
            vy = 480f
        }

        for (frame in 0 until 60) {
            val targetX = if (frame < 30) 160f else 390f
            engineA.setPaddleTarget(targetX)
            engineB.setPaddleTarget(targetX)
            engineA.step(0.016f)
            engineB.step(0.016f)
        }

        assertEquals(engineA.elapsed, engineB.elapsed, 0.0001f)
        assertEquals(engineA.score, engineB.score)
        assertEquals(engineA.combo, engineB.combo)
        assertEquals(engineA.wave, engineB.wave)
        assertEquals(engineA.lives, engineB.lives)
        assertEquals(engineA.paddleX, engineB.paddleX, 0.0001f)
        assertEquals(engineA.bricks, engineB.bricks)
        assertEquals(engineA.balls, engineB.balls)
        assertEquals(engineA.particles, engineB.particles)
        assertTrue("Expected score > 0 during seeded run", engineA.score > 0)
        assertTrue("Expected particles during seeded run", engineA.particles.isNotEmpty())
    }

    @Test
    fun losingOneLifeResetsComboSpawnsDockedBallAndRelaunches() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        // Build combo = 2 before losing a life
        hitBrickFromBelow(engine, engine.bricks.last())
        hitBrickFromBelow(engine, engine.bricks.last())
        assertEquals(2, engine.combo)
        assertEquals(2, engine.bestCombo)

        // Move paddle off-center so we verify the docked ball spawns at current paddleX
        engine.setPaddleTarget(190f)
        repeat(20) { engine.step(0.016f) }

        dropBallBelowBottom(engine.balls.first())
        engine.step(0.016f)

        assertEquals(GameState.PLAYING, engine.state)
        assertEquals(2, engine.lives)
        assertEquals(0, engine.combo)
        assertEquals(2, engine.bestCombo)
        assertEquals(1, engine.balls.size)
        val dockedBall = engine.balls.first()
        assertTrue(dockedBall.docked)
        assertEquals(engine.paddleX, dockedBall.x, 0.0001f)
        assertEquals(
            NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H * 0.5f + NeonBreakerEngine.BALL_RADIUS + 2f,
            dockedBall.y,
            0.0001f
        )

        assertTrue(engine.launchDockedBalls())
        assertFalse(engine.balls.first().docked)
        assertTrue(engine.balls.first().vy > 0f)
        assertFalse(engine.launchDockedBalls())
    }

    @Test
    fun multiballDropsDoNotLoseLifeUntilFinalBallExits() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        val multiballBrick = engine.bricks.first { it.type == BrickType.MULTIBALL }
        val keeper = engine.bricks.first { it.type == BrickType.NORMAL }
        engine.bricks.retainAll { it == multiballBrick || it == keeper }

        hitBrickFromBelow(engine, multiballBrick)
        assertEquals(3, engine.balls.size)
        assertEquals(3, engine.lives)
        assertEquals(1, engine.combo)

        // Keep balls 1 and 2 safely mid-field while dropping ball 0
        for (i in 1 until engine.balls.size) {
            engine.balls[i].x = 220f + i * 30f
            engine.balls[i].y = 400f
            engine.balls[i].vx = 0f
            engine.balls[i].vy = 100f
        }
        dropBallBelowBottom(engine.balls[0])
        engine.step(0.016f)

        assertEquals(2, engine.balls.size)
        assertEquals(3, engine.lives)
        assertEquals(GameState.PLAYING, engine.state)

        // Drop a second ball: still 1 ball left, still 3 lives
        engine.balls[1].x = 270f
        engine.balls[1].y = 400f
        engine.balls[1].vx = 0f
        engine.balls[1].vy = 100f
        dropBallBelowBottom(engine.balls[0])
        engine.step(0.016f)

        assertEquals(1, engine.balls.size)
        assertEquals(3, engine.lives)
        assertEquals(GameState.PLAYING, engine.state)

        // Drop the final remaining ball: now lose 1 life and spawn a docked ball
        dropBallBelowBottom(engine.balls[0])
        engine.step(0.016f)

        assertEquals(2, engine.lives)
        assertEquals(0, engine.combo)
        assertEquals(GameState.PLAYING, engine.state)
        assertEquals(1, engine.balls.size)
        assertTrue(engine.balls.first().docked)
    }

    @Test
    fun startPlayAfterGameOverStartsFreshRunWhilePreservingHighScore() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        hitBrickFromBelow(engine, engine.bricks.last())
        hitBrickFromBelow(engine, engine.bricks.last())
        assertEquals(300, engine.score)
        assertEquals(300, engine.highScore)
        assertEquals(2, engine.bestCombo)

        repeat(3) {
            val active = engine.balls.first()
            active.docked = false
            dropBallBelowBottom(active)
            engine.step(0.016f)
        }
        assertEquals(GameState.GAME_OVER, engine.state)
        assertEquals(0, engine.lives)

        engine.startPlay()
        assertEquals(GameState.PLAYING, engine.state)
        assertEquals(3, engine.lives)
        assertEquals(1, engine.wave)
        assertEquals(0, engine.score)
        assertEquals(0, engine.combo)
        assertEquals(0, engine.bestCombo)
        assertEquals(35, engine.bricks.size)
        assertEquals(1, engine.balls.size)
        assertFalse(engine.balls.first().docked)
        assertEquals(300, engine.highScore)
        assertEquals(300, engine.runStartHighScore)
        assertEquals(2, engine.allTimeBestCombo)
    }

    @Test
    fun waveOneLayoutHasExpectedArmoredAndMultiballBricks() {
        val engine = NeonBreakerEngine(Random(42))
        assertEquals(35, engine.bricks.size)

        // Row 0 (indices 0..6): 7 armored 2-HP bricks
        val row0 = engine.bricks.subList(0, 7)
        assertTrue(row0.all { it.hp == 2 && it.maxHp == 2 && it.type == BrickType.ARMORED })
        assertTrue(row0.all { it.colorRgb == NeonBreakerEngine.ROW_COLORS[0] })

        // Rows 1..4 (indices 7..34): 28 single-HP bricks
        val lowerRows = engine.bricks.subList(7, 35)
        assertEquals(28, lowerRows.size)
        assertTrue(lowerRows.all { it.hp == 1 && it.maxHp == 1 })

        // Exactly 2 multiball bricks at r == 2, c in {1, 5} (indices 15 and 19)
        val multiballIndices = engine.bricks.indices.filter { engine.bricks[it].type == BrickType.MULTIBALL }
        assertEquals(listOf(2 * 7 + 1, 2 * 7 + 5), multiballIndices)
        for (idx in multiballIndices) {
            assertEquals(NeonBreakerPalette.ACCENT_GOLD, engine.bricks[idx].colorRgb)
        }

        // Wave 1 also introduces Explosive and Wide (Expand) bricks, but not Wave 2+/3+ types yet
        assertTrue(engine.bricks.any { it.type == BrickType.EXPLOSIVE })
        assertTrue(engine.bricks.any { it.type == BrickType.EXPAND })
        assertTrue(engine.bricks.none { it.type == BrickType.LASER })
        assertTrue(engine.bricks.none { it.type == BrickType.SHIELD })
        assertTrue(engine.bricks.none { it.type == BrickType.PIERCE })
        assertTrue(engine.bricks.none { it.type == BrickType.EXTRA_LIFE })
    }

    @Test
    fun armoredBrickTakesTwoHitsAwardsFlatFortyOnFirstAndMultipliedHundredOnBreak() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        // Build combo = 2 first so we verify armored first hit is NOT multiplied by combo.
        hitBrickFromBelow(engine, engine.bricks.last())
        hitBrickFromBelow(engine, engine.bricks.last())
        assertEquals(2, engine.combo)
        assertEquals(300, engine.score)

        val armored = engine.bricks.first { it.maxHp == 2 }
        val bricksBefore = engine.bricks.size
        val dt = 0.016f
        val ball = engine.balls.first()
        ball.x = armored.rect.centerX
        ball.y = armored.rect.top + NeonBreakerEngine.BALL_RADIUS + 2f
        ball.vx = 0f
        ball.vy = -450f

        engine.step(dt)

        assertEquals("Armored brick must remain after first hit", bricksBefore, engine.bricks.size)
        assertTrue(engine.bricks.contains(armored))
        assertEquals(1, armored.hp)
        assertEquals(3, engine.combo)
        assertEquals("First armored hit must award flat +40", 340, engine.score)
        // updateBalls sets hitFlash = 1f, then updateEffects decays by dt * 5f in the same step.
        assertEquals(1f - dt * 5f, armored.hitFlash, 0.0001f)

        // Also confirm hitFlash is set to exactly 1f when zero decay elapses on the impact frame.
        val secondArmored = engine.bricks.first { it.maxHp == 2 && it !== armored }
        ball.x = secondArmored.rect.centerX
        ball.y = secondArmored.rect.top + NeonBreakerEngine.BALL_RADIUS - 0.5f
        ball.vx = 0f
        ball.vy = -450f
        engine.step(0f)
        assertEquals(1, secondArmored.hp)
        assertEquals(1f, secondArmored.hitFlash, 0.0001f)
        assertEquals(4, engine.combo)
        assertEquals(380, engine.score)

        // Second hit on the first damaged armored brick breaks it and awards 100 * min(combo, 6)
        ball.x = armored.rect.centerX
        ball.y = armored.rect.top + NeonBreakerEngine.BALL_RADIUS + 2f
        ball.vx = 0f
        ball.vy = -450f
        engine.step(dt)

        assertFalse("Damaged armored brick must be removed on second hit", engine.bricks.contains(armored))
        assertEquals(bricksBefore - 1, engine.bricks.size)
        assertEquals(5, engine.combo)
        assertEquals(380 + 100 * 5, engine.score)
    }

    @Test
    fun clearingLastBrickAdvancesWavesAwardsBonusSpawnsWaveTwoArmorAndIncreasesSpeed() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        // Keep a single normal brick in Wave 1 and break it to trigger Wave 2.
        val lastWave1Brick = engine.bricks.last { it.type == BrickType.NORMAL }
        engine.bricks.retainAll { it == lastWave1Brick }
        hitBrickFromBelow(engine, lastWave1Brick)

        assertEquals(2, engine.wave)
        assertEquals(100 + 500, engine.score)
        assertEquals("WAVE 2", engine.waveBannerText)
        assertEquals(1.4f, engine.waveBannerTimer, 0.0001f)
        assertEquals(30, engine.bricks.size)

        // Wave 2 (Twin Towers) has 8 armored bricks: 6 across row 0 (col 3 open) + 2 outer edges of row 1
        val armoredCoords = engine.bricks
            .filter { it.hp == 2 && it.maxHp == 2 }
            .map { it.gridRow to it.gridCol }
        assertEquals(
            listOf(0 to 0, 0 to 1, 0 to 2, 0 to 4, 0 to 5, 0 to 6, 1 to 0, 1 to 6),
            armoredCoords,
        )
        assertTrue("Wave 2 must leave center column 3 open", engine.bricks.none { it.gridCol == 3 })
        assertEquals(22, engine.bricks.count { it.hp == 1 && it.maxHp == 1 })
        assertEquals(1, engine.balls.size)
        val wave2Ball = engine.balls.first()
        assertFalse(wave2Ball.docked)
        assertEquals(NeonBreakerEngine.BASE_BALL_SPEED + 35f, ballSpeed(wave2Ball), 0.05f)

        // Clear Wave 2 to advance to Wave 3
        val scoreBeforeWave3 = engine.score
        val comboBeforeWave3 = engine.combo
        val lastWave2Brick = engine.bricks.last { it.type == BrickType.NORMAL }
        engine.bricks.retainAll { it == lastWave2Brick }
        hitBrickFromBelow(engine, lastWave2Brick)

        assertEquals(3, engine.wave)
        val expectedBrickPts = 100 * minOf(comboBeforeWave3 + 1, 6)
        assertEquals(scoreBeforeWave3 + expectedBrickPts + 500, engine.score)
        assertEquals("WAVE 3", engine.waveBannerText)
        assertEquals(1.4f, engine.waveBannerTimer, 0.0001f)
        assertEquals(29, engine.bricks.size)
        assertEquals(7, engine.bricks.count { it.hp == 2 && it.maxHp == 2 })
        assertEquals(NeonBreakerEngine.BASE_BALL_SPEED + 70f, ballSpeed(engine.balls.first()), 0.05f)
    }

    @Test
    fun comboMultiplierCapsAtSixForNormalAndMultiballAndResetsOnPaddleOrMiss() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        // Break 7 consecutive normal 1-HP bricks from the bottom row without touching the paddle
        val normalBricks = engine.bricks.filter { it.type == BrickType.NORMAL }.takeLast(7)
        val expectedDeltas = listOf(100, 200, 300, 400, 500, 600, 600)
        var expectedTotal = 0
        for ((index, brick) in normalBricks.withIndex()) {
            val before = engine.score
            hitBrickFromBelow(engine, brick)
            val delta = engine.score - before
            expectedTotal += expectedDeltas[index]
            assertEquals("Wrong delta on combo hit ${index + 1}", expectedDeltas[index], delta)
            assertEquals(expectedTotal, engine.score)
            assertEquals(index + 1, engine.combo)
        }
        assertEquals(2700, engine.score)
        assertEquals(7, engine.combo)
        assertEquals(7, engine.bestCombo)

        // Hit 8: multiball brick at combo >= 6 awards 150 * 6 = 900 (capped at x6)
        val multiballBrick = engine.bricks.first { it.type == BrickType.MULTIBALL }
        // Clear any bricks directly below the multiball brick so approach from below is unobstructed
        engine.bricks.removeAll { it !== multiballBrick && it.rect.y < multiballBrick.rect.y }
        val scoreBeforeMultiball = engine.score
        hitBrickFromBelow(engine, multiballBrick)
        assertEquals(900, engine.score - scoreBeforeMultiball)
        assertEquals(8, engine.combo)
        assertEquals(8, engine.bestCombo)

        // Keep a single ball and bounce it off the paddle: combo resets to 0, bestCombo preserved
        engine.balls.subList(1, engine.balls.size).clear()
        val ball = engine.balls.first()
        ball.x = engine.paddleX
        ball.y = NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H * 0.5f + NeonBreakerEngine.BALL_RADIUS + 2f
        ball.vx = 0f
        ball.vy = -450f
        engine.step(0.016f)
        assertEquals(0, engine.combo)
        assertEquals(8, engine.bestCombo)

        // Rebuild combo = 2 from bottom-most remaining normal bricks, then miss below bottom
        val moreBricks = engine.bricks.filter { it.type == BrickType.NORMAL }.takeLast(2)
        for (brick in moreBricks) {
            hitBrickFromBelow(engine, brick)
        }
        assertEquals(2, engine.combo)

        dropBallBelowBottom(engine.balls.first())
        engine.step(0.016f)
        assertEquals(0, engine.combo)
        assertEquals(8, engine.bestCombo)
    }

    @Test
    fun multiballBrickSpawnsSymmetricGoldBallsWithPopupAndGoldRing() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        val multiballBrick = engine.bricks.first { it.type == BrickType.MULTIBALL }
        val keeper = engine.bricks.first { it.type == BrickType.NORMAL }
        engine.bricks.retainAll { it == multiballBrick || it == keeper }

        val triggerBall = engine.balls.first()
        triggerBall.x = multiballBrick.rect.centerX
        triggerBall.y = multiballBrick.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
        triggerBall.vx = 180f
        triggerBall.vy = 420f
        val expectedSpeed = ballSpeed(triggerBall)

        // Single step impacts the multiball brick and appends the 2 spawned balls at brick center
        engine.step(0.016f)

        assertEquals(150, engine.score)
        assertEquals(3, engine.balls.size)

        val extraLeft = engine.balls[1]
        val extraRight = engine.balls[2]
        val angleRad = 28f * (PI.toFloat() / 180f)
        val expectedVx = sin(angleRad) * expectedSpeed
        val expectedVy = cos(angleRad) * expectedSpeed

        for (spawned in listOf(extraLeft, extraRight)) {
            assertFalse(spawned.docked)
            assertEquals(0xFDE047, spawned.colorRgb)
            assertEquals(multiballBrick.rect.centerX, spawned.x, 0.0001f)
            assertEquals(multiballBrick.rect.centerY, spawned.y, 0.0001f)
            assertTrue(spawned.vy > 0f)
            assertEquals(expectedSpeed, ballSpeed(spawned), 0.05f)
        }

        assertEquals(-expectedVx, extraLeft.vx, 0.05f)
        assertEquals(expectedVx, extraRight.vx, 0.05f)
        assertEquals(-extraRight.vx, extraLeft.vx, 0.0001f)
        assertEquals(expectedVy, extraLeft.vy, 0.05f)
        assertEquals(expectedVy, extraRight.vy, 0.05f)

        val popup = engine.popups.firstOrNull { it.text == "MULTI-BALL!" }
        assertNotNull("Expected MULTI-BALL! popup", popup)
        assertEquals(0xFDE047, popup!!.colorRgb)

        val ring = engine.rings.firstOrNull { it.colorRgb == 0xFDE047 }
        assertNotNull("Expected gold ring on multiball trigger", ring)
        assertEquals(multiballBrick.rect.centerX, ring!!.x, 0.0001f)
        assertEquals(multiballBrick.rect.centerY, ring.y, 0.0001f)
    }

    @Test
    fun pauseAndResumeEdgeCasesAcrossAllStatesAndFrozenPaddle() {
        val engine = NeonBreakerEngine(Random(42))

        // READY: togglePause and resumeFromPause are no-ops
        engine.togglePause()
        assertEquals(GameState.READY, engine.state)
        assertFalse(engine.resumeFromPause())
        assertEquals(GameState.READY, engine.state)

        // PLAYING: resumeFromPause is a no-op; togglePause transitions to PAUSED
        engine.startPlay()
        assertFalse(engine.resumeFromPause())
        assertEquals(GameState.PLAYING, engine.state)

        val paddleBeforePause = engine.paddleX
        engine.togglePause()
        assertEquals(GameState.PAUSED, engine.state)

        // While PAUSED, changing paddle target and stepping does not move paddleX
        engine.setPaddleTarget(110f)
        repeat(30) { engine.step(0.016f) }
        assertEquals(paddleBeforePause, engine.paddleX, 0.0001f)

        // togglePause resumes PLAYING
        engine.togglePause()
        assertEquals(GameState.PLAYING, engine.state)

        // Reach GAME_OVER and verify togglePause, pauseIfPlaying, and resumeFromPause are no-ops
        repeat(3) {
            val active = engine.balls.first()
            active.docked = false
            dropBallBelowBottom(active)
            engine.step(0.016f)
        }
        assertEquals(GameState.GAME_OVER, engine.state)

        engine.togglePause()
        assertEquals(GameState.GAME_OVER, engine.state)
        assertFalse(engine.pauseIfPlaying())
        assertEquals(GameState.GAME_OVER, engine.state)
        assertFalse(engine.resumeFromPause())
        assertEquals(GameState.GAME_OVER, engine.state)
    }

    @Test
    fun paddleTargetClampsToPlayfieldAndConvergesInReadyAndPlaying() {
        val minPaddleX = NeonBreakerEngine.PLAY_LEFT + NeonBreakerEngine.PADDLE_W * 0.5f
        val maxPaddleX = NeonBreakerEngine.PLAY_RIGHT - NeonBreakerEngine.PADDLE_W * 0.5f
        assertEquals(78f, minPaddleX, 0.0001f)
        assertEquals(462f, maxPaddleX, 0.0001f)

        val engine = NeonBreakerEngine(Random(42))

        engine.setPaddleTarget(-1000f)
        assertEquals(minPaddleX, engine.paddleTargetX, 0.0001f)
        engine.setPaddleTarget(0f)
        assertEquals(minPaddleX, engine.paddleTargetX, 0.0001f)
        engine.setPaddleTarget(77.9f)
        assertEquals(minPaddleX, engine.paddleTargetX, 0.0001f)
        engine.setPaddleTarget(250f)
        assertEquals(250f, engine.paddleTargetX, 0.0001f)
        engine.setPaddleTarget(462.1f)
        assertEquals(maxPaddleX, engine.paddleTargetX, 0.0001f)
        engine.setPaddleTarget(NeonBreakerEngine.WORLD_W)
        assertEquals(maxPaddleX, engine.paddleTargetX, 0.0001f)
        engine.setPaddleTarget(9999f)
        assertEquals(maxPaddleX, engine.paddleTargetX, 0.0001f)

        // READY: paddleX converges toward paddleTargetX and keeps docked ball aligned
        engine.setPaddleTarget(-500f)
        repeat(40) {
            engine.step(0.016f)
            assertTrue(engine.paddleX in minPaddleX..maxPaddleX)
            assertEquals(engine.paddleX, engine.balls.first().x, 0.0001f)
        }
        assertEquals(minPaddleX, engine.paddleX, 0.5f)

        // PLAYING: paddleX converges to both clamped extremes without exceeding bounds
        engine.startPlay()
        engine.setPaddleTarget(5000f)
        repeat(40) {
            // Keep ball high so life does not end during paddle convergence check
            engine.balls.first().y = 400f
            engine.balls.first().vy = 0f
            engine.balls.first().vx = 0f
            engine.step(0.016f)
            assertTrue(engine.paddleX in minPaddleX..maxPaddleX)
        }
        assertEquals(maxPaddleX, engine.paddleX, 0.5f)

        engine.setPaddleTarget(-5000f)
        repeat(40) {
            engine.balls.first().y = 400f
            engine.balls.first().vy = 0f
            engine.balls.first().vx = 0f
            engine.step(0.016f)
            assertTrue(engine.paddleX in minPaddleX..maxPaddleX)
        }
        assertEquals(minPaddleX, engine.paddleX, 0.5f)
    }

    @Test
    fun ballLaunchAnglesAndSpeedsStayWithinBoundsAcrossSeeds() {
        val maxAngleRad = 28f * (PI.toFloat() / 180f)
        for (seed in 0 until 50) {
            val engine = NeonBreakerEngine(Random(seed))
            engine.startPlay()

            val wave1Ball = engine.balls.first()
            assertLaunchVelocityValid(wave1Ball, NeonBreakerEngine.BASE_BALL_SPEED, maxAngleRad, seed, wave = 1)

            // Advance to wave 2 and verify increased wave speed and same angle bounds
            engine.bricks.clear()
            engine.step(0.016f)
            val wave2Ball = engine.balls.first()
            assertLaunchVelocityValid(
                wave2Ball,
                NeonBreakerEngine.BASE_BALL_SPEED + 35f,
                maxAngleRad,
                seed,
                wave = 2
            )
        }
    }

    @Test
    fun paddleBouncePreservesSpeedAndRespectsMaxBounceAngle() {
        val maxBounceRad = 62f * (PI.toFloat() / 180f)
        val incomingVx = 120f
        val incomingVy = -500f
        val expectedSpeed = sqrt(incomingVx * incomingVx + incomingVy * incomingVy)

        val offsets = listOf(
            0f,
            -NeonBreakerEngine.PADDLE_W * 0.5f,
            NeonBreakerEngine.PADDLE_W * 0.5f
        )

        for (offset in offsets) {
            val engine = NeonBreakerEngine(Random(42))
            engine.startPlay()
            val ball = engine.balls.first()
            ball.x = engine.paddleX + offset
            ball.y = NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H * 0.5f + NeonBreakerEngine.BALL_RADIUS + 2f
            ball.vx = incomingVx
            ball.vy = incomingVy

            // Position directly above target contact point accounting for one-frame horizontal travel
            ball.x -= incomingVx * 0.016f
            engine.step(0.016f)

            assertEquals("Speed must be preserved on paddle bounce", expectedSpeed, ballSpeed(ball), 0.05f)
            assertTrue("Ball must rebound upward", ball.vy > 0f)
            assertTrue(
                "Vertical speed must respect 62 deg cap",
                ball.vy >= cos(maxBounceRad) * expectedSpeed - 0.05f
            )
            val bounceAngle = atan2(ball.vx, ball.vy)
            assertTrue("Bounce angle $bounceAngle out of [-62, +62] deg", abs(bounceAngle) <= maxBounceRad + 0.005f)

            when {
                offset == 0f -> {
                    assertEquals(0f, ball.vx, 0.1f)
                    assertEquals(expectedSpeed, ball.vy, 0.1f)
                }
                offset < 0f -> {
                    assertTrue("Left edge hit must rebound left", ball.vx < 0f)
                    assertEquals(-maxBounceRad, bounceAngle, 0.01f)
                }
                else -> {
                    assertTrue("Right edge hit must rebound right", ball.vx > 0f)
                    assertEquals(maxBounceRad, bounceAngle, 0.01f)
                }
            }
        }
    }

    @Test
    fun wallBouncesPreserveSpeedAndClampBallInsidePlayfield() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        // Keep one brick far away so wall tests never trigger brick collision or wave clear
        val keeper = engine.bricks.first()
        engine.bricks.retainAll { it == keeper }

        val ball = engine.balls.first()

        // Left wall bounce
        ball.x = NeonBreakerEngine.PLAY_LEFT + NeonBreakerEngine.BALL_RADIUS + 1f
        ball.y = 400f
        ball.vx = -420f
        ball.vy = 220f
        val leftSpeed = ballSpeed(ball)
        engine.step(0.016f)
        assertEquals(NeonBreakerEngine.PLAY_LEFT + NeonBreakerEngine.BALL_RADIUS, ball.x, 0.0001f)
        assertTrue(ball.vx > 0f)
        assertEquals(leftSpeed, ballSpeed(ball), 0.05f)

        // Right wall bounce
        ball.x = NeonBreakerEngine.PLAY_RIGHT - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.y = 400f
        ball.vx = 420f
        ball.vy = 220f
        val rightSpeed = ballSpeed(ball)
        engine.step(0.016f)
        assertEquals(NeonBreakerEngine.PLAY_RIGHT - NeonBreakerEngine.BALL_RADIUS, ball.x, 0.0001f)
        assertTrue(ball.vx < 0f)
        assertEquals(rightSpeed, ballSpeed(ball), 0.05f)

        // Top wall bounce
        ball.x = 270f
        ball.y = NeonBreakerEngine.PLAY_TOP - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 200f
        ball.vy = 420f
        val topSpeed = ballSpeed(ball)
        engine.step(0.016f)
        assertEquals(NeonBreakerEngine.PLAY_TOP - NeonBreakerEngine.BALL_RADIUS, ball.y, 0.0001f)
        assertTrue(ball.vy < 0f)
        assertEquals(topSpeed, ballSpeed(ball), 0.05f)
    }

    @Test
    fun brickCollisionEnforcesVerticalSpeedFloorForShallowHits() {
        // Shallow upward vy (+40f) hitting the side of an isolated brick is lifted to +150f
        val upwardEngine = NeonBreakerEngine(Random(42))
        upwardEngine.startPlay()
        val upwardTarget = upwardEngine.bricks.last()
        val upwardKeeper = upwardEngine.bricks.first()
        upwardEngine.bricks.retainAll { it == upwardTarget || it == upwardKeeper }
        val upwardBall = upwardEngine.balls.first()
        upwardBall.x = upwardTarget.rect.x - NeonBreakerEngine.BALL_RADIUS - 2f
        upwardBall.y = upwardTarget.rect.centerY
        upwardBall.vx = 480f
        upwardBall.vy = 40f

        upwardEngine.step(0.016f)
        assertTrue("Expected vy >= 150f after shallow upward side hit", upwardBall.vy >= 150f - 0.001f)
        assertEquals(150f, upwardBall.vy, 0.001f)

        // Shallow downward vy (-40f) hitting the side of an isolated brick is lifted to -150f
        val downwardEngine = NeonBreakerEngine(Random(42))
        downwardEngine.startPlay()
        val downwardTarget = downwardEngine.bricks.last()
        val downwardKeeper = downwardEngine.bricks.first()
        downwardEngine.bricks.retainAll { it == downwardTarget || it == downwardKeeper }
        val downwardBall = downwardEngine.balls.first()
        downwardBall.x = downwardTarget.rect.x - NeonBreakerEngine.BALL_RADIUS - 2f
        downwardBall.y = downwardTarget.rect.centerY
        downwardBall.vx = 480f
        downwardBall.vy = -40f

        downwardEngine.step(0.016f)
        assertTrue("Expected |vy| >= 150f after shallow downward side hit", abs(downwardBall.vy) >= 150f - 0.001f)
        assertEquals(-150f, downwardBall.vy, 0.001f)
    }

    @Test
    fun stepClampsNegativeAndOversizedDeltaTime() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        val keeper = engine.bricks.first()
        engine.bricks.retainAll { it == keeper }

        val ball = engine.balls.first()
        ball.x = 270f
        ball.y = 350f
        ball.vx = 200f
        ball.vy = 300f

        val elapsedBefore = engine.elapsed
        engine.step(-0.5f)
        assertEquals(elapsedBefore, engine.elapsed, 0.0001f)
        assertEquals(270f, ball.x, 0.0001f)
        assertEquals(350f, ball.y, 0.0001f)

        engine.step(5.0f)
        assertEquals(elapsedBefore + 0.033f, engine.elapsed, 0.0001f)
        assertEquals(270f + 200f * 0.033f, ball.x, 0.001f)
        assertEquals(350f + 300f * 0.033f, ball.y, 0.001f)
    }

    @Test
    fun waveProgressionIntroducesSpecialBricksAndVariesPlacement() {
        val engine = NeonBreakerEngine(Random(42))

        // Wave 1: Multiball, Wide (Expand), Explosive
        val wave1Specials = engine.bricks.filter { it.type != BrickType.NORMAL && it.type != BrickType.ARMORED }
        assertTrue(wave1Specials.any { it.type == BrickType.MULTIBALL })
        assertTrue(wave1Specials.any { it.type == BrickType.EXPAND })
        assertTrue(wave1Specials.any { it.type == BrickType.EXPLOSIVE })
        val wave1MultiballCoords = wave1Specials.filter { it.type == BrickType.MULTIBALL }.map { it.gridRow to it.gridCol }

        // Wave 2: introduces Laser & Shield with varied placement
        engine.loadWaveForPreview(2)
        val wave2Specials = engine.bricks.filter { it.type != BrickType.NORMAL && it.type != BrickType.ARMORED }
        assertTrue(wave2Specials.any { it.type == BrickType.LASER })
        assertTrue(wave2Specials.any { it.type == BrickType.SHIELD })
        assertTrue(wave2Specials.none { it.type == BrickType.PIERCE })
        assertTrue(wave2Specials.none { it.type == BrickType.EXTRA_LIFE })
        val wave2MultiballCoords = wave2Specials.filter { it.type == BrickType.MULTIBALL }.map { it.gridRow to it.gridCol }
        assertFalse("Wave 2 multiball placement should vary from Wave 1", wave1MultiballCoords == wave2MultiballCoords)

        // Wave 3: introduces Pierce & rare Extra Life
        engine.loadWaveForPreview(3)
        val wave3Specials = engine.bricks.filter { it.type != BrickType.NORMAL && it.type != BrickType.ARMORED }
        assertTrue(wave3Specials.any { it.type == BrickType.PIERCE })
        assertTrue(wave3Specials.any { it.type == BrickType.EXTRA_LIFE })
        assertTrue(wave3Specials.any { it.type == BrickType.LASER })
        assertTrue(wave3Specials.any { it.type == BrickType.SHIELD })
        assertTrue(wave3Specials.any { it.type == BrickType.EXPAND })
        assertTrue(wave3Specials.any { it.type == BrickType.EXPLOSIVE })
        assertTrue(wave3Specials.any { it.type == BrickType.MULTIBALL })

        // Wave 4 does not spawn rare Extra Life (appears every 3rd wave from Wave 3)
        engine.loadWaveForPreview(4)
        assertTrue(engine.bricks.none { it.type == BrickType.EXTRA_LIFE })
        assertTrue(engine.bricks.any { it.type == BrickType.PIERCE })
    }

    @Test
    fun firstTenWavesHaveDistinctSilhouettesFitPlayfieldAndAreCompletable() {
        val engine = NeonBreakerEngine(Random(42))
        val occupancySets = mutableListOf<Set<Pair<Int, Int>>>()
        val typedLayouts = mutableListOf<Set<Triple<Int, Int, BrickType>>>()

        for (wave in 1..NeonBreakerEngine.UNIQUE_WAVE_COUNT) {
            engine.loadWaveForPreview(wave)
            assertEquals("WAVE $wave", engine.waveBannerText)
            assertTrue("Wave $wave must spawn bricks", engine.bricks.isNotEmpty())

            val occupancy = engine.bricks.map { it.gridRow to it.gridCol }.toSet()
            val typedLayout = engine.bricks.map { Triple(it.gridRow, it.gridCol, it.type) }.toSet()
            assertEquals("Wave $wave must not place two bricks in the same cell", engine.bricks.size, occupancy.size)

            occupancySets.add(occupancy)
            typedLayouts.add(typedLayout)

            for (i in engine.bricks.indices) {
                val a = engine.bricks[i]
                assertTrue("Wave $wave brick $i left bound violated: ${a.rect}", a.rect.x >= NeonBreakerEngine.PLAY_LEFT)
                assertTrue("Wave $wave brick $i right bound violated: ${a.rect}", a.rect.right <= NeonBreakerEngine.PLAY_RIGHT)
                assertTrue("Wave $wave brick $i top bound violated: ${a.rect}", a.rect.top <= NeonBreakerEngine.PLAY_TOP)
                assertTrue(
                    "Wave $wave brick $i sits too close to paddle: ${a.rect}",
                    a.rect.y >= NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H + NeonBreakerEngine.BALL_RADIUS * 4f,
                )
                assertTrue("Wave $wave brick $i width must exceed ball diameter", a.rect.w > NeonBreakerEngine.BALL_RADIUS * 2f)
                assertTrue("Wave $wave brick $i height must be positive", a.rect.h > 0f)
                assertTrue("Wave $wave brick $i HP must be destructible (1..2)", a.hp in 1..2 && a.hp == a.maxHp)
                assertTrue("Wave $wave brick $i row out of range", a.gridRow in 0 until NeonBreakerEngine.MAX_BRICK_ROWS)
                assertTrue("Wave $wave brick $i col out of range", a.gridCol in 0 until NeonBreakerEngine.BRICK_COLS)

                for (j in i + 1 until engine.bricks.size) {
                    val b = engine.bricks[j]
                    val overlaps = a.rect.x < b.rect.right &&
                        a.rect.right > b.rect.x &&
                        a.rect.y < b.rect.top &&
                        a.rect.top > b.rect.y
                    assertFalse("Wave $wave bricks $i and $j overlap", overlaps)
                }
            }
        }

        // Level 1 and Level 2 must differ explicitly
        assertFalse("Wave 1 and Wave 2 occupancy must differ", occupancySets[0] == occupancySets[1])
        assertFalse("Wave 1 and Wave 2 typed layouts must differ", typedLayouts[0] == typedLayouts[1])

        // All 10 waves must have distinct brick occupancy silhouettes and typed layouts
        assertEquals(
            "Expected ${NeonBreakerEngine.UNIQUE_WAVE_COUNT} distinct brick silhouettes across Waves 1..10",
            NeonBreakerEngine.UNIQUE_WAVE_COUNT,
            occupancySets.toSet().size,
        )
        assertEquals(
            "Expected ${NeonBreakerEngine.UNIQUE_WAVE_COUNT} distinct typed layouts across Waves 1..10",
            NeonBreakerEngine.UNIQUE_WAVE_COUNT,
            typedLayouts.toSet().size,
        )

        // Every wave 1..10 is completable via normal play progression and advances cleanly
        engine.resetGame(startImmediately = true)
        for (expectedWave in 1..NeonBreakerEngine.UNIQUE_WAVE_COUNT) {
            assertEquals(expectedWave, engine.wave)
            assertTrue("Wave $expectedWave should have active bricks", engine.bricks.isNotEmpty())
            val finalBrick = engine.bricks.last()
            engine.bricks.retainAll { it == finalBrick }
            hitBrickFromBelow(engine, finalBrick)
            if (finalBrick.hp > 0) {
                hitBrickFromBelow(engine, finalBrick)
            }
            assertEquals(expectedWave + 1, engine.wave)
            assertTrue("Wave ${expectedWave + 1} should spawn after clearing Wave $expectedWave", engine.bricks.isNotEmpty())
        }
    }

    @Test
    fun wavesAfterTenCycleSilhouettesAndPreserveExtraLifeCadence() {
        val engine = NeonBreakerEngine(Random(42))
        val baseOccupancies = (1..NeonBreakerEngine.UNIQUE_WAVE_COUNT).map { wave ->
            engine.loadWaveForPreview(wave)
            engine.bricks.map { it.gridRow to it.gridCol }.toSet()
        }

        for (wave in 1..(NeonBreakerEngine.UNIQUE_WAVE_COUNT * 2)) {
            engine.loadWaveForPreview(wave)
            val expectedOccupancy = baseOccupancies[(wave - 1) % NeonBreakerEngine.UNIQUE_WAVE_COUNT]
            val actualOccupancy = engine.bricks.map { it.gridRow to it.gridCol }.toSet()
            assertEquals("Wave $wave should cycle layout ${((wave - 1) % NeonBreakerEngine.UNIQUE_WAVE_COUNT) + 1}", expectedOccupancy, actualOccupancy)

            val shouldHaveExtraLife = wave >= 3 && wave % 3 == 0
            val extraLifeCount = engine.bricks.count { it.type == BrickType.EXTRA_LIFE }
            if (shouldHaveExtraLife) {
                assertEquals("Wave $wave should contain exactly 1 EXTRA_LIFE brick", 1, extraLifeCount)
            } else {
                assertEquals("Wave $wave must not contain EXTRA_LIFE bricks", 0, extraLifeCount)
            }
        }
    }

    @Test
    fun widePaddleExpandsClampsAtArenaEdgesAndShrinksOnExpiry() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        keepBallSafelyAloft(engine)

        // Move paddle to far-left normal edge first
        val normalMinX = NeonBreakerEngine.PLAY_LEFT + NeonBreakerEngine.PADDLE_W * 0.5f
        engine.setPaddleTarget(-500f)
        repeat(40) {
            keepBallSafelyAloft(engine)
            engine.step(0.016f)
        }
        assertEquals(normalMinX, engine.paddleX, 0.5f)

        // Drop and catch an EXPAND capsule
        val expandBrick = engine.bricks.first { it.type == BrickType.EXPAND }
        val keeper = engine.bricks.first { it.type == BrickType.NORMAL }
        engine.bricks.retainAll { it == expandBrick || it == keeper }
        hitBrickFromBelow(engine, expandBrick)
        assertEquals(1, engine.capsules.size)
        assertEquals(PowerUpType.EXPAND, engine.capsules.first().type)

        // Position capsule right above paddle so it gets caught
        engine.capsules.first().x = engine.paddleX
        engine.capsules.first().y = NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H * 0.5f + 4f
        val events = mutableListOf<NeonBreakerEvent>()
        engine.clearPendingEvents()
        keepBallSafelyAloft(engine)
        engine.step(0.016f)
        engine.drainEvents(events)

        assertTrue(engine.isExpandActive)
        assertTrue(events.any { it is NeonBreakerEvent.PowerUpCollected && it.type == PowerUpType.EXPAND })
        assertTrue(engine.capsules.isEmpty())

        val wideMinX = NeonBreakerEngine.PLAY_LEFT + NeonBreakerEngine.WIDE_PADDLE_W * 0.5f
        val wideMaxX = NeonBreakerEngine.PLAY_RIGHT - NeonBreakerEngine.WIDE_PADDLE_W * 0.5f
        assertEquals(106f, wideMinX, 0.001f)
        assertEquals(434f, wideMaxX, 0.001f)

        // setPaddleTarget immediately clamps to expanded bounds
        engine.setPaddleTarget(-1000f)
        assertEquals(wideMinX, engine.paddleTargetX, 0.001f)
        engine.setPaddleTarget(1000f)
        assertEquals(wideMaxX, engine.paddleTargetX, 0.001f)

        // Stepping smoothly expands paddleWidth to WIDE_PADDLE_W while keeping edges strictly inside arena
        engine.setPaddleTarget(-1000f)
        repeat(30) {
            keepBallSafelyAloft(engine)
            engine.step(0.016f)
            assertTrue(engine.paddleX - engine.paddleWidth * 0.5f >= NeonBreakerEngine.PLAY_LEFT - 0.01f)
            assertTrue(engine.paddleX + engine.paddleWidth * 0.5f <= NeonBreakerEngine.PLAY_RIGHT + 0.01f)
        }
        assertEquals(NeonBreakerEngine.WIDE_PADDLE_W, engine.paddleWidth, 0.5f)
        assertEquals(wideMinX, engine.paddleX, 0.5f)

        // Step past EXPAND_DURATION to verify expiry restores normal width and bounds
        repeat(420) {
            keepBallSafelyAloft(engine)
            engine.step(0.030f)
        }
        assertFalse(engine.isExpandActive)
        assertEquals(NeonBreakerEngine.PADDLE_W, engine.paddleWidth, 0.5f)
        engine.setPaddleTarget(-1000f)
        assertEquals(normalMinX, engine.paddleTargetX, 0.001f)
    }

    @Test
    fun laserPaddleAutoFiresBoltsDamagesNormalAndArmoredBricksAndExpires() {
        val engine = NeonBreakerEngine(Random(42))
        engine.loadWaveForPreview(2)
        engine.startPlay()

        // Keep one normal brick above left turret and one 2-HP armored brick above right turret
        val leftTurretX = engine.paddleX - NeonBreakerEngine.PADDLE_W * 0.5f + 10f
        val rightTurretX = engine.paddleX + NeonBreakerEngine.PADDLE_W * 0.5f - 10f
        val normalTarget = BrickEntity(
            rect = RectF(leftTurretX - 30f, 340f, 60f, 30f),
            hp = 1,
            maxHp = 1,
            colorRgb = 0x38BDF8,
            type = BrickType.NORMAL,
        )
        val armoredTarget = BrickEntity(
            rect = RectF(rightTurretX - 30f, 340f, 60f, 30f),
            hp = 2,
            maxHp = 2,
            colorRgb = 0xA78BFA,
            type = BrickType.ARMORED,
        )
        val farKeeper = BrickEntity(
            rect = RectF(20f, 700f, 60f, 30f),
            hp = 1,
            maxHp = 1,
            colorRgb = 0x38BDF8,
            type = BrickType.NORMAL,
        )
        engine.bricks.clear()
        engine.bricks.addAll(listOf(normalTarget, armoredTarget, farKeeper))

        engine.activatePowerUp(PowerUpType.LASER)
        assertTrue(engine.isLaserActive)
        val events = mutableListOf<NeonBreakerEvent>()
        engine.clearPendingEvents()

        // Step enough for first volley to fire and impact both targets
        repeat(30) {
            keepBallSafelyAloft(engine, y = 220f, x = 40f)
            engine.step(0.016f)
        }
        engine.drainEvents(events)

        assertTrue("Expected LaserFired event", events.any { it is NeonBreakerEvent.LaserFired })
        assertFalse("Normal brick must be broken by laser bolt", engine.bricks.contains(normalTarget))
        assertTrue("Armored brick must survive 1st bolt at 1 HP", engine.bricks.contains(armoredTarget))
        assertEquals(1, armoredTarget.hp)

        // Step through a second volley (~0.38s + travel time) to break the damaged armored brick
        repeat(35) {
            keepBallSafelyAloft(engine, y = 220f, x = 40f)
            engine.step(0.016f)
        }
        assertFalse("Armored brick must break on 2nd laser bolt", engine.bricks.contains(armoredTarget))

        // Unobstructed bolts despawn cleanly at PLAY_TOP and firing stops after LASER_DURATION
        repeat(350) {
            keepBallSafelyAloft(engine, y = 220f, x = 40f)
            engine.step(0.030f)
        }
        assertFalse(engine.isLaserActive)
        assertTrue("All bolts must clear after laser expires", engine.lasers.isEmpty())
    }

    @Test
    fun explosiveBrickDetonates3x3NeighborsAndChainsAdjacentExplosives() {
        val engine = NeonBreakerEngine(Random(42))
        engine.loadWaveForPreview(3)
        engine.startPlay()

        // Wave 3 has two adjacent Explosive bricks at (2, 3) and (3, 3), plus Armored at (1, 2) and (1, 4)
        val expA = engine.bricks.first { it.gridRow == 2 && it.gridCol == 3 }
        val expB = engine.bricks.first { it.gridRow == 3 && it.gridCol == 3 }
        assertEquals(BrickType.EXPLOSIVE, expA.type)
        assertEquals(BrickType.EXPLOSIVE, expB.type)

        val armoredNeighbor = engine.bricks.first { it.gridRow == 1 && it.gridCol == 2 }
        assertEquals(BrickType.ARMORED, armoredNeighbor.type)
        assertEquals(2, armoredNeighbor.hp)

        val normalNeighborOfChain = engine.bricks.first { it.gridRow == 4 && it.gridCol == 3 }
        val distantBrick = engine.bricks.first { it.gridRow == 0 && it.gridCol == 0 }

        // Clear bricks strictly below (2, 3) only? Instead hit expA directly from below after clearing (3, 3)?
        // No! Keep (3, 3) and strike expA from the left-bottom corner by placing ball directly overlapping expA!
        val events = mutableListOf<NeonBreakerEvent>()
        engine.clearPendingEvents()
        val ball = engine.balls.first()
        ball.x = expA.rect.centerX
        ball.y = expA.rect.centerY
        ball.vx = 0f
        ball.vy = 450f
        engine.step(0.001f)
        engine.drainEvents(events)

        val explosions = events.filterIsInstance<NeonBreakerEvent.ExplosionTriggered>()
        assertEquals("Expected primary + chained explosion", 2, explosions.size)
        assertEquals(listOf(0, 1), explosions.map { it.chainDepth })

        assertFalse("Primary explosive must be removed", engine.bricks.contains(expA))
        assertFalse("Adjacent explosive must chain-detonate", engine.bricks.contains(expB))
        assertFalse("3x3 neighbor of chained explosive must break", engine.bricks.contains(normalNeighborOfChain))
        assertTrue("Armored 2-HP neighbor takes 1 damage and survives cracked", engine.bricks.contains(armoredNeighbor))
        assertEquals(1, armoredNeighbor.hp)
        assertTrue("Distant brick outside 3x3 blast must remain untouched", engine.bricks.contains(distantBrick))
        assertEquals(2, distantBrick.hp)
        assertTrue("Expected orange explosion ring", engine.rings.any { it.colorRgb == NeonBreakerPalette.BRICK_EXPLOSIVE })
        assertTrue("Expected explosion shake", engine.shakeIntensity >= 8.5f)
    }

    @Test
    fun piercingBallPlowsThroughNormalAndArmoredBricksWithoutDeflectingAndStillBouncesWallsAndPaddle() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        engine.activatePowerUp(PowerUpType.PIERCE)
        assertTrue(engine.isPierceActive)

        // Stack a 1-HP normal brick and a 2-HP armored brick along x = 270
        val lowerBrick = BrickEntity(RectF(240f, 360f, 60f, 30f), hp = 1, maxHp = 1, colorRgb = 0x38BDF8, type = BrickType.NORMAL)
        val armoredBrick = BrickEntity(RectF(240f, 410f, 60f, 30f), hp = 2, maxHp = 2, colorRgb = 0xA78BFA, type = BrickType.ARMORED)
        val keeper = BrickEntity(RectF(20f, 700f, 60f, 30f), hp = 1, maxHp = 1, colorRgb = 0x38BDF8, type = BrickType.NORMAL)
        engine.bricks.clear()
        engine.bricks.addAll(listOf(lowerBrick, armoredBrick, keeper))

        val ball = engine.balls.first()
        ball.x = 270f
        ball.y = 330f
        ball.vx = 0f
        ball.vy = 500f

        repeat(20) { engine.step(0.016f) }

        assertFalse("Piercing ball must destroy normal brick", engine.bricks.contains(lowerBrick))
        assertFalse("Piercing ball must break armored brick cleanly in one pass", engine.bricks.contains(armoredBrick))
        assertEquals("Piercing ball must not deflect horizontally", 0f, ball.vx, 0.001f)
        assertEquals("Piercing ball must maintain upward vy through bricks", 500f, ball.vy, 0.001f)

        // Piercing ball still bounces cleanly off top wall
        ball.x = 270f
        ball.y = NeonBreakerEngine.PLAY_TOP - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 500f
        engine.step(0.016f)
        assertTrue("Piercing ball must still bounce off top wall", ball.vy < 0f)

        // Piercing ball still bounces cleanly off paddle
        ball.x = engine.paddleX
        ball.y = NeonBreakerEngine.PADDLE_Y + NeonBreakerEngine.PADDLE_H * 0.5f + NeonBreakerEngine.BALL_RADIUS + 2f
        ball.vx = 0f
        ball.vy = -500f
        engine.step(0.016f)
        assertTrue("Piercing ball must still bounce off paddle", ball.vy > 0f)

        // After PIERCE_DURATION expires, ball deflects normally off bricks again
        repeat(260) {
            keepBallSafelyAloft(engine, x = 270f, y = 300f)
            engine.step(0.030f)
        }
        assertFalse(engine.isPierceActive)
        val normalBrick = BrickEntity(RectF(240f, 400f, 60f, 30f), hp = 1, maxHp = 1, colorRgb = 0x38BDF8, type = BrickType.NORMAL)
        engine.bricks.add(normalBrick)
        ball.x = 270f
        ball.y = normalBrick.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
        ball.vx = 0f
        ball.vy = 450f
        engine.step(0.016f)
        assertTrue("After pierce expiry, ball must deflect downward off brick", ball.vy < 0f)
    }

    @Test
    fun safetyShieldSavesTwoMissedBallsThenDissipates() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        engine.activatePowerUp(PowerUpType.SHIELD)
        assertTrue(engine.isShieldActive)
        assertEquals(NeonBreakerEngine.SHIELD_MAX_CHARGES, engine.shieldCharges)

        val events = mutableListOf<NeonBreakerEvent>()
        engine.clearPendingEvents()

        // First missed ball bounces off shield (2 -> 1 charge, 3 lives intact)
        val ball = engine.balls.first()
        ball.x = 120f
        ball.y = NeonBreakerEngine.SHIELD_Y + NeonBreakerEngine.BALL_RADIUS + 2f
        ball.vx = 140f
        ball.vy = -480f
        engine.step(0.016f)
        engine.drainEvents(events)

        assertEquals(1, engine.shieldCharges)
        assertEquals(3, engine.lives)
        assertTrue("Shield must bounce ball upward", ball.vy > 0f)
        assertTrue(events.any { it is NeonBreakerEvent.ShieldBounce && it.remainingCharges == 1 })
        events.clear()

        // Second missed ball bounces off shield and consumes final charge (1 -> 0)
        ball.x = 380f
        ball.y = NeonBreakerEngine.SHIELD_Y + NeonBreakerEngine.BALL_RADIUS + 2f
        ball.vx = -120f
        ball.vy = -480f
        engine.step(0.016f)
        engine.drainEvents(events)

        assertEquals(0, engine.shieldCharges)
        assertFalse(engine.isShieldActive)
        assertEquals(3, engine.lives)
        assertTrue("Shield must bounce second ball upward", ball.vy > 0f)
        assertTrue(events.any { it is NeonBreakerEvent.ShieldBounce && it.remainingCharges == 0 })

        // Third missed ball now passes through and costs a life
        dropBallBelowBottom(ball)
        engine.step(0.016f)
        assertEquals(2, engine.lives)
    }

    @Test
    fun extraLifeGrantsLifeUpToCapThenAwardsBonusPoints() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        assertEquals(3, engine.lives)

        engine.activatePowerUp(PowerUpType.EXTRA_LIFE)
        assertEquals(4, engine.lives)

        engine.activatePowerUp(PowerUpType.EXTRA_LIFE)
        assertEquals(NeonBreakerEngine.MAX_LIVES, engine.lives)

        // At max lives (5), catching another Extra Life awards +500 bonus without exceeding 5 lives
        val scoreBefore = engine.score
        engine.activatePowerUp(PowerUpType.EXTRA_LIFE)
        assertEquals(NeonBreakerEngine.MAX_LIVES, engine.lives)
        assertEquals(scoreBefore + NeonBreakerEngine.EXTRA_LIFE_MAX_BONUS, engine.score)
    }

    @Test
    fun missedCapsuleDespawnsSafelyWithoutLosingLifeOrCombo() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        // Build combo = 1
        hitBrickFromBelow(engine, engine.bricks.last())
        assertEquals(1, engine.combo)

        // Spawn capsule far from paddle and let it fall past PLAY_BOTTOM
        engine.setPaddleTarget(120f)
        engine.capsules.add(
            PowerUpCapsuleEntity(
                x = 460f,
                y = NeonBreakerEngine.PLAY_BOTTOM + 4f,
                type = PowerUpType.LASER,
                colorRgb = NeonBreakerPalette.POWERUP_LASER,
            )
        )
        repeat(20) {
            keepBallSafelyAloft(engine)
            engine.step(0.020f)
        }

        assertTrue("Missed capsule must despawn", engine.capsules.isEmpty())
        assertFalse("Missed capsule must not activate buff", engine.isLaserActive)
        assertEquals(3, engine.lives)
        assertEquals(1, engine.combo)
    }

    @Test
    fun recatchingActiveBuffRefreshesTimerWithoutInfiniteStacking() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        engine.activatePowerUp(PowerUpType.EXPAND)
        engine.activatePowerUp(PowerUpType.LASER)
        engine.activatePowerUp(PowerUpType.PIERCE)
        engine.activatePowerUp(PowerUpType.SHIELD)
        engine.shieldCharges = 1

        // Let timers tick down for 3 seconds
        repeat(100) {
            keepBallSafelyAloft(engine)
            engine.step(0.030f)
        }
        assertTrue(engine.expandTimer < NeonBreakerEngine.EXPAND_DURATION - 2f)
        assertTrue(engine.laserTimer < NeonBreakerEngine.LASER_DURATION - 2f)
        assertTrue(engine.pierceTimer < NeonBreakerEngine.PIERCE_DURATION - 2f)

        // Re-catching resets each timer to its base duration (never stacks beyond base duration)
        engine.activatePowerUp(PowerUpType.EXPAND)
        engine.activatePowerUp(PowerUpType.LASER)
        engine.activatePowerUp(PowerUpType.PIERCE)
        engine.activatePowerUp(PowerUpType.SHIELD)

        assertEquals(NeonBreakerEngine.EXPAND_DURATION, engine.expandTimer, 0.001f)
        assertEquals(NeonBreakerEngine.LASER_DURATION, engine.laserTimer, 0.001f)
        assertEquals(NeonBreakerEngine.PIERCE_DURATION, engine.pierceTimer, 0.001f)
        assertEquals(NeonBreakerEngine.SHIELD_MAX_CHARGES, engine.shieldCharges)
    }

    @Test
    fun multiballEnforcesMaximumActiveBallCap() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        val multiballBrick = engine.bricks.first { it.type == BrickType.MULTIBALL }
        val keeper = engine.bricks.first { it.type == BrickType.NORMAL }
        engine.bricks.retainAll { it == multiballBrick || it == keeper }

        // Pre-populate to MAX_ACTIVE_BALLS - 1 so breaking multiball can only spawn 1 extra ball
        while (engine.balls.size < NeonBreakerEngine.MAX_ACTIVE_BALLS - 1) {
            engine.balls.add(BallEntity(200f, 350f, 0f, 100f, docked = false, colorRgb = 0xFFFFFF))
        }
        hitBrickFromBelow(engine, multiballBrick)
        assertEquals(NeonBreakerEngine.MAX_ACTIVE_BALLS, engine.balls.size)

        // Another multiball at cap spawns 0 additional balls
        val secondMulti = BrickEntity(
            rect = RectF(240f, 500f, 60f, 30f),
            hp = 1,
            maxHp = 1,
            colorRgb = NeonBreakerPalette.ACCENT_GOLD,
            type = BrickType.MULTIBALL,
        )
        engine.bricks.add(secondMulti)
        hitBrickFromBelow(engine, secondMulti)
        assertEquals(NeonBreakerEngine.MAX_ACTIVE_BALLS, engine.balls.size)
    }

    @Test
    fun lifeLossWaveClearAndGameResetCleanUpBuffsLasersAndCapsulesCorrectly() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        // Activate all buffs, plus add a falling capsule and a laser bolt
        engine.activatePowerUp(PowerUpType.EXPAND)
        engine.activatePowerUp(PowerUpType.LASER)
        engine.activatePowerUp(PowerUpType.PIERCE)
        engine.activatePowerUp(PowerUpType.SHIELD)
        engine.capsules.add(PowerUpCapsuleEntity(200f, 400f, PowerUpType.EXPAND, NeonBreakerPalette.POWERUP_EXPAND))
        engine.lasers.add(LaserBoltEntity(200f, 300f))

        // 1. Wave clear clears capsules & lasers while preserving active buffs and shield
        engine.bricks.clear()
        engine.step(0.016f)
        assertEquals(2, engine.wave)
        assertTrue(engine.capsules.isEmpty())
        assertTrue(engine.lasers.isEmpty())
        assertTrue(engine.isExpandActive)
        assertTrue(engine.isLaserActive)
        assertTrue(engine.isPierceActive)
        assertEquals(NeonBreakerEngine.SHIELD_MAX_CHARGES, engine.shieldCharges)

        // 2. Losing a life clears EXPAND/LASER/PIERCE/lasers/capsules and restores paddleWidth,
        // while SHIELD persists until consumed!
        engine.capsules.add(PowerUpCapsuleEntity(200f, 400f, PowerUpType.LASER, NeonBreakerPalette.POWERUP_LASER))
        engine.lasers.add(LaserBoltEntity(200f, 300f))
        dropBallBelowBottom(engine.balls.first())
        engine.step(0.016f)

        assertEquals(2, engine.lives)
        assertFalse(engine.isExpandActive)
        assertFalse(engine.isLaserActive)
        assertFalse(engine.isPierceActive)
        assertEquals(NeonBreakerEngine.PADDLE_W, engine.paddleWidth, 0.001f)
        assertTrue(engine.capsules.isEmpty())
        assertTrue(engine.lasers.isEmpty())
        assertEquals("Shield must persist across life loss", NeonBreakerEngine.SHIELD_MAX_CHARGES, engine.shieldCharges)

        // 3. Starting a new run clears EVERYTHING including shield
        engine.activatePowerUp(PowerUpType.EXPAND)
        engine.capsules.add(PowerUpCapsuleEntity(200f, 400f, PowerUpType.PIERCE, NeonBreakerPalette.POWERUP_PIERCE))
        engine.lasers.add(LaserBoltEntity(200f, 300f))
        engine.resetGame(startImmediately = true)

        assertFalse(engine.isExpandActive)
        assertFalse(engine.isLaserActive)
        assertFalse(engine.isPierceActive)
        assertFalse(engine.isShieldActive)
        assertEquals(0, engine.shieldCharges)
        assertEquals(NeonBreakerEngine.PADDLE_W, engine.paddleWidth, 0.001f)
        assertTrue(engine.capsules.isEmpty())
        assertTrue(engine.lasers.isEmpty())
    }

    @Test
    fun armoredBrickDoesNotDoubleHitOnVariableFrameTimesteps() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        val armored = engine.bricks.first { it.type == BrickType.ARMORED }
        engine.bricks.retainAll { it == armored }
        val ball = engine.balls.first()
        ball.x = armored.rect.centerX
        ball.y = armored.rect.y - NeonBreakerEngine.BALL_RADIUS - 1f
        ball.vx = 0f
        ball.vy = 600f

        // Long frame penetrates deeply into the brick; short follow-up frame must not double-hit.
        engine.step(0.024f)
        assertTrue("Armored brick must survive first hit", engine.bricks.contains(armored))
        assertEquals(1, armored.hp)
        assertTrue("Ball must rebound downward after bottom hit", ball.vy < 0f)
        assertTrue(
            "Ball must be pushed strictly below brick bottom edge",
            ball.y + NeonBreakerEngine.BALL_RADIUS < armored.rect.y,
        )

        engine.step(0.008f)
        assertTrue("Armored brick must still survive after short follow-up frame", engine.bricks.contains(armored))
        assertEquals("Armored brick must not be double-hit in one bounce", 1, armored.hp)
        assertTrue("Ball must keep moving downward after bounce", ball.vy < 0f)
    }

    @Test
    fun deepSideImpactOnArmoredBrickBouncesHorizontallyAndPushesOut() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()

        val armored = engine.bricks.first { it.type == BrickType.ARMORED }
        engine.bricks.retainAll { it == armored }
        val ball = engine.balls.first()
        // Place ball center already inside the left half of the armored brick (deep side penetration).
        ball.x = armored.rect.x + 4f
        ball.y = armored.rect.centerY
        ball.vx = 480f
        ball.vy = 40f

        engine.step(0.004f)
        assertTrue("Armored brick must survive side hit", engine.bricks.contains(armored))
        assertEquals(1, armored.hp)
        assertTrue("Deep side hit must flip vx horizontally", ball.vx < 0f)
        assertTrue(
            "Ball must be pushed strictly outside the left edge of the brick",
            ball.x + NeonBreakerEngine.BALL_RADIUS < armored.rect.x,
        )
    }

    @Test
    fun ballTrailReusesNodesWithoutAllocatingAndSetReducedMotionIsIdempotent() {
        val engine = NeonBreakerEngine(Random(42))
        engine.startPlay()
        val keeper = engine.bricks.first()
        engine.bricks.retainAll { it == keeper }
        val ball = engine.balls.first()
        ball.x = 270f
        ball.y = 350f
        ball.vx = 180f
        ball.vy = 200f

        // Fill trail to capacity (10)
        repeat(10) { engine.step(0.016f) }
        assertEquals(10, ball.trail.size)
        val firstNodeBefore = ball.trail.first()

        // Next step must recycle the evicted oldest Vec2 instance
        engine.step(0.016f)
        assertEquals(10, ball.trail.size)
        assertTrue(
            "Ball trail must recycle Vec2 nodes instead of allocating per frame",
            ball.trail.last() === firstNodeBefore,
        )

        // Calling setReducedMotion(true) clears trails; repeating it is idempotent
        engine.setReducedMotion(true)
        assertTrue(ball.trail.isEmpty())
        engine.setReducedMotion(true)
        assertTrue(ball.trail.isEmpty())
        engine.step(0.016f)
        assertTrue(ball.trail.isEmpty())
    }

    private fun keepBallSafelyAloft(engine: NeonBreakerEngine, x: Float = 270f, y: Float = 260f) {
        val b = engine.balls.firstOrNull() ?: return
        b.x = x
        b.y = y
        b.vx = 0f
        b.vy = 0f
    }

    private fun hitBrickFromBelow(engine: NeonBreakerEngine, target: BrickEntity) {
        val ball = engine.balls.first()
        ball.x = target.rect.centerX
        ball.y = target.rect.y - NeonBreakerEngine.BALL_RADIUS - 2f
        ball.vx = 0f
        ball.vy = 450f
        engine.step(0.016f)
    }

    private fun dropBallBelowBottom(ball: BallEntity) {
        ball.x = 270f
        ball.y = NeonBreakerEngine.PLAY_BOTTOM - 30f
        ball.vx = 0f
        ball.vy = -500f
    }

    private fun ballSpeed(ball: BallEntity): Float {
        return sqrt(ball.vx * ball.vx + ball.vy * ball.vy)
    }

    private fun assertLaunchVelocityValid(
        ball: BallEntity,
        expectedSpeed: Float,
        maxAngleRad: Float,
        seed: Int,
        wave: Int
    ) {
        assertEquals("Seed $seed wave $wave speed mismatch", expectedSpeed, ballSpeed(ball), 0.05f)
        assertTrue("Seed $seed wave $wave must launch upward", ball.vy > 0f)
        val angle = atan2(ball.vx, ball.vy)
        assertTrue(
            "Seed $seed wave $wave launch angle |$angle| below minimum 0.14 rad",
            abs(angle) >= 0.14f - 0.0001f
        )
        assertTrue(
            "Seed $seed wave $wave launch angle |$angle| exceeds 28 deg",
            abs(angle) <= maxAngleRad + 0.0001f
        )
    }
}
