package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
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
}
