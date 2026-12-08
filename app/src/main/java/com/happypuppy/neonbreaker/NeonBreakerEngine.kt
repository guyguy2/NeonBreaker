package com.happypuppy.neonbreaker

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class GameState { READY, PLAYING, PAUSED, GAME_OVER }

sealed class NeonBreakerEvent {
    data class PaddleHit(val x: Float, val relativeOffset: Float) : NeonBreakerEvent()
    data class BrickHit(val x: Float, val combo: Int) : NeonBreakerEvent()
    data class ArmoredBrickHit(val x: Float, val combo: Int) : NeonBreakerEvent()
    data class BrickBroken(val x: Float, val combo: Int, val multiball: Boolean) : NeonBreakerEvent()
    data class MultiballTriggered(val x: Float) : NeonBreakerEvent()
    data class LifeLost(val remainingLives: Int) : NeonBreakerEvent()
    data class WaveCleared(val newWave: Int) : NeonBreakerEvent()
    data object GameOver : NeonBreakerEvent()
}

data class Vec2(var x: Float, var y: Float)

data class RectF(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right: Float get() = x + w
    val top: Float get() = y + h
    val centerX: Float get() = x + w * 0.5f
    val centerY: Float get() = y + h * 0.5f
}

data class BallEntity(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var docked: Boolean,
    val colorRgb: Int,
    val trail: ArrayDeque<Vec2> = ArrayDeque()
)

data class BrickEntity(
    val rect: RectF,
    var hp: Int,
    val maxHp: Int,
    val colorRgb: Int,
    val multiball: Boolean,
    var hitFlash: Float = 0f
)

data class ParticleEntity(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    val maxLife: Float,
    val size: Float,
    val colorRgb: Int
)

data class RingEntity(
    val x: Float,
    val y: Float,
    val colorRgb: Int,
    var radius: Float = 10f,
    var life: Float = 0.42f,
    val maxLife: Float = 0.42f
)

data class PopupEntity(
    var x: Float,
    var y: Float,
    val text: String,
    val colorRgb: Int,
    var life: Float = 0.72f,
    val maxLife: Float = 0.72f
)

data class StarEntity(val x: Float, val y: Float, val r: Float, val phase: Float)

/**
 * Pure Kotlin game simulation (Y-up coordinate system: 540x960, bottom = 0, top = 960).
 * Zero Android or OpenGL dependencies so JVM unit tests run in milliseconds.
 */
class NeonBreakerEngine(
    private val rng: Random = Random.Default,
    initialHighScore: Int = 0,
    initialBestCombo: Int = 0,
) {
    companion object {
        const val WORLD_W = 540f
        const val WORLD_H = 960f

        // HUD occupies top 132px -> y = 828..960
        const val PLAY_LEFT = 16f
        const val PLAY_RIGHT = 524f
        const val PLAY_TOP = 828f
        const val PLAY_BOTTOM = 16f

        const val PADDLE_Y = 92f
        const val PADDLE_W = 124f
        const val PADDLE_H = 18f
        const val BALL_RADIUS = 9f
        const val BASE_BALL_SPEED = 520f

        val ROW_COLORS = intArrayOf(
            0xA78BFA,
            0xFB7185,
            0xFBBF24,
            0x34D399,
            0x38BDF8
        )
    }

    var state: GameState = GameState.READY
    var score: Int = 0
    var highScore: Int = max(0, initialHighScore)
    var combo: Int = 0
    var bestCombo: Int = 0
    var allTimeBestCombo: Int = max(0, initialBestCombo)
    var runStartHighScore: Int = highScore
        private set
    var runStartBestCombo: Int = allTimeBestCombo
        private set
    val isNewBestScore: Boolean
        get() = score > 0 && score > runStartHighScore
    val isNewBestCombo: Boolean
        get() = bestCombo > 0 && bestCombo > runStartBestCombo
    var reducedMotion: Boolean = false
        private set
    var lives: Int = 3
    var wave: Int = 1

    var paddleX: Float = 270f
    var paddleTargetX: Float = 270f
    var paddleFlash: Float = 0f
    var shakeIntensity: Float = 0f
    var waveBannerTimer: Float = 0f
    var waveBannerText: String = ""
    var elapsed: Float = 0f

    val balls = mutableListOf<BallEntity>()
    val bricks = mutableListOf<BrickEntity>()
    val particles = mutableListOf<ParticleEntity>()
    val rings = mutableListOf<RingEntity>()
    val popups = mutableListOf<PopupEntity>()
    val stars = mutableListOf<StarEntity>()
    private val pendingEvents = ArrayList<NeonBreakerEvent>(16)

    fun drainEvents(out: MutableList<NeonBreakerEvent>) {
        if (pendingEvents.isEmpty()) return
        out.addAll(pendingEvents)
        pendingEvents.clear()
    }

    fun clearPendingEvents() {
        pendingEvents.clear()
    }

    init {
        repeat(42) {
            stars.add(
                StarEntity(
                    x = rng.nextFloat() * WORLD_W,
                    y = rng.nextFloat() * PLAY_TOP,
                    r = 1.0f + rng.nextFloat() * 1.2f,
                    phase = rng.nextFloat() * (PI.toFloat() * 2f)
                )
            )
        }
        resetGame(startImmediately = false)
    }

    fun resetGame(startImmediately: Boolean = true) {
        score = 0
        combo = 0
        bestCombo = 0
        runStartHighScore = highScore
        runStartBestCombo = allTimeBestCombo
        lives = 3
        wave = 1
        paddleX = 270f
        paddleTargetX = 270f
        shakeIntensity = 0f
        particles.clear()
        rings.clear()
        popups.clear()
        pendingEvents.clear()
        spawnWave(wave)
        spawnDockedBall()
        if (startImmediately) {
            state = GameState.PLAYING
            launchDockedBalls()
        } else {
            state = GameState.READY
        }
    }

    fun setReducedMotion(enabled: Boolean) {
        reducedMotion = enabled
        if (enabled) {
            particles.clear()
            rings.clear()
            shakeIntensity = 0f
            paddleFlash = 0f
            for (br in bricks) {
                br.hitFlash = 0f
            }
            for (b in balls) {
                b.trail.clear()
            }
        }
    }

    fun applyPersistedRecords(savedHighScore: Int, savedBestCombo: Int) {
        highScore = max(0, max(savedHighScore, score))
        allTimeBestCombo = max(0, max(savedBestCombo, bestCombo))
        if (state == GameState.READY) {
            runStartHighScore = highScore
            runStartBestCombo = allTimeBestCombo
        }
    }

    fun setInitialHighScore(value: Int) {
        highScore = max(0, max(value, score))
        if (state == GameState.READY) {
            runStartHighScore = highScore
        }
    }

    fun resetHighScore() {
        highScore = 0
        allTimeBestCombo = 0
        runStartHighScore = 0
        runStartBestCombo = 0
    }

    fun pauseIfPlaying(): Boolean {
        if (state == GameState.PLAYING) {
            state = GameState.PAUSED
            return true
        }
        return false
    }

    fun resumeFromPause(): Boolean {
        if (state == GameState.PAUSED) {
            state = GameState.PLAYING
            return true
        }
        return false
    }

    fun returnToTitle() {
        resetGame(startImmediately = false)
    }

    fun startPlay() {
        if (state == GameState.GAME_OVER) {
            resetGame(startImmediately = true)
            return
        }
        state = GameState.PLAYING
        launchDockedBalls()
    }

    fun togglePause() {
        state = when (state) {
            GameState.PLAYING -> GameState.PAUSED
            GameState.PAUSED -> GameState.PLAYING
            else -> state
        }
    }

    fun setPaddleTarget(worldX: Float) {
        paddleTargetX = worldX.coerceIn(PLAY_LEFT + PADDLE_W * 0.5f, PLAY_RIGHT - PADDLE_W * 0.5f)
    }

    fun launchDockedBalls(): Boolean {
        val speed = BASE_BALL_SPEED + (wave - 1) * 35f
        var launchedAny = false
        for (b in balls) {
            if (b.docked) {
                b.docked = false
                var angle = (-28f + rng.nextFloat() * 56f) * (PI.toFloat() / 180f)
                if (abs(angle) < 0.14f) angle = 0.24f
                b.vx = sin(angle) * speed
                b.vy = cos(angle) * speed
                launchedAny = true
            }
        }
        return launchedAny
    }

    private fun spawnWave(waveNum: Int) {
        bricks.clear()
        val cols = 7
        val rows = 5
        val gap = 8f
        val marginX = PLAY_LEFT + 12f
        val usableW = (PLAY_RIGHT - PLAY_LEFT) - 24f
        val brickW = (usableW - gap * (cols - 1)) / cols
        val brickH = 30f
        val topRowY = PLAY_TOP - 26f - brickH

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val isMultiball = r == 2 && (c == 1 || c == 5)
                val isArmor = r == 0 || (waveNum >= 2 && r == 1 && c % 2 == 0)
                val hp = if (isArmor) 2 else 1
                val color = if (isMultiball) 0xFDE047 else ROW_COLORS[r % ROW_COLORS.size]
                bricks.add(
                    BrickEntity(
                        rect = RectF(
                            x = marginX + c * (brickW + gap),
                            y = topRowY - r * (brickH + gap),
                            w = brickW,
                            h = brickH
                        ),
                        hp = hp,
                        maxHp = hp,
                        colorRgb = color,
                        multiball = isMultiball
                    )
                )
            }
        }
        waveBannerText = "WAVE $waveNum"
        waveBannerTimer = 1.4f
    }

    private fun spawnDockedBall() {
        balls.clear()
        balls.add(
            BallEntity(
                x = paddleX,
                y = PADDLE_Y + PADDLE_H * 0.5f + BALL_RADIUS + 2f,
                vx = 0f,
                vy = 0f,
                docked = true,
                colorRgb = 0xFFFFFF
            )
        )
    }

    fun step(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.033f)
        elapsed += dt
        paddleFlash = max(0f, paddleFlash - dt * 4f)
        if (waveBannerTimer > 0f) waveBannerTimer = max(0f, waveBannerTimer - dt)
        shakeIntensity = if (reducedMotion) {
            0f
        } else if (shakeIntensity > 0.1f) {
            max(0f, shakeIntensity - dt * 28f)
        } else {
            0f
        }

        when (state) {
            GameState.PLAYING -> {
                paddleX += (paddleTargetX - paddleX) * min(1f, dt * 26f)
                updateBalls(dt)
                updateEffects(dt)
                if (bricks.isEmpty()) {
                    wave++
                    addScore(500)
                    pendingEvents.add(NeonBreakerEvent.WaveCleared(newWave = wave))
                    spawnWave(wave)
                    spawnDockedBall()
                    launchDockedBalls()
                    if (!reducedMotion) {
                        shakeIntensity = 7f
                    }
                }
            }
            GameState.READY -> {
                paddleX += (paddleTargetX - paddleX) * min(1f, dt * 18f)
                for (b in balls) {
                    if (b.docked) {
                        b.x = paddleX
                        b.y = PADDLE_Y + PADDLE_H * 0.5f + BALL_RADIUS + 2f
                    }
                }
                updateEffects(dt)
            }
            else -> Unit
        }
    }

    private fun updateBalls(dt: Float) {
        val paddleRect = RectF(paddleX - PADDLE_W * 0.5f, PADDLE_Y - PADDLE_H * 0.5f, PADDLE_W, PADDLE_H)
        val surviving = mutableListOf<BallEntity>()
        val extra = mutableListOf<BallEntity>()

        for (b in balls) {
            if (b.docked) {
                b.x = paddleX
                b.y = PADDLE_Y + PADDLE_H * 0.5f + BALL_RADIUS + 2f
                surviving.add(b)
                continue
            }

            b.x += b.vx * dt
            b.y += b.vy * dt

            if (b.x - BALL_RADIUS < PLAY_LEFT) {
                b.x = PLAY_LEFT + BALL_RADIUS
                b.vx = abs(b.vx)
                if (!reducedMotion) spawnSparks(b.x, b.y, 0x22D3EE, 4)
            } else if (b.x + BALL_RADIUS > PLAY_RIGHT) {
                b.x = PLAY_RIGHT - BALL_RADIUS
                b.vx = -abs(b.vx)
                if (!reducedMotion) spawnSparks(b.x, b.y, 0x22D3EE, 4)
            }
            if (b.y + BALL_RADIUS > PLAY_TOP) {
                b.y = PLAY_TOP - BALL_RADIUS
                b.vy = -abs(b.vy)
                if (!reducedMotion) spawnSparks(b.x, b.y, 0x22D3EE, 4)
            }

            // Paddle bounce (moving downward: vy < 0)
            if (b.vy < 0f && circleRectHit(b.x, b.y, BALL_RADIUS, paddleRect)) {
                val rel = ((b.x - paddleX) / (PADDLE_W * 0.5f)).coerceIn(-1f, 1f)
                val angle = rel * (62f * PI.toFloat() / 180f)
                val spd = sqrt(b.vx * b.vx + b.vy * b.vy)
                b.vx = sin(angle) * spd
                b.vy = cos(angle) * spd
                b.y = paddleRect.top + BALL_RADIUS + 0.5f
                combo = 0
                if (!reducedMotion) {
                    paddleFlash = 1f
                }
                pendingEvents.add(NeonBreakerEvent.PaddleHit(x = b.x, relativeOffset = rel))
                if (!reducedMotion) spawnSparks(b.x, paddleRect.top, 0x22D3EE, 6)
            }

            // Brick collisions
            for (i in bricks.lastIndex downTo 0) {
                val br = bricks[i]
                if (circleRectHit(b.x, b.y, BALL_RADIUS, br.rect)) {
                    val cx = b.x.coerceIn(br.rect.x, br.rect.right)
                    val cy = b.y.coerceIn(br.rect.y, br.rect.top)
                    if (abs(b.x - cx) > abs(b.y - cy)) b.vx = -b.vx else b.vy = -b.vy
                    if (abs(b.vy) < 120f) b.vy = if (b.vy >= 0f) 150f else -150f

                    br.hp--
                    if (!reducedMotion) {
                        br.hitFlash = 1f
                    }
                    combo++
                    if (combo > bestCombo) {
                        bestCombo = combo
                        if (bestCombo > allTimeBestCombo) {
                            allTimeBestCombo = bestCombo
                        }
                    }

                    val centerX = br.rect.centerX
                    val centerY = br.rect.centerY
                    if (br.hp <= 0) {
                        val pts = (if (br.multiball) 150 else 100) * min(combo, 6)
                        addScore(pts)
                        if (!reducedMotion) spawnSparks(centerX, centerY, br.colorRgb, 14)
                        if (br.multiball) {
                            pendingEvents.add(NeonBreakerEvent.BrickBroken(x = centerX, combo = combo, multiball = true))
                            pendingEvents.add(NeonBreakerEvent.MultiballTriggered(x = centerX))
                            if (!reducedMotion) {
                                rings.add(RingEntity(centerX, centerY, 0xFDE047))
                                shakeIntensity = max(shakeIntensity, 8f)
                            }
                            popups.add(PopupEntity(centerX, centerY, "MULTI-BALL!", 0xFDE047))
                            val spd = sqrt(b.vx * b.vx + b.vy * b.vy)
                            for (dir in floatArrayOf(-1f, 1f)) {
                                val a = dir * 28f * (PI.toFloat() / 180f)
                                extra.add(
                                    BallEntity(
                                        x = centerX,
                                        y = centerY,
                                        vx = sin(a) * spd,
                                        vy = cos(a) * spd,
                                        docked = false,
                                        colorRgb = 0xFDE047
                                    )
                                )
                            }
                        } else {
                            pendingEvents.add(NeonBreakerEvent.BrickHit(x = centerX, combo = combo))
                            pendingEvents.add(NeonBreakerEvent.BrickBroken(x = centerX, combo = combo, multiball = false))
                            val label = if (combo <= 1) "+$pts" else "+$pts x$combo"
                            popups.add(PopupEntity(centerX, centerY, label, br.colorRgb))
                            if (!reducedMotion) {
                                shakeIntensity = max(shakeIntensity, 4.2f)
                            }
                        }
                        bricks.removeAt(i)
                    } else {
                        pendingEvents.add(NeonBreakerEvent.ArmoredBrickHit(x = centerX, combo = combo))
                        addScore(40)
                        if (!reducedMotion) {
                            spawnSparks(centerX, centerY, 0xFFFFFF, 6)
                            shakeIntensity = max(shakeIntensity, 2.5f)
                        }
                    }
                    break
                }
            }

            if (reducedMotion) {
                b.trail.clear()
            } else {
                b.trail.addLast(Vec2(b.x, b.y))
                if (b.trail.size > 10) b.trail.removeFirst()
            }

            if (b.y + BALL_RADIUS >= PLAY_BOTTOM - 24f) {
                surviving.add(b)
            }
        }

        balls.clear()
        balls.addAll(surviving)
        balls.addAll(extra)

        if (balls.isEmpty()) {
            lives--
            combo = 0
            if (!reducedMotion) {
                shakeIntensity = 9f
            }
            if (lives <= 0) {
                state = GameState.GAME_OVER
                pendingEvents.add(NeonBreakerEvent.LifeLost(remainingLives = 0))
                pendingEvents.add(NeonBreakerEvent.GameOver)
            } else {
                pendingEvents.add(NeonBreakerEvent.LifeLost(remainingLives = lives))
                spawnDockedBall()
            }
        }
    }

    private fun updateEffects(dt: Float) {
        for (br in bricks) {
            if (br.hitFlash > 0f) br.hitFlash = max(0f, br.hitFlash - dt * 5f)
        }
        for (i in particles.lastIndex downTo 0) {
            val p = particles[i]
            p.life -= dt
            if (p.life <= 0f) {
                particles.removeAt(i)
            } else {
                p.vx *= (1f - dt * 2.5f)
                p.vy = p.vy * (1f - dt * 2.5f) - 260f * dt
                p.x += p.vx * dt
                p.y += p.vy * dt
            }
        }
        for (i in rings.lastIndex downTo 0) {
            val rg = rings[i]
            rg.life -= dt
            if (rg.life <= 0f) rings.removeAt(i) else rg.radius += dt * 210f
        }
        for (i in popups.lastIndex downTo 0) {
            val pop = popups[i]
            pop.life -= dt
            if (pop.life <= 0f) {
                popups.removeAt(i)
            } else if (!reducedMotion) {
                pop.y += 52f * dt
            }
        }
    }

    private fun spawnSparks(x: Float, y: Float, colorRgb: Int, count: Int) {
        if (reducedMotion) return
        repeat(count) {
            val a = rng.nextFloat() * (PI.toFloat() * 2f)
            val spd = 75f + rng.nextFloat() * 195f
            particles.add(
                ParticleEntity(
                    x = x,
                    y = y,
                    vx = cos(a) * spd,
                    vy = sin(a) * spd,
                    life = 0.26f + rng.nextFloat() * 0.32f,
                    maxLife = 0.58f,
                    size = 2.5f + rng.nextFloat() * 3f,
                    colorRgb = colorRgb
                )
            )
        }
    }

    private fun addScore(points: Int) {
        score += points
        if (score > highScore) highScore = score
    }

    private fun circleRectHit(cx: Float, cy: Float, r: Float, rect: RectF): Boolean {
        val nx = cx.coerceIn(rect.x, rect.right)
        val ny = cy.coerceIn(rect.y, rect.top)
        val dx = cx - nx
        val dy = cy - ny
        return dx * dx + dy * dy <= r * r
    }
}
