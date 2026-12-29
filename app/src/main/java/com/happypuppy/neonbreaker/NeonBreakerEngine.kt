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

enum class BrickType {
    NORMAL,
    ARMORED,
    MULTIBALL,
    EXPLOSIVE,
    EXPAND,
    LASER,
    PIERCE,
    SHIELD,
    EXTRA_LIFE,
}

enum class PowerUpType {
    EXPAND,
    LASER,
    PIERCE,
    SHIELD,
    EXTRA_LIFE,
}

fun BrickType.droppedPowerUp(): PowerUpType? = when (this) {
    BrickType.EXPAND -> PowerUpType.EXPAND
    BrickType.LASER -> PowerUpType.LASER
    BrickType.PIERCE -> PowerUpType.PIERCE
    BrickType.SHIELD -> PowerUpType.SHIELD
    BrickType.EXTRA_LIFE -> PowerUpType.EXTRA_LIFE
    else -> null
}

sealed class NeonBreakerEvent {
    data class PaddleHit(val x: Float, val relativeOffset: Float) : NeonBreakerEvent()
    data class BrickHit(val x: Float, val combo: Int) : NeonBreakerEvent()
    data class ArmoredBrickHit(val x: Float, val combo: Int) : NeonBreakerEvent()
    data class BrickBroken(val x: Float, val combo: Int, val brickType: BrickType) : NeonBreakerEvent()
    data class MultiballTriggered(val x: Float) : NeonBreakerEvent()
    data class ExplosionTriggered(val x: Float, val chainDepth: Int) : NeonBreakerEvent()
    data class LaserFired(val x: Float) : NeonBreakerEvent()
    data class PowerUpCollected(val x: Float, val type: PowerUpType) : NeonBreakerEvent()
    data class ShieldBounce(val x: Float, val remainingCharges: Int) : NeonBreakerEvent()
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
    val trail: ArrayDeque<Vec2> = ArrayDeque(),
) {
    private val trailPool = ArrayList<Vec2>(MAX_TRAIL_SIZE).apply {
        repeat(MAX_TRAIL_SIZE) { add(Vec2(0f, 0f)) }
    }

    fun recordTrailPoint(px: Float, py: Float) {
        val node = when {
            trail.size >= MAX_TRAIL_SIZE -> trail.removeFirst()
            trailPool.isNotEmpty() -> trailPool.removeAt(trailPool.lastIndex)
            else -> Vec2(px, py)
        }
        node.x = px
        node.y = py
        trail.addLast(node)
    }

    fun clearTrail() {
        while (trail.isNotEmpty()) {
            val node = trail.removeFirst()
            if (trailPool.size < MAX_TRAIL_SIZE) {
                trailPool.add(node)
            }
        }
    }

    companion object {
        const val MAX_TRAIL_SIZE = 10
    }
}

data class BrickEntity(
    val rect: RectF,
    var hp: Int,
    val maxHp: Int,
    val colorRgb: Int,
    val type: BrickType = BrickType.NORMAL,
    val gridRow: Int = -1,
    val gridCol: Int = -1,
    var hitFlash: Float = 0f,
)

data class PowerUpCapsuleEntity(
    var x: Float,
    var y: Float,
    val type: PowerUpType,
    val colorRgb: Int,
    var vy: Float = -NeonBreakerEngine.CAPSULE_FALL_SPEED,
)

data class LaserBoltEntity(
    var x: Float,
    var y: Float,
    val vy: Float = NeonBreakerEngine.LASER_SPEED,
)

data class ParticleEntity(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    val maxLife: Float,
    val size: Float,
    val colorRgb: Int,
)

data class RingEntity(
    val x: Float,
    val y: Float,
    val colorRgb: Int,
    var radius: Float = 10f,
    var life: Float = 0.42f,
    val maxLife: Float = 0.42f,
)

data class PopupEntity(
    var x: Float,
    var y: Float,
    val text: String,
    val colorRgb: Int,
    var life: Float = 0.72f,
    val maxLife: Float = 0.72f,
)

data class StarEntity(val x: Float, val y: Float, val r: Float, val phase: Float)

private data class PendingExplosion(
    val x: Float,
    val y: Float,
    val gridRow: Int,
    val gridCol: Int,
    val brickW: Float,
    val brickH: Float,
    val chainDepth: Int,
)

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
        const val WIDE_PADDLE_W = 180f // ~45% expansion
        const val PADDLE_H = 18f
        const val BALL_RADIUS = 9f
        const val BASE_BALL_SPEED = 520f
        const val MAX_ACTIVE_BALLS = 9
        const val INITIAL_LIVES = 3
        const val MAX_LIVES = 5
        const val EXTRA_LIFE_MAX_BONUS = 500

        const val BRICK_COLS = 7
        const val BRICK_ROWS = 5
        const val MAX_BRICK_ROWS = 7
        const val UNIQUE_WAVE_COUNT = 10
        const val BRICK_GAP = 8f
        const val BRICK_H = 30f

        /**
         * Declarative 7-column wave formations for Waves 1..10.
         * Waves beyond [UNIQUE_WAVE_COUNT] cycle through these formations while preserving
         * speed scaling and the every-3rd-wave Extra Life cadence.
         */
        private val WAVE_LAYOUTS: List<List<String>> = listOf(
            // Wave 1: Classic Wall (7x5, 35 bricks)
            listOf(
                "AAAAAAA",
                ".......",
                ".M.E.M.",
                "...W...",
                ".......",
            ),
            // Wave 2: Twin Towers (7x5, 30 bricks, open center corridor)
            listOf(
                "AAA AAA",
                "A.. ..A",
                "..M M..",
                ".E. .L.",
                ".W. .S.",
            ),
            // Wave 3: Citadel Gate (7x5, 29 bricks, crenellated top and tapered base)
            listOf(
                "A AAA A",
                ".LA.AP.",
                "M..E..M",
                "X..E...",
                " W . S ",
            ),
            // Wave 4: Diamond Core (7x7, 25 bricks)
            listOf(
                "   A   ",
                "  A.A  ",
                " A.M.A ",
                ".L.E.P.",
                " ..E.. ",
                "  W.S  ",
                "   M   ",
            ),
            // Wave 5: Pyramid (7x5, 23 bricks)
            listOf(
                "   A   ",
                "  AEA  ",
                " .L.P. ",
                "M..E..M",
                "A.W.S.A",
            ),
            // Wave 6: Checkerboard Matrix (7x6, 21 bricks)
            listOf(
                "A A A A",
                " . E . ",
                "M L P M",
                " W X S ",
                ". A A .",
                " . E . ",
            ),
            // Wave 7: Hourglass (7x7, 31 bricks)
            listOf(
                "AAAAAAA",
                " .L.P. ",
                "  MEM  ",
                "   A   ",
                "  .E.  ",
                " .W.S. ",
                "A.....A",
            ),
            // Wave 8: Neon Vault (7x6, 27 bricks, hollow armored chamber)
            listOf(
                "AAAAAAA",
                "A     A",
                "M .E. M",
                "A L P A",
                "W     S",
                "A..E..A",
            ),
            // Wave 9: Arcade Invader (7x6, 26 bricks)
            listOf(
                " A   A ",
                "  A A  ",
                " AAAAA ",
                ".M E M.",
                "L..X..P",
                ". W.S .",
            ),
            // Wave 10: Citadel Finale (7x7, 37 bricks)
            listOf(
                "AAAAAAA",
                "A.A.A.A",
                "ME.E.EM",
                " AL.PA ",
                "A..A..A",
                " W . S ",
                "   M   ",
            ),
        )

        private fun brickTypeForSymbol(symbol: Char): BrickType? = when (symbol) {
            ' ' -> null
            '.' -> BrickType.NORMAL
            'A' -> BrickType.ARMORED
            'M' -> BrickType.MULTIBALL
            'E' -> BrickType.EXPLOSIVE
            'W' -> BrickType.EXPAND
            'L' -> BrickType.LASER
            'P' -> BrickType.PIERCE
            'S' -> BrickType.SHIELD
            'X' -> BrickType.EXTRA_LIFE
            else -> error("Unknown wave layout symbol: '$symbol'")
        }

        const val EXPAND_DURATION = 12f
        const val LASER_DURATION = 9f
        const val PIERCE_DURATION = 7f
        const val LASER_FIRE_INTERVAL = 0.38f
        const val LASER_SPEED = 780f
        const val LASER_W = 5f
        const val LASER_H = 16f

        const val CAPSULE_W = 44f
        const val CAPSULE_H = 22f
        const val CAPSULE_FALL_SPEED = 165f

        const val SHIELD_Y = 34f
        const val SHIELD_MAX_CHARGES = 2

        val ROW_COLORS = intArrayOf(
            0xA78BFA,
            0xFB7185,
            0xFBBF24,
            0x34D399,
            0x38BDF8,
        )

        fun powerUpColor(type: PowerUpType): Int = when (type) {
            PowerUpType.EXPAND -> NeonBreakerPalette.POWERUP_EXPAND
            PowerUpType.LASER -> NeonBreakerPalette.POWERUP_LASER
            PowerUpType.PIERCE -> NeonBreakerPalette.POWERUP_PIERCE
            PowerUpType.SHIELD -> NeonBreakerPalette.POWERUP_SHIELD
            PowerUpType.EXTRA_LIFE -> NeonBreakerPalette.POWERUP_EXTRA_LIFE
        }

        fun brickColorForType(type: BrickType, row: Int): Int = when (type) {
            BrickType.NORMAL, BrickType.ARMORED -> ROW_COLORS[row % ROW_COLORS.size]
            BrickType.MULTIBALL -> NeonBreakerPalette.ACCENT_GOLD
            BrickType.EXPLOSIVE -> NeonBreakerPalette.BRICK_EXPLOSIVE
            BrickType.EXPAND -> NeonBreakerPalette.POWERUP_EXPAND
            BrickType.LASER -> NeonBreakerPalette.POWERUP_LASER
            BrickType.PIERCE -> NeonBreakerPalette.POWERUP_PIERCE
            BrickType.SHIELD -> NeonBreakerPalette.POWERUP_SHIELD
            BrickType.EXTRA_LIFE -> NeonBreakerPalette.POWERUP_EXTRA_LIFE
        }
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
    var lives: Int = INITIAL_LIVES
    var wave: Int = 1

    var paddleX: Float = 270f
    var paddleTargetX: Float = 270f
    var paddleWidth: Float = PADDLE_W
        private set
    val targetPaddleWidth: Float
        get() = if (expandTimer > 0f) WIDE_PADDLE_W else PADDLE_W

    var paddleFlash: Float = 0f
    var shieldFlash: Float = 0f
    var shakeIntensity: Float = 0f
    var waveBannerTimer: Float = 0f
    var waveBannerText: String = ""
    var elapsed: Float = 0f

    var expandTimer: Float = 0f
    var laserTimer: Float = 0f
    var laserCooldown: Float = 0f
    var pierceTimer: Float = 0f
    var shieldCharges: Int = 0

    val isExpandActive: Boolean get() = expandTimer > 0f
    val isLaserActive: Boolean get() = laserTimer > 0f
    val isPierceActive: Boolean get() = pierceTimer > 0f
    val isShieldActive: Boolean get() = shieldCharges > 0

    val balls = mutableListOf<BallEntity>()
    val bricks = mutableListOf<BrickEntity>()
    val capsules = mutableListOf<PowerUpCapsuleEntity>()
    val lasers = mutableListOf<LaserBoltEntity>()
    val particles = mutableListOf<ParticleEntity>()
    val rings = mutableListOf<RingEntity>()
    val popups = mutableListOf<PopupEntity>()
    val stars = mutableListOf<StarEntity>()
    private val pendingEvents = ArrayList<NeonBreakerEvent>(16)
    private val scratchLaserExtraBalls = ArrayList<BallEntity>(4)
    private val scratchSurvivingBalls = ArrayList<BallEntity>(MAX_ACTIVE_BALLS)
    private val scratchExtraBalls = ArrayList<BallEntity>(MAX_ACTIVE_BALLS)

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
                    phase = rng.nextFloat() * (PI.toFloat() * 2f),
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
        lives = INITIAL_LIVES
        wave = 1
        paddleX = 270f
        paddleTargetX = 270f
        paddleWidth = PADDLE_W
        paddleFlash = 0f
        shieldFlash = 0f
        shakeIntensity = 0f
        expandTimer = 0f
        laserTimer = 0f
        laserCooldown = 0f
        pierceTimer = 0f
        shieldCharges = 0
        capsules.clear()
        lasers.clear()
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
        if (reducedMotion == enabled) return
        reducedMotion = enabled
        if (enabled) {
            particles.clear()
            rings.clear()
            shakeIntensity = 0f
            paddleFlash = 0f
            shieldFlash = 0f
            for (i in 0 until bricks.size) {
                bricks[i].hitFlash = 0f
            }
            for (i in 0 until balls.size) {
                balls[i].clearTrail()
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
        val halfW = targetPaddleWidth * 0.5f
        paddleTargetX = worldX.coerceIn(PLAY_LEFT + halfW, PLAY_RIGHT - halfW)
    }

    fun launchDockedBalls(): Boolean {
        val speed = waveBallSpeed()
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

    /**
     * Loads a specific wave number directly (used by tests and debug visual verification).
     */
    fun loadWaveForPreview(waveNum: Int) {
        wave = max(1, waveNum)
        capsules.clear()
        lasers.clear()
        spawnWave(wave)
    }

    /**
     * Applies a power-up directly (used by tests and debug visual verification).
     */
    fun activatePowerUp(type: PowerUpType, x: Float = paddleX) {
        applyPowerUp(type, x)
    }

    private fun waveBallSpeed(): Float = BASE_BALL_SPEED + (wave - 1) * 35f

    private fun spawnWave(waveNum: Int) {
        bricks.clear()
        val effectiveWave = max(1, waveNum)
        val layoutIndex = (effectiveWave - 1) % UNIQUE_WAVE_COUNT
        val pattern = WAVE_LAYOUTS[layoutIndex]
        val cols = BRICK_COLS
        val gap = BRICK_GAP
        val marginX = PLAY_LEFT + 12f
        val usableW = (PLAY_RIGHT - PLAY_LEFT) - 24f
        val brickW = (usableW - gap * (cols - 1)) / cols
        val brickH = BRICK_H
        val topRowY = PLAY_TOP - 26f - brickH

        val isExtraLifeWave = effectiveWave >= 3 && effectiveWave % 3 == 0
        val extraLifeOverrideCell = if (effectiveWave > UNIQUE_WAVE_COUNT && isExtraLifeWave) {
            findExtraLifeFallbackCell(pattern)
        } else {
            -1
        }

        for (r in pattern.indices) {
            val rowStr = pattern[r]
            require(rowStr.length == cols) {
                "Wave layout ${layoutIndex + 1} row $r has length ${rowStr.length}, expected $cols"
            }
            for (c in 0 until cols) {
                val rawType = brickTypeForSymbol(rowStr[c]) ?: continue
                val cellIndex = r * cols + c
                val type = when {
                    rawType == BrickType.EXTRA_LIFE && !isExtraLifeWave -> BrickType.NORMAL
                    cellIndex == extraLifeOverrideCell && rawType == BrickType.NORMAL -> BrickType.EXTRA_LIFE
                    else -> rawType
                }
                val hp = if (type == BrickType.ARMORED) 2 else 1
                val color = brickColorForType(type, r)
                bricks.add(
                    BrickEntity(
                        rect = RectF(
                            x = marginX + c * (brickW + gap),
                            y = topRowY - r * (brickH + gap),
                            w = brickW,
                            h = brickH,
                        ),
                        hp = hp,
                        maxHp = hp,
                        colorRgb = color,
                        type = type,
                        gridRow = r,
                        gridCol = c,
                    )
                )
            }
        }
        waveBannerText = "WAVE $effectiveWave"
        waveBannerTimer = 1.4f
    }

    private fun findExtraLifeFallbackCell(pattern: List<String>): Int {
        var lastNormal = -1
        for (r in pattern.indices) {
            val rowStr = pattern[r]
            for (c in rowStr.indices) {
                when (brickTypeForSymbol(rowStr[c])) {
                    BrickType.EXTRA_LIFE -> return -1
                    BrickType.NORMAL -> lastNormal = r * BRICK_COLS + c
                    else -> Unit
                }
            }
        }
        return lastNormal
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
                colorRgb = 0xFFFFFF,
            )
        )
    }

    fun step(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.033f)
        elapsed += dt
        paddleFlash = max(0f, paddleFlash - dt * 4f)
        shieldFlash = max(0f, shieldFlash - dt * 3.5f)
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
                updateBuffTimers(dt)
                updatePaddle(dt, lerpRate = 26f)
                updateLasers(dt)
                updateBalls(dt)
                updateCapsules(dt)
                updateEffects(dt)
                if (bricks.isEmpty()) {
                    wave++
                    addScore(500)
                    pendingEvents.add(NeonBreakerEvent.WaveCleared(newWave = wave))
                    lasers.clear()
                    capsules.clear()
                    laserCooldown = max(laserCooldown, 0.25f)
                    spawnWave(wave)
                    spawnDockedBall()
                    launchDockedBalls()
                    if (!reducedMotion) {
                        shakeIntensity = 7f
                    }
                }
            }
            GameState.READY -> {
                updatePaddle(dt, lerpRate = 18f)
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

    private fun updateBuffTimers(dt: Float) {
        if (expandTimer > 0f) {
            expandTimer = max(0f, expandTimer - dt)
        }
        if (laserTimer > 0f) {
            laserTimer = max(0f, laserTimer - dt)
        }
        if (pierceTimer > 0f) {
            pierceTimer = max(0f, pierceTimer - dt)
        }
    }

    private fun updatePaddle(dt: Float, lerpRate: Float) {
        val targetW = targetPaddleWidth
        if (reducedMotion || abs(targetW - paddleWidth) < 0.25f) {
            paddleWidth = targetW
        } else {
            paddleWidth += (targetW - paddleWidth) * min(1f, dt * 18f)
        }
        val halfTarget = targetW * 0.5f
        paddleTargetX = paddleTargetX.coerceIn(PLAY_LEFT + halfTarget, PLAY_RIGHT - halfTarget)
        val halfActual = paddleWidth * 0.5f
        paddleX += (paddleTargetX - paddleX) * min(1f, dt * lerpRate)
        paddleX = paddleX.coerceIn(PLAY_LEFT + halfActual, PLAY_RIGHT - halfActual)
    }

    private fun updateLasers(dt: Float) {
        var hasActiveBall = false
        for (i in 0 until balls.size) {
            if (!balls[i].docked) {
                hasActiveBall = true
                break
            }
        }
        if (laserTimer > 0f && hasActiveBall) {
            laserCooldown -= dt
            if (laserCooldown <= 0f) {
                laserCooldown = LASER_FIRE_INTERVAL
                val leftTurretX = paddleX - paddleWidth * 0.5f + 10f
                val rightTurretX = paddleX + paddleWidth * 0.5f - 10f
                val muzzleY = PADDLE_Y + PADDLE_H * 0.5f + 6f
                lasers.add(LaserBoltEntity(x = leftTurretX, y = muzzleY))
                lasers.add(LaserBoltEntity(x = rightTurretX, y = muzzleY))
                pendingEvents.add(NeonBreakerEvent.LaserFired(x = paddleX))
            }
        }

        if (lasers.isEmpty()) return
        scratchLaserExtraBalls.clear()
        val halfW = LASER_W * 0.5f
        val halfH = LASER_H * 0.5f
        val speedForExtra = waveBallSpeed()

        for (i in lasers.lastIndex downTo 0) {
            val bolt = lasers[i]
            bolt.y += bolt.vy * dt
            if (bolt.y - halfH > PLAY_TOP) {
                lasers.removeAt(i)
                continue
            }
            val boltLeft = bolt.x - halfW
            val boltRight = bolt.x + halfW
            val boltBottom = bolt.y - halfH
            val boltTop = bolt.y + halfH

            var hit = false
            // Iterate from bottom-most brick upward so bolt hits the lowest brick in its path first.
            for (bi in bricks.lastIndex downTo 0) {
                val br = bricks[bi]
                if (
                    boltRight >= br.rect.x &&
                    boltLeft <= br.rect.right &&
                    boltTop >= br.rect.y &&
                    boltBottom <= br.rect.top
                ) {
                    lasers.removeAt(i)
                    damageBrickWithChains(
                        target = br,
                        damage = 1,
                        impactSpeed = speedForExtra,
                        extraBalls = scratchLaserExtraBalls,
                        baseBallCount = balls.size,
                    )
                    hit = true
                    break
                }
            }
            if (hit) continue
        }

        if (scratchLaserExtraBalls.isNotEmpty()) {
            for (i in 0 until scratchLaserExtraBalls.size) {
                balls.add(scratchLaserExtraBalls[i])
            }
            scratchLaserExtraBalls.clear()
        }
    }

    private fun updateBalls(dt: Float) {
        val paddleLeft = paddleX - paddleWidth * 0.5f
        val paddleRight = paddleX + paddleWidth * 0.5f
        val paddleBottom = PADDLE_Y - PADDLE_H * 0.5f
        val paddleTop = PADDLE_Y + PADDLE_H * 0.5f
        scratchSurvivingBalls.clear()
        scratchExtraBalls.clear()
        var remainingBalls = balls.size

        for (bi in 0 until balls.size) {
            val b = balls[bi]
            if (b.docked) {
                b.x = paddleX
                b.y = paddleTop + BALL_RADIUS + 2f
                scratchSurvivingBalls.add(b)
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
            if (b.vy < 0f && circleRectHit(b.x, b.y, BALL_RADIUS, paddleLeft, paddleBottom, paddleRight, paddleTop)) {
                val rel = ((b.x - paddleX) / (paddleWidth * 0.5f)).coerceIn(-1f, 1f)
                val angle = rel * (62f * PI.toFloat() / 180f)
                val spd = sqrt(b.vx * b.vx + b.vy * b.vy)
                b.vx = sin(angle) * spd
                b.vy = cos(angle) * spd
                b.y = paddleTop + BALL_RADIUS + 0.5f
                combo = 0
                if (!reducedMotion) {
                    paddleFlash = 1f
                }
                pendingEvents.add(NeonBreakerEvent.PaddleHit(x = b.x, relativeOffset = rel))
                if (!reducedMotion) spawnSparks(b.x, paddleTop, 0x22D3EE, 6)
            }

            // Bottom safety shield bounce (saves missed balls while shieldCharges > 0)
            if (shieldCharges > 0 && b.vy < 0f && b.y - BALL_RADIUS <= SHIELD_Y && b.y >= PLAY_BOTTOM - 24f) {
                b.y = SHIELD_Y + BALL_RADIUS + 0.5f
                val spd = sqrt(b.vx * b.vx + b.vy * b.vy)
                var newVy = max(abs(b.vy), 260f)
                if (spd > 0f && newVy > spd) {
                    newVy = spd
                }
                val vxSq = max(0f, spd * spd - newVy * newVy)
                b.vx = if (b.vx < 0f) -sqrt(vxSq) else sqrt(vxSq)
                b.vy = newVy
                shieldCharges--
                combo = 0
                if (!reducedMotion) {
                    shieldFlash = 1f
                    spawnSparks(b.x, SHIELD_Y, NeonBreakerPalette.POWERUP_SHIELD, 12)
                    rings.add(
                        RingEntity(
                            x = b.x,
                            y = SHIELD_Y,
                            colorRgb = NeonBreakerPalette.POWERUP_SHIELD,
                            radius = 8f,
                            life = 0.34f,
                            maxLife = 0.34f,
                        )
                    )
                    shakeIntensity = max(shakeIntensity, 5f)
                }
                popups.add(PopupEntity(b.x, SHIELD_Y + 24f, "SHIELD SAVE!", NeonBreakerPalette.POWERUP_SHIELD))
                pendingEvents.add(NeonBreakerEvent.ShieldBounce(x = b.x, remainingCharges = shieldCharges))
            }

            // Brick collisions
            var i = bricks.lastIndex
            while (i >= 0) {
                if (i > bricks.lastIndex) {
                    i = bricks.lastIndex
                    continue
                }
                val br = bricks[i]
                if (circleRectHit(b.x, b.y, BALL_RADIUS, br.rect)) {
                    val piercing = isPierceActive
                    if (!piercing) {
                        val overlapLeft = (b.x + BALL_RADIUS) - br.rect.x
                        val overlapRight = br.rect.right - (b.x - BALL_RADIUS)
                        val overlapBottom = (b.y + BALL_RADIUS) - br.rect.y
                        val overlapTop = br.rect.top - (b.y - BALL_RADIUS)
                        val minOverlapX = min(overlapLeft, overlapRight)
                        val minOverlapY = min(overlapBottom, overlapTop)
                        if (minOverlapX < minOverlapY) {
                            b.x = if (overlapLeft < overlapRight) {
                                br.rect.x - BALL_RADIUS - 0.5f
                            } else {
                                br.rect.right + BALL_RADIUS + 0.5f
                            }
                            b.vx = -b.vx
                        } else {
                            b.y = if (overlapBottom < overlapTop) {
                                br.rect.y - BALL_RADIUS - 0.5f
                            } else {
                                br.rect.top + BALL_RADIUS + 0.5f
                            }
                            b.vy = -b.vy
                        }
                        if (abs(b.vy) < 120f) b.vy = if (b.vy >= 0f) 150f else -150f
                    }
                    val spd = sqrt(b.vx * b.vx + b.vy * b.vy)
                    val damage = if (piercing) br.hp else 1
                    damageBrickWithChains(
                        target = br,
                        damage = damage,
                        impactSpeed = spd,
                        extraBalls = scratchExtraBalls,
                        baseBallCount = remainingBalls,
                    )
                    if (!piercing) {
                        break
                    }
                }
                i--
            }

            if (reducedMotion) {
                b.clearTrail()
            } else {
                b.recordTrailPoint(b.x, b.y)
            }

            if (b.y + BALL_RADIUS >= PLAY_BOTTOM - 24f) {
                scratchSurvivingBalls.add(b)
            } else {
                remainingBalls--
            }
        }

        balls.clear()
        for (i in 0 until scratchSurvivingBalls.size) {
            balls.add(scratchSurvivingBalls[i])
        }
        for (i in 0 until scratchExtraBalls.size) {
            balls.add(scratchExtraBalls[i])
        }
        scratchSurvivingBalls.clear()
        scratchExtraBalls.clear()

        if (balls.isEmpty()) {
            lives--
            combo = 0
            clearTemporaryBuffsOnLifeLoss()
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

    private fun clearTemporaryBuffsOnLifeLoss() {
        expandTimer = 0f
        laserTimer = 0f
        laserCooldown = 0f
        pierceTimer = 0f
        paddleWidth = PADDLE_W
        setPaddleTarget(paddleTargetX)
        paddleX = paddleX.coerceIn(PLAY_LEFT + PADDLE_W * 0.5f, PLAY_RIGHT - PADDLE_W * 0.5f)
        lasers.clear()
        capsules.clear()
        // shieldCharges intentionally persists until consumed.
    }

    private fun damageBrickWithChains(
        target: BrickEntity,
        damage: Int,
        impactSpeed: Float,
        extraBalls: MutableList<BallEntity>,
        baseBallCount: Int,
    ) {
        val explosionQueue = ArrayDeque<PendingExplosion>()
        applyBrickDamage(
            target = target,
            damage = damage,
            impactSpeed = impactSpeed,
            extraBalls = extraBalls,
            baseBallCount = baseBallCount,
            explosionQueue = explosionQueue,
            chainDepth = 0,
        )

        while (explosionQueue.isNotEmpty()) {
            val exp = explosionQueue.removeFirst()
            val neighbors = ArrayList<BrickEntity>(8)
            for (candidate in bricks) {
                if (isExplosionNeighbor(exp, candidate)) {
                    neighbors.add(candidate)
                }
            }
            for (neighbor in neighbors) {
                if (bricks.contains(neighbor)) {
                    applyBrickDamage(
                        target = neighbor,
                        damage = 1,
                        impactSpeed = impactSpeed,
                        extraBalls = extraBalls,
                        baseBallCount = baseBallCount,
                        explosionQueue = explosionQueue,
                        chainDepth = exp.chainDepth,
                    )
                }
            }
        }
    }

    private fun applyBrickDamage(
        target: BrickEntity,
        damage: Int,
        impactSpeed: Float,
        extraBalls: MutableList<BallEntity>,
        baseBallCount: Int,
        explosionQueue: ArrayDeque<PendingExplosion>,
        chainDepth: Int,
    ) {
        val index = bricks.indexOf(target)
        if (index < 0) return

        target.hp -= damage
        if (!reducedMotion) {
            target.hitFlash = 1f
        }
        combo++
        if (combo > bestCombo) {
            bestCombo = combo
            if (bestCombo > allTimeBestCombo) {
                allTimeBestCombo = bestCombo
            }
        }

        val centerX = target.rect.centerX
        val centerY = target.rect.centerY

        if (target.hp <= 0) {
            bricks.removeAt(index)
            val basePts = when (target.type) {
                BrickType.MULTIBALL, BrickType.EXPLOSIVE -> 150
                BrickType.NORMAL, BrickType.ARMORED -> 100
                else -> 125
            }
            val pts = basePts * min(combo, 6)
            addScore(pts)
            if (!reducedMotion) spawnSparks(centerX, centerY, target.colorRgb, 14)

            when (target.type) {
                BrickType.MULTIBALL -> {
                    pendingEvents.add(
                        NeonBreakerEvent.BrickBroken(x = centerX, combo = combo, brickType = BrickType.MULTIBALL)
                    )
                    pendingEvents.add(NeonBreakerEvent.MultiballTriggered(x = centerX))
                    if (!reducedMotion) {
                        rings.add(RingEntity(centerX, centerY, NeonBreakerPalette.ACCENT_GOLD))
                        shakeIntensity = max(shakeIntensity, 8f)
                    }
                    popups.add(PopupEntity(centerX, centerY, "MULTI-BALL!", NeonBreakerPalette.ACCENT_GOLD))
                    val slotsAvailable = (MAX_ACTIVE_BALLS - (baseBallCount + extraBalls.size)).coerceAtLeast(0)
                    val toSpawn = min(2, slotsAvailable)
                    val dirs = floatArrayOf(-1f, 1f)
                    for (k in 0 until toSpawn) {
                        val a = dirs[k] * 28f * (PI.toFloat() / 180f)
                        extraBalls.add(
                            BallEntity(
                                x = centerX,
                                y = centerY,
                                vx = sin(a) * impactSpeed,
                                vy = cos(a) * impactSpeed,
                                docked = false,
                                colorRgb = NeonBreakerPalette.ACCENT_GOLD,
                            )
                        )
                    }
                }
                BrickType.EXPLOSIVE -> {
                    pendingEvents.add(
                        NeonBreakerEvent.BrickBroken(x = centerX, combo = combo, brickType = BrickType.EXPLOSIVE)
                    )
                    pendingEvents.add(NeonBreakerEvent.ExplosionTriggered(x = centerX, chainDepth = chainDepth))
                    if (!reducedMotion) {
                        rings.add(
                            RingEntity(
                                x = centerX,
                                y = centerY,
                                colorRgb = NeonBreakerPalette.BRICK_EXPLOSIVE,
                                radius = 14f,
                                life = 0.48f,
                                maxLife = 0.48f,
                            )
                        )
                        spawnSparks(centerX, centerY, NeonBreakerPalette.BRICK_EXPLOSIVE, 18)
                        shakeIntensity = max(shakeIntensity, min(12f, 8.5f + chainDepth * 1.5f))
                    }
                    val label = if (chainDepth > 0) "CHAIN BOOM!" else "BOOM!"
                    popups.add(PopupEntity(centerX, centerY, label, NeonBreakerPalette.BRICK_EXPLOSIVE))
                    explosionQueue.addLast(
                        PendingExplosion(
                            x = centerX,
                            y = centerY,
                            gridRow = target.gridRow,
                            gridCol = target.gridCol,
                            brickW = target.rect.w,
                            brickH = target.rect.h,
                            chainDepth = chainDepth + 1,
                        )
                    )
                }
                else -> {
                    pendingEvents.add(NeonBreakerEvent.BrickHit(x = centerX, combo = combo))
                    pendingEvents.add(
                        NeonBreakerEvent.BrickBroken(x = centerX, combo = combo, brickType = target.type)
                    )
                    val dropType = target.type.droppedPowerUp()
                    if (dropType != null) {
                        capsules.add(
                            PowerUpCapsuleEntity(
                                x = centerX,
                                y = centerY,
                                type = dropType,
                                colorRgb = powerUpColor(dropType),
                            )
                        )
                    }
                    val label = if (combo <= 1) "+$pts" else "+$pts x$combo"
                    popups.add(PopupEntity(centerX, centerY, label, target.colorRgb))
                    if (!reducedMotion) {
                        shakeIntensity = max(shakeIntensity, if (dropType != null) 4.8f else 4.2f)
                    }
                }
            }
        } else {
            pendingEvents.add(NeonBreakerEvent.ArmoredBrickHit(x = centerX, combo = combo))
            addScore(40)
            if (!reducedMotion) {
                spawnSparks(centerX, centerY, 0xFFFFFF, 6)
                shakeIntensity = max(shakeIntensity, 2.5f)
            }
        }
    }

    private fun isExplosionNeighbor(exp: PendingExplosion, candidate: BrickEntity): Boolean {
        if (exp.gridRow >= 0 && exp.gridCol >= 0 && candidate.gridRow >= 0 && candidate.gridCol >= 0) {
            val dr = abs(exp.gridRow - candidate.gridRow)
            val dc = abs(exp.gridCol - candidate.gridCol)
            return dr <= 1 && dc <= 1 && (dr != 0 || dc != 0)
        }
        val maxDx = (exp.brickW + BRICK_GAP) * 1.2f
        val maxDy = (exp.brickH + BRICK_GAP) * 1.2f
        return abs(exp.x - candidate.rect.centerX) <= maxDx &&
            abs(exp.y - candidate.rect.centerY) <= maxDy
    }

    private fun updateCapsules(dt: Float) {
        if (capsules.isEmpty()) return
        val paddleLeft = paddleX - paddleWidth * 0.5f
        val paddleRight = paddleX + paddleWidth * 0.5f
        val paddleBottom = PADDLE_Y - PADDLE_H * 0.5f
        val paddleTop = PADDLE_Y + PADDLE_H * 0.5f
        val halfCapW = CAPSULE_W * 0.5f
        val halfCapH = CAPSULE_H * 0.5f

        for (i in capsules.lastIndex downTo 0) {
            val cap = capsules[i]
            cap.y += cap.vy * dt
            if (
                cap.x + halfCapW >= paddleLeft &&
                cap.x - halfCapW <= paddleRight &&
                cap.y + halfCapH >= paddleBottom &&
                cap.y - halfCapH <= paddleTop
            ) {
                capsules.removeAt(i)
                applyPowerUp(cap.type, cap.x)
                continue
            }
            if (cap.y + halfCapH < PLAY_BOTTOM - 16f) {
                capsules.removeAt(i)
            }
        }
    }

    private fun applyPowerUp(type: PowerUpType, x: Float) {
        val color = powerUpColor(type)
        pendingEvents.add(NeonBreakerEvent.PowerUpCollected(x = x, type = type))
        if (!reducedMotion) {
            spawnSparks(x, PADDLE_Y + PADDLE_H * 0.5f, color, 12)
            paddleFlash = 1f
        }
        val popupY = nextNonOverlappingPopupY(x, PADDLE_Y + 28f)
        when (type) {
            PowerUpType.EXPAND -> {
                expandTimer = EXPAND_DURATION
                setPaddleTarget(paddleTargetX)
                popups.add(PopupEntity(x, popupY, "WIDE PADDLE!", color))
            }
            PowerUpType.LASER -> {
                val wasActive = laserTimer > 0f
                laserTimer = LASER_DURATION
                if (!wasActive) {
                    laserCooldown = 0.05f
                }
                popups.add(PopupEntity(x, popupY, "LASER TURRETS!", color))
            }
            PowerUpType.PIERCE -> {
                pierceTimer = PIERCE_DURATION
                popups.add(PopupEntity(x, popupY, "PIERCING BALL!", color))
            }
            PowerUpType.SHIELD -> {
                shieldCharges = SHIELD_MAX_CHARGES
                popups.add(PopupEntity(x, popupY, "SAFETY SHIELD!", color))
            }
            PowerUpType.EXTRA_LIFE -> {
                if (lives < MAX_LIVES) {
                    lives++
                    popups.add(PopupEntity(x, popupY, "+1 LIFE!", color))
                } else {
                    addScore(EXTRA_LIFE_MAX_BONUS)
                    popups.add(PopupEntity(x, popupY, "+500 MAX LIFE!", color))
                }
            }
        }
    }

    private fun nextNonOverlappingPopupY(x: Float, baseY: Float): Float {
        var y = baseY
        var adjusted = true
        var guard = 0
        while (adjusted && guard < 6) {
            adjusted = false
            guard++
            for (i in 0 until popups.size) {
                val p = popups[i]
                if (abs(p.x - x) < 120f && abs(p.y - y) < 22f) {
                    y += 22f
                    adjusted = true
                    break
                }
            }
        }
        return y
    }

    private fun updateEffects(dt: Float) {
        for (i in 0 until bricks.size) {
            val br = bricks[i]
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
                    colorRgb = colorRgb,
                )
            )
        }
    }

    private fun addScore(points: Int) {
        score += points
        if (score > highScore) highScore = score
    }

    private fun circleRectHit(cx: Float, cy: Float, r: Float, rect: RectF): Boolean =
        circleRectHit(cx, cy, r, rect.x, rect.y, rect.right, rect.top)

    private fun circleRectHit(
        cx: Float,
        cy: Float,
        r: Float,
        left: Float,
        bottom: Float,
        right: Float,
        top: Float,
    ): Boolean {
        val nx = cx.coerceIn(left, right)
        val ny = cy.coerceIn(bottom, top)
        val dx = cx - nx
        val dy = cy - ny
        return dx * dx + dy * dy <= r * r
    }
}
