package com.happypuppy.orbitalbreak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OrbitalBreakEngineTest {
    @Test
    fun initialWaveCreates35BricksAndOneDockedBall() {
        val engine = OrbitalBreakEngine(Random(42))
        assertEquals(GameState.READY, engine.state)
        assertEquals(35, engine.bricks.size)
        assertEquals(1, engine.balls.size)
        assertTrue(engine.balls.first().docked)
    }

    @Test
    fun multiballBrickSpawnsExtraBalls() {
        val engine = OrbitalBreakEngine(Random(42))
        engine.startPlay()
        val target = engine.bricks.first { it.multiball }
        val keeper = engine.bricks.first { !it.multiball }
        engine.bricks.retainAll { it == target || it == keeper }
        val ball = engine.balls.first()
        ball.x = target.rect.centerX
        ball.y = target.rect.y - OrbitalBreakEngine.BALL_RADIUS - 2f
        ball.vx = 0f
        ball.vy = 400f

        repeat(5) { engine.step(0.016f) }
        assertEquals(3, engine.balls.size)
        assertTrue(engine.balls.none { it.docked })
    }

    @Test
    fun ballDestroysBrickAndIncreasesScore() {
        val engine = OrbitalBreakEngine(Random(42))
        engine.startPlay()
        val target = engine.bricks.last()
        val ball = engine.balls.first()
        ball.x = target.rect.centerX
        ball.y = target.rect.y - OrbitalBreakEngine.BALL_RADIUS - 2f
        ball.vx = 0f
        ball.vy = 400f

        repeat(10) { engine.step(0.016f) }
        assertTrue("Expected score > 0 after brick hit", engine.score > 0)
        assertEquals(34, engine.bricks.size)
        assertTrue("Expected spark particles on brick break", engine.particles.isNotEmpty())
    }
}
