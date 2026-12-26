package com.happypuppy.neonbreaker

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.happypuppy.neonbreaker.ui.NeonUiIcons
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class NeonBreakerGdxGame(
    private val buildInfo: AppBuildInfo = AppBuildInfo(),
    private val onRateApp: () -> Unit = {},
    private val onShareApp: () -> Unit = {},
    private val onPrivacyPolicy: () -> Unit = {},
    private val onFirstFrameRendered: () -> Unit = {},
    private val onUpdateGestureExclusion: (List<PixelRect>) -> Unit = {},
    private val debugPreviewWave: Int = 0,
    private val debugPreviewBuffs: String = "",
) : ApplicationAdapter() {
    companion object {
        private const val BACK_DEBOUNCE_MS = 150L
        private const val ABOUT_LOGO_MAX_W = 120f
        private const val ABOUT_LOGO_MAX_H = 100f

        private val EXPAND_HUD_LABELS = Array(16) { "W ${it}s" }
        private val LASER_HUD_LABELS = Array(16) { "L ${it}s" }
        private val PIERCE_HUD_LABELS = Array(16) { "P ${it}s" }
        private val SHIELD_HUD_LABELS = arrayOf("S x0", "S x1", "S x2")
    }

    private lateinit var camera: OrthographicCamera
    private lateinit var shapes: ShapeRenderer
    private lateinit var batch: SpriteBatch
    private lateinit var font: BitmapFont
    private lateinit var layout: GlyphLayout
    private lateinit var happyPuppyLogo: Texture

    private val engine = NeonBreakerEngine()
    private val splash = StartupSplashController()
    private val menu = MenuUiController()
    private val repository = NeonBreakerRepository()
    private val audio = NeonBreakerAudioController(GdxAudioBackend())
    private val extendedStars = ScreenLayoutCalculator.generateExtendedBackdropStars()
    private val frameEvents = ArrayList<NeonBreakerEvent>(16)
    private val scratchColor = Color()
    private var firstFrameNotified = false
    private var persistedProgress = NeonBreakerProgress()
    private var settings = NeonBreakerSettings()
    private var lastBackHandledMs: Long = 0L
    private var activePaddlePointer: Int = -1

    @Volatile
    private var pendingSafeInsets: SafeInsetsPx = SafeInsetsPx()
    private var appliedSafeInsets: SafeInsetsPx = SafeInsetsPx()
    private var layoutMetrics: ScreenLayoutMetrics = ScreenLayoutCalculator.calculate(
        screenWidth = NeonBreakerEngine.WORLD_W.toInt(),
        screenHeight = NeonBreakerEngine.WORLD_H.toInt(),
    )
    private var lastGestureExclusionRects: List<PixelRect>? = null
    private var hasSyncedGestureExclusion: Boolean = false
    private var lastExclusionActive: Boolean = false
    private var lastExclusionLayout: ScreenLayoutMetrics? = null
    private var lastExclusionDensity: Float = -1f

    val currentSettings: NeonBreakerSettings
        get() = settings

    // Precomputed immutable display labels (zero allocation in render loop)
    private val appTitleUpper = buildInfo.appName.uppercase()
    private val formattedVersion = buildInfo.formattedVersion
    private val titleFooterText = "Happy Puppy Apps  |  ${buildInfo.shortVersion}"

    // Cached HUD and overlay strings updated only when underlying numbers change (zero per-frame allocation)
    private var cachedScore: Int = -1
    private var cachedCombo: Int = -1
    private var cachedScoreText: String = "SCORE 0"
    private var cachedWave: Int = -1
    private var cachedWaveText: String = "WAVE 1"
    private var cachedLives: Int = -1
    private var cachedLivesText: String = "LIVES 3"
    private var cachedBest: Int = -1
    private var cachedBestText: String = "BEST 0"
    private var cachedTitleBestHighScore: Int = -1
    private var cachedTitleBestCombo: Int = -1
    private var cachedTitleBestText: String = ""
    private var cachedResetBestScore: Int = -1
    private var cachedResetBestText: String = ""
    private var cachedConfirmBestScore: Int = -1
    private var cachedConfirmBestCombo: Int = -1
    private var cachedConfirmBestText: String = ""
    private var cachedPauseWave: Int = -1
    private var cachedPauseScore: Int = -1
    private var cachedPauseSubtitleText: String = ""
    private var cachedGameOverScore: Int = -1
    private var cachedGameOverBest: Int = -1
    private var cachedGameOverScoreText: String = ""
    private var cachedGameOverWave: Int = -1
    private var cachedGameOverWaveText: String = ""
    private var cachedGameOverCombo: Int = -1
    private var cachedGameOverAllTimeCombo: Int = -1
    private var cachedGameOverComboText: String = ""

    // Preallocated colors reused across frames (allocation-free render loop)
    private val introSubtitleColor = Color(0.580f, 0.639f, 0.722f, 1f)
    private val introTitleColor = Color(0.133f, 0.827f, 0.933f, 1f)
    private val introHintColor = Color(0.973f, 0.980f, 0.988f, 1f)
    private val surfaceElevatedColor = colorFromHex(NeonBreakerPalette.SURFACE_ELEVATED)
    private val accentPrimaryColor = colorFromHex(NeonBreakerPalette.ACCENT_PRIMARY)
    private val textSecondaryColor = colorFromHex(NeonBreakerPalette.TEXT_SECONDARY)

    private val effectiveReducedMotion: Boolean
        get() = settings.reducedMotion || buildInfo.systemReducedMotionProvider()

    fun updateSafeInsets(insets: SafeInsetsPx) {
        pendingSafeInsets = insets.clamped()
    }

    override fun create() {
        camera = OrthographicCamera()
        shapes = ShapeRenderer()
        batch = SpriteBatch()
        font = BitmapFont(Gdx.files.internal("fonts/arcade_ui.fnt")).apply {
            region.texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
            setUseIntegerPositions(false)
        }
        layout = GlyphLayout()
        happyPuppyLogo = Texture(Gdx.files.internal("images/happy_puppy_logo.png")).apply {
            setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        }

        applyFullScreenViewport(Gdx.graphics.width, Gdx.graphics.height, pendingSafeInsets)
        audio.load()
        loadPersistedProgress()
        applyDebugPreviewIfRequested()
        syncMusicState()
        syncGestureExclusion()
        Gdx.input.setCatchKey(Input.Keys.BACK, true)

        Gdx.input.inputProcessor = object : InputAdapter() {
            override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (splash.isActive) {
                    splash.skip()
                    audio.playUiTap()
                    syncMusicState()
                    syncGestureExclusion()
                    return true
                }
                val x = layoutMetrics.screenToWorldX(screenX.toFloat())
                val y = layoutMetrics.screenToWorldY(screenY.toFloat())
                val minHitWorld = currentMinHitTargetWorld()

                val prevOverlay = menu.overlay
                val wasBlocking = menu.isModalBlockingGameplay(engine.state)
                val action = menu.handleTap(
                    gameState = engine.state,
                    x = x,
                    y = y,
                    highScore = engine.highScore,
                    bestCombo = engine.allTimeBestCombo,
                    minHitSizeWorld = minHitWorld,
                )
                if (action != MenuAction.None) {
                    activePaddlePointer = -1
                    executeMenuAction(action)
                    audio.playUiTap()
                    syncMusicState()
                    syncGestureExclusion()
                    return true
                }
                if (menu.overlay != prevOverlay) {
                    activePaddlePointer = -1
                    audio.playUiTap()
                    syncMusicState()
                    syncGestureExclusion()
                    return true
                }
                if (wasBlocking || menu.isModalBlockingGameplay(engine.state)) {
                    activePaddlePointer = -1
                    return true
                }

                if (y < NeonBreakerEngine.PLAY_TOP) {
                    activePaddlePointer = pointer
                    engine.setPaddleTarget(x)
                    if (engine.launchDockedBalls()) {
                        audio.playPaddleLaunch(x)
                    }
                }
                return true
            }

            override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
                if (splash.isActive) return true
                if (menu.isModalBlockingGameplay(engine.state)) {
                    activePaddlePointer = -1
                    return true
                }
                val x = layoutMetrics.screenToWorldX(screenX.toFloat())
                val y = layoutMetrics.screenToWorldY(screenY.toFloat())
                if (pointer == activePaddlePointer) {
                    engine.setPaddleTarget(x)
                } else if (activePaddlePointer == -1 && y <= NeonBreakerEngine.PLAY_TOP + 20f) {
                    activePaddlePointer = pointer
                    engine.setPaddleTarget(x)
                }
                return true
            }

            override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer == activePaddlePointer) {
                    activePaddlePointer = -1
                }
                return false
            }

            override fun touchCancelled(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (pointer == activePaddlePointer) {
                    activePaddlePointer = -1
                }
                return false
            }

            override fun keyDown(keycode: Int): Boolean {
                if (keycode == Input.Keys.BACK || keycode == Input.Keys.ESCAPE) {
                    handleBackNavigation()
                    return true
                }
                return false
            }
        }
    }

    private fun currentMinHitTargetWorld(): Float {
        val dpEquivalent = layoutMetrics.worldUnitsForDp(
            dp = ScreenLayoutCalculator.MIN_TOUCH_TARGET_DP,
            density = Gdx.graphics.density,
        )
        return max(MenuUiController.MIN_TOUCH_TARGET_WORLD, dpEquivalent)
    }

    private fun applyFullScreenViewport(width: Int, height: Int, insets: SafeInsetsPx) {
        val sw = width.coerceAtLeast(1)
        val sh = height.coerceAtLeast(1)
        appliedSafeInsets = insets
        layoutMetrics = ScreenLayoutCalculator.calculate(sw, sh, insets)
        Gdx.gl.glViewport(0, 0, sw, sh)
        camera.setToOrtho(false, layoutMetrics.visibleWidth, layoutMetrics.visibleHeight)
        camera.position.set(layoutMetrics.cameraCenterX, layoutMetrics.cameraCenterY, 0f)
        camera.update()
        syncGestureExclusion()
    }

    private fun syncGestureExclusion() {
        val active = !splash.isActive && engine.state == GameState.PLAYING && menu.overlay == OverlayScreen.NONE
        val density = Gdx.graphics.density
        if (
            hasSyncedGestureExclusion &&
            active == lastExclusionActive &&
            (!active || (layoutMetrics === lastExclusionLayout && density == lastExclusionDensity))
        ) {
            return
        }
        hasSyncedGestureExclusion = true
        lastExclusionActive = active
        lastExclusionLayout = layoutMetrics
        lastExclusionDensity = density
        val desired = if (active) {
            ScreenLayoutCalculator.paddleGestureExclusionRects(layoutMetrics, density)
        } else {
            emptyList()
        }
        if (desired != lastGestureExclusionRects) {
            lastGestureExclusionRects = desired
            onUpdateGestureExclusion(desired)
        }
    }

    fun onSystemBackInvoked() {
        val app = Gdx.app ?: return
        app.postRunnable { handleBackNavigation() }
    }

    fun handleBackNavigation() {
        val now = System.currentTimeMillis()
        if (now - lastBackHandledMs < BACK_DEBOUNCE_MS) return
        lastBackHandledMs = now

        if (splash.isActive) {
            splash.skip()
            audio.playUiTap()
            syncMusicState()
            syncGestureExclusion()
            return
        }
        val prevOverlay = menu.overlay
        val result = menu.handleBackKey(engine.state)
        if (result.action != MenuAction.None) {
            activePaddlePointer = -1
            executeMenuAction(result.action)
            audio.playUiTap()
            syncMusicState()
            syncGestureExclusion()
        } else if (menu.overlay != prevOverlay) {
            activePaddlePointer = -1
            audio.playUiTap()
            syncMusicState()
            syncGestureExclusion()
        }
        if (!result.consumed) {
            Gdx.app?.exit()
        }
    }

    private fun executeMenuAction(action: MenuAction) {
        when (action) {
            MenuAction.None -> Unit
            MenuAction.StartPlay -> {
                menu.closeAllOverlays()
                engine.startPlay()
            }
            MenuAction.TogglePause -> engine.togglePause()
            MenuAction.ResumePlay -> {
                menu.closeAllOverlays()
                engine.resumeFromPause()
            }
            MenuAction.RestartGame -> {
                menu.closeAllOverlays()
                engine.resetGame(startImmediately = true)
            }
            MenuAction.ReturnToTitle -> {
                menu.closeAllOverlays()
                engine.returnToTitle()
            }
            MenuAction.ToggleSound -> {
                settings = settings.copy(soundEnabled = !settings.soundEnabled)
                audio.applySettings(settings)
                persistCurrentProgress()
            }
            MenuAction.ToggleHaptics -> {
                settings = settings.copy(hapticsEnabled = !settings.hapticsEnabled)
                audio.applySettings(settings)
                persistCurrentProgress()
            }
            MenuAction.ToggleReducedMotion -> {
                settings = settings.copy(reducedMotion = !settings.reducedMotion)
                engine.setReducedMotion(effectiveReducedMotion)
                persistCurrentProgress()
            }
            MenuAction.ResetHighScore -> {
                engine.resetHighScore()
                persistCurrentProgress()
            }
            MenuAction.RateApp -> onRateApp()
            MenuAction.ShareApp -> onShareApp()
            MenuAction.OpenPrivacyPolicy -> onPrivacyPolicy()
        }
    }

    private fun loadPersistedProgress() {
        val loaded = repository.loadProgress()
        persistedProgress = loaded
        settings = loaded.settings
        audio.applySettings(settings)
        engine.applyPersistedRecords(loaded.highScore, loaded.bestCombo)
        engine.setReducedMotion(effectiveReducedMotion)
    }

    private fun applyDebugPreviewIfRequested() {
        if (debugPreviewWave <= 0 && debugPreviewBuffs.isBlank()) return
        splash.skip()
        menu.closeAllOverlays()
        if (debugPreviewWave > 0) {
            engine.loadWaveForPreview(debugPreviewWave)
        }
        engine.startPlay()
        if (debugPreviewBuffs.isNotBlank()) {
            for (token in debugPreviewBuffs.split(",")) {
                when (token.trim().lowercase()) {
                    "expand", "wide" -> engine.activatePowerUp(PowerUpType.EXPAND)
                    "laser" -> engine.activatePowerUp(PowerUpType.LASER)
                    "pierce" -> engine.activatePowerUp(PowerUpType.PIERCE)
                    "shield" -> engine.activatePowerUp(PowerUpType.SHIELD)
                    "life", "extra_life" -> engine.activatePowerUp(PowerUpType.EXTRA_LIFE)
                    "capsules" -> {
                        engine.capsules.add(PowerUpCapsuleEntity(120f, 430f, PowerUpType.EXPAND, NeonBreakerPalette.POWERUP_EXPAND))
                        engine.capsules.add(PowerUpCapsuleEntity(210f, 360f, PowerUpType.LASER, NeonBreakerPalette.POWERUP_LASER))
                        engine.capsules.add(PowerUpCapsuleEntity(300f, 410f, PowerUpType.PIERCE, NeonBreakerPalette.POWERUP_PIERCE))
                        engine.capsules.add(PowerUpCapsuleEntity(385f, 340f, PowerUpType.SHIELD, NeonBreakerPalette.POWERUP_SHIELD))
                        engine.capsules.add(PowerUpCapsuleEntity(455f, 460f, PowerUpType.EXTRA_LIFE, NeonBreakerPalette.POWERUP_EXTRA_LIFE))
                    }
                }
            }
        }
    }

    private fun syncMusicState() {
        audio.updateMusicState(
            gameState = engine.state,
            modalOpen = menu.overlay != OverlayScreen.NONE,
            splashActive = splash.isActive,
        )
    }

    private fun persistCurrentProgress() {
        val snapshot = NeonBreakerProgress(
            highScore = engine.highScore,
            bestCombo = engine.allTimeBestCombo,
            settings = settings,
        )
        persistedProgress = snapshot
        repository.saveProgress(snapshot)
    }

    private fun persistProgressIfDirty() {
        if (
            engine.highScore != persistedProgress.highScore ||
            engine.allTimeBestCombo != persistedProgress.bestCombo ||
            settings != persistedProgress.settings
        ) {
            persistCurrentProgress()
        }
    }

    override fun resize(width: Int, height: Int) {
        applyFullScreenViewport(width, height, pendingSafeInsets)
    }

    override fun pause() {
        activePaddlePointer = -1
        engine.pauseIfPlaying()
        audio.onAppPause()
        persistProgressIfDirty()
        syncGestureExclusion()
    }

    override fun resume() {
        engine.setReducedMotion(effectiveReducedMotion)
        audio.onAppResume()
        syncMusicState()
        syncGestureExclusion()
    }

    override fun render() {
        val desiredInsets = pendingSafeInsets
        val gw = Gdx.graphics.width
        val gh = Gdx.graphics.height
        if (
            desiredInsets != appliedSafeInsets ||
            gw != layoutMetrics.screenWidth ||
            gh != layoutMetrics.screenHeight
        ) {
            applyFullScreenViewport(gw, gh, desiredInsets)
        }

        val rawDt = Gdx.graphics.deltaTime
        val systemReduced = if (settings.reducedMotion) false else buildInfo.systemReducedMotionProvider()
        val reducedMotion = settings.reducedMotion || systemReduced
        engine.setReducedMotion(reducedMotion)
        if (splash.isActive) {
            splash.step(rawDt, reducedMotion)
        }
        engine.step(rawDt)
        frameEvents.clear()
        engine.drainEvents(frameEvents)
        if (frameEvents.isNotEmpty()) {
            audio.handleEvents(frameEvents)
            frameEvents.clear()
        }
        if (engine.state != GameState.PLAYING) {
            activePaddlePointer = -1
        }
        syncMusicState()
        syncGestureExclusion()
        if (
            engine.highScore != persistedProgress.highScore ||
            engine.allTimeBestCombo != persistedProgress.bestCombo
        ) {
            persistCurrentProgress()
        }

        val sx = if (!reducedMotion && engine.shakeIntensity > 0f) {
            (Random.nextFloat() * 2f - 1f) * engine.shakeIntensity
        } else {
            0f
        }
        val sy = if (!reducedMotion && engine.shakeIntensity > 0f) {
            (Random.nextFloat() * 2f - 1f) * engine.shakeIntensity
        } else {
            0f
        }

        Gdx.gl.glViewport(0, 0, layoutMetrics.screenWidth, layoutMetrics.screenHeight)
        Gdx.gl.glClearColor(0.043f, 0.063f, 0.125f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)

        enableAlphaBlend()

        // Full-screen ambient backdrop (unshaken so extended regions stay calm and seamless)
        camera.position.set(layoutMetrics.cameraCenterX, layoutMetrics.cameraCenterY, 0f)
        camera.update()
        shapes.projectionMatrix = camera.combined
        batch.projectionMatrix = camera.combined
        drawFullScreenBackdrop(reducedMotion)

        // Shaken playfield camera for arcade impact feedback
        camera.position.set(layoutMetrics.cameraCenterX + sx, layoutMetrics.cameraCenterY + sy, 0f)
        camera.update()
        shapes.projectionMatrix = camera.combined
        batch.projectionMatrix = camera.combined

        drawPlayfieldShapes(reducedMotion)
        drawPlayfieldText()

        // Reset camera for crisp unshaken HUD & overlays
        camera.position.set(layoutMetrics.cameraCenterX, layoutMetrics.cameraCenterY, 0f)
        camera.update()
        shapes.projectionMatrix = camera.combined
        batch.projectionMatrix = camera.combined

        if (engine.state != GameState.READY) {
            drawHud()
        }
        if (menu.overlay != OverlayScreen.NONE || engine.state != GameState.PLAYING) {
            drawOverlay(systemReduced)
        }
        if (splash.isActive) {
            drawStartupIntro()
        }

        if (!firstFrameNotified) {
            firstFrameNotified = true
            onFirstFrameRendered()
        }
    }

    private fun drawFullScreenBackdrop(reducedMotion: Boolean) {
        val vLeft = layoutMetrics.visibleLeft
        val vRight = layoutMetrics.visibleRight
        val vBottom = layoutMetrics.visibleBottom
        val vTop = layoutMetrics.visibleTop

        // Subtle continuous backdrop grid extending into top/bottom/side regions
        shapes.begin(ShapeRenderer.ShapeType.Line)
        shapes.setColor(0.11f, 0.16f, 0.28f, 0.18f)
        var gx = ScreenLayoutCalculator.firstGridCoordinate(vLeft, 36f, 48f)
        while (gx <= vRight) {
            shapes.line(gx, vBottom, gx, vTop)
            gx += 48f
        }
        var gy = ScreenLayoutCalculator.firstGridCoordinate(vBottom, NeonBreakerEngine.PLAY_BOTTOM, 48f)
        while (gy <= vTop) {
            shapes.line(vLeft, gy, vRight, gy)
            gy += 48f
        }
        shapes.end()

        // Extended full-screen starfield covering cutout area, bottom drag zone, and wide margins
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        for (i in 0 until extendedStars.size) {
            val s = extendedStars[i]
            if (s.x < vLeft - 4f || s.x > vRight + 4f || s.y < vBottom - 4f || s.y > vTop + 4f) {
                continue
            }
            val alpha = if (reducedMotion) {
                0.42f
            } else {
                0.24f + 0.34f * (0.5f + 0.5f * sin(engine.elapsed * 2.1f + s.phase))
            }
            shapes.setColor(0.75f, 0.88f, 1f, alpha)
            shapes.circle(s.x, s.y, s.r, 8)
        }
        shapes.end()
    }

    private fun drawPlayfieldShapes(reducedMotion: Boolean) {
        // Playfield grid + neon borders
        shapes.begin(ShapeRenderer.ShapeType.Line)
        shapes.setColor(0.11f, 0.16f, 0.28f, 0.45f)
        var gx = 36f
        while (gx < NeonBreakerEngine.WORLD_W) {
            shapes.line(gx, NeonBreakerEngine.PLAY_BOTTOM, gx, NeonBreakerEngine.PLAY_TOP)
            gx += 48f
        }
        var gy = NeonBreakerEngine.PLAY_BOTTOM + 48f
        while (gy < NeonBreakerEngine.PLAY_TOP) {
            shapes.line(NeonBreakerEngine.PLAY_LEFT, gy, NeonBreakerEngine.PLAY_RIGHT, gy)
            gy += 48f
        }

        shapes.setColor(0.133f, 0.827f, 0.933f, 0.55f)
        shapes.line(NeonBreakerEngine.PLAY_LEFT, NeonBreakerEngine.PLAY_TOP, NeonBreakerEngine.PLAY_RIGHT, NeonBreakerEngine.PLAY_TOP)
        shapes.line(NeonBreakerEngine.PLAY_LEFT, NeonBreakerEngine.PLAY_BOTTOM, NeonBreakerEngine.PLAY_LEFT, NeonBreakerEngine.PLAY_TOP)
        shapes.line(NeonBreakerEngine.PLAY_RIGHT, NeonBreakerEngine.PLAY_BOTTOM, NeonBreakerEngine.PLAY_RIGHT, NeonBreakerEngine.PLAY_TOP)

        // Subtle dashed bottom arena boundary separating playfield from extended drag zone
        shapes.setColor(0.133f, 0.827f, 0.933f, 0.24f)
        var dx = NeonBreakerEngine.PLAY_LEFT
        while (dx < NeonBreakerEngine.PLAY_RIGHT) {
            val segEnd = min(dx + 14f, NeonBreakerEngine.PLAY_RIGHT)
            shapes.line(dx, NeonBreakerEngine.PLAY_BOTTOM, segEnd, NeonBreakerEngine.PLAY_BOTTOM)
            dx += 24f
        }

        for (i in 0 until engine.rings.size) {
            val rg = engine.rings[i]
            val t = (rg.life / rg.maxLife).coerceIn(0f, 1f)
            setHexColor(rg.colorRgb, t * 0.85f)
            shapes.circle(rg.x, rg.y, rg.radius, 36)
        }
        shapes.end()

        // Filled elements: stars, bricks + non-color markings, particles, paddle, balls
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        for (i in 0 until engine.stars.size) {
            val s = engine.stars[i]
            val alpha = if (reducedMotion) {
                0.42f
            } else {
                0.25f + 0.35f * (0.5f + 0.5f * sin(engine.elapsed * 2.2f + s.phase))
            }
            shapes.setColor(0.75f, 0.88f, 1f, alpha)
            shapes.circle(s.x, s.y, s.r, 8)
        }

        for (i in 0 until engine.bricks.size) {
            val br = engine.bricks[i]
            val c = setScratchHex(br.colorRgb)
            if (br.maxHp > 1 && br.hp == 1) c.mul(0.68f, 0.68f, 0.68f, 1f)
            if (!reducedMotion && br.hitFlash > 0f) c.lerp(Color.WHITE, br.hitFlash * 0.7f)

            val rx = br.rect.x
            val ry = br.rect.y
            val rw = br.rect.w
            val rh = br.rect.h
            val cx = br.rect.centerX
            val cy = br.rect.centerY

            // Soft outer glow + brick body + top sheen
            shapes.setColor(c.r, c.g, c.b, 0.22f)
            shapes.rect(rx - 2.5f, ry - 2.5f, rw + 5f, rh + 5f)
            shapes.setColor(c.r, c.g, c.b, 1f)
            shapes.rect(rx, ry, rw, rh)
            shapes.setColor(1f, 1f, 1f, 0.30f)
            shapes.rect(rx + 2f, br.rect.top - 6f, rw - 4f, 4f)

            // Non-color-only shape & marking cues per brick type:
            when (br.type) {
                BrickType.ARMORED -> {
                    val rivetSize = 4f
                    val rivetAlpha = if (br.hp > 1) 0.92f else 0.45f
                    shapes.setColor(1f, 1f, 1f, rivetAlpha)
                    shapes.rect(rx + 4f, ry + 4f, rivetSize, rivetSize)
                    shapes.rect(br.rect.right - 4f - rivetSize, ry + 4f, rivetSize, rivetSize)
                    shapes.rect(rx + 4f, br.rect.top - 4f - rivetSize, rivetSize, rivetSize)
                    shapes.rect(br.rect.right - 4f - rivetSize, br.rect.top - 4f - rivetSize, rivetSize, rivetSize)

                    val pipW = 10f
                    val pipH = 4f
                    val pipY = cy - pipH * 0.5f
                    val leftPipX = cx - pipW - 3f
                    val rightPipX = cx + 3f
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.72f)
                    shapes.rect(leftPipX - 1f, pipY - 1f, pipW + 2f, pipH + 2f)
                    shapes.rect(rightPipX - 1f, pipY - 1f, pipW + 2f, pipH + 2f)
                    shapes.setColor(1f, 1f, 1f, 0.95f)
                    shapes.rect(leftPipX, pipY, pipW, pipH)
                    if (br.hp > 1) {
                        shapes.rect(rightPipX, pipY, pipW, pipH)
                    }
                }
                BrickType.MULTIBALL -> {
                    val notch = 5f
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.92f)
                    shapes.triangle(rx, ry, rx + notch, ry, rx, ry + notch)
                    shapes.triangle(br.rect.right, ry, br.rect.right - notch, ry, br.rect.right, ry + notch)
                    shapes.triangle(rx, br.rect.top, rx + notch, br.rect.top, rx, br.rect.top - notch)
                    shapes.triangle(br.rect.right, br.rect.top, br.rect.right - notch, br.rect.top, br.rect.right, br.rect.top - notch)
                    shapes.circle(rx + 12f, cy, 3.2f, 10)
                    shapes.circle(br.rect.right - 12f, cy, 3.2f, 10)
                }
                BrickType.EXPLOSIVE -> {
                    // Corner hazard diagonal triangles + side burst diamonds
                    val haz = 6f
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.92f)
                    shapes.triangle(rx, ry, rx + haz, ry, rx, ry + haz)
                    shapes.triangle(br.rect.right, ry, br.rect.right - haz, ry, br.rect.right, ry + haz)
                    shapes.triangle(rx, br.rect.top, rx + haz, br.rect.top, rx, br.rect.top - haz)
                    shapes.triangle(br.rect.right, br.rect.top, br.rect.right - haz, br.rect.top, br.rect.right, br.rect.top - haz)
                    shapes.rect(rx + 4f, cy - 2f, 4f, 4f)
                    shapes.rect(br.rect.right - 8f, cy - 2f, 4f, 4f)
                }
                BrickType.EXPAND -> {
                    // Outward-pointing expand arrows (< W >)
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.90f)
                    shapes.triangle(rx + 6f, cy, rx + 14f, cy + 5.5f, rx + 14f, cy - 5.5f)
                    shapes.triangle(br.rect.right - 6f, cy, br.rect.right - 14f, cy + 5.5f, br.rect.right - 14f, cy - 5.5f)
                }
                BrickType.LASER -> {
                    // Twin upward laser turret chevrons (^ L ^)
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.90f)
                    shapes.triangle(rx + 11f, cy + 6f, rx + 6f, cy - 5f, rx + 16f, cy - 5f)
                    shapes.triangle(br.rect.right - 11f, cy + 6f, br.rect.right - 16f, cy - 5f, br.rect.right - 6f, cy - 5f)
                }
                BrickType.PIERCE -> {
                    // Sharp plasma spearhead diamonds on left and right (<P>)
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.90f)
                    shapes.triangle(rx + 11f, cy + 5.5f, rx + 6f, cy, rx + 11f, cy - 5.5f)
                    shapes.triangle(rx + 11f, cy + 5.5f, rx + 16f, cy, rx + 11f, cy - 5.5f)
                    shapes.triangle(br.rect.right - 11f, cy + 5.5f, br.rect.right - 16f, cy, br.rect.right - 11f, cy - 5.5f)
                    shapes.triangle(br.rect.right - 11f, cy + 5.5f, br.rect.right - 6f, cy, br.rect.right - 11f, cy - 5.5f)
                }
                BrickType.SHIELD -> {
                    // Bold top & bottom horizontal barrier rails inside brick
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.88f)
                    shapes.rect(rx + 5f, ry + 3f, rw - 10f, 3.2f)
                    shapes.rect(rx + 5f, br.rect.top - 6.2f, rw - 10f, 3.2f)
                }
                BrickType.EXTRA_LIFE -> {
                    // Crisp + cross emblems flanking 1UP
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.92f)
                    val lx = rx + 10f
                    val rxCross = br.rect.right - 10f
                    shapes.rect(lx - 4f, cy - 1.5f, 8f, 3f)
                    shapes.rect(lx - 1.5f, cy - 4f, 3f, 8f)
                    shapes.rect(rxCross - 4f, cy - 1.5f, 8f, 3f)
                    shapes.rect(rxCross - 1.5f, cy - 4f, 3f, 8f)
                }
                BrickType.NORMAL -> Unit
            }
        }

        // Falling power-up capsules (pill silhouette + non-color emblem)
        val capW = NeonBreakerEngine.CAPSULE_W
        val capH = NeonBreakerEngine.CAPSULE_H
        val capR = capH * 0.5f
        val capBodyW = capW - capH
        for (i in 0 until engine.capsules.size) {
            val cap = engine.capsules[i]
            val c = setScratchHex(cap.colorRgb)
            val leftCenterX = cap.x - capBodyW * 0.5f
            val rightCenterX = cap.x + capBodyW * 0.5f

            // Outer aura
            shapes.setColor(c.r, c.g, c.b, 0.28f)
            shapes.circle(leftCenterX, cap.y, capR + 3.5f, 12)
            shapes.circle(rightCenterX, cap.y, capR + 3.5f, 12)
            shapes.rect(leftCenterX, cap.y - capR - 3.5f, capBodyW, capH + 7f)

            // Capsule body
            shapes.setColor(c.r, c.g, c.b, 1f)
            shapes.circle(leftCenterX, cap.y, capR, 12)
            shapes.circle(rightCenterX, cap.y, capR, 12)
            shapes.rect(leftCenterX, cap.y - capR, capBodyW, capH)

            // Top sheen
            shapes.setColor(1f, 1f, 1f, 0.35f)
            shapes.rect(leftCenterX, cap.y + capR - 5f, capBodyW, 3.2f)

            // Non-color silhouette accents per capsule type
            setHexColor(NeonBreakerPalette.BG_CANVAS, 0.90f)
            when (cap.type) {
                PowerUpType.EXPAND -> {
                    shapes.triangle(cap.x - 19f, cap.y, cap.x - 13f, cap.y + 4.5f, cap.x - 13f, cap.y - 4.5f)
                    shapes.triangle(cap.x + 19f, cap.y, cap.x + 13f, cap.y + 4.5f, cap.x + 13f, cap.y - 4.5f)
                }
                PowerUpType.LASER -> {
                    shapes.setColor(c.r, c.g, c.b, 1f)
                    shapes.rect(cap.x - 12f, cap.y + capR - 1f, 4f, 5f)
                    shapes.rect(cap.x + 8f, cap.y + capR - 1f, 4f, 5f)
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.90f)
                    shapes.triangle(cap.x - 14f, cap.y + 4f, cap.x - 17f, cap.y - 3f, cap.x - 11f, cap.y - 3f)
                    shapes.triangle(cap.x + 14f, cap.y + 4f, cap.x + 11f, cap.y - 3f, cap.x + 17f, cap.y - 3f)
                }
                PowerUpType.PIERCE -> {
                    shapes.triangle(cap.x - 14f, cap.y + 4f, cap.x - 18f, cap.y, cap.x - 14f, cap.y - 4f)
                    shapes.triangle(cap.x + 14f, cap.y + 4f, cap.x + 18f, cap.y, cap.x + 14f, cap.y - 4f)
                }
                PowerUpType.SHIELD -> {
                    shapes.rect(cap.x - 13f, cap.y - capR + 1.4f, 26f, 2.0f)
                    shapes.rect(cap.x - 13f, cap.y + capR - 3.4f, 26f, 2.0f)
                }
                PowerUpType.EXTRA_LIFE -> {
                    shapes.rect(cap.x - 17.5f, cap.y - 1.2f, 6f, 2.4f)
                    shapes.rect(cap.x - 15.7f, cap.y - 3f, 2.4f, 6f)
                }
            }
        }

        // Laser bolts
        val boltW = NeonBreakerEngine.LASER_W
        val boltH = NeonBreakerEngine.LASER_H
        for (i in 0 until engine.lasers.size) {
            val bolt = engine.lasers[i]
            setHexColor(NeonBreakerPalette.POWERUP_LASER, 0.35f)
            shapes.rect(bolt.x - boltW * 0.5f - 2.5f, bolt.y - boltH * 0.5f - 2f, boltW + 5f, boltH + 4f)
            setHexColor(NeonBreakerPalette.POWERUP_LASER, 1f)
            shapes.rect(bolt.x - boltW * 0.5f, bolt.y - boltH * 0.5f, boltW, boltH)
            shapes.setColor(1f, 1f, 1f, 0.95f)
            shapes.rect(bolt.x - 1.2f, bolt.y - boltH * 0.5f + 2f, 2.4f, boltH - 3f)
            shapes.triangle(
                bolt.x, bolt.y + boltH * 0.5f + 4f,
                bolt.x - boltW * 0.5f, bolt.y + boltH * 0.5f,
                bolt.x + boltW * 0.5f, bolt.y + boltH * 0.5f,
            )
        }

        // Bottom safety shield energy barrier (below paddle)
        if (engine.shieldCharges > 0) {
            val sy = NeonBreakerEngine.SHIELD_Y
            val shieldPulse = if (reducedMotion) 0.85f else 0.75f + 0.25f * sin(engine.elapsed * 6f)
            val flashBoost = if (reducedMotion) 0f else engine.shieldFlash
            val sc = setScratchHex(NeonBreakerPalette.POWERUP_SHIELD)
            if (flashBoost > 0f) sc.lerp(Color.WHITE, flashBoost * 0.75f)

            val barW = NeonBreakerEngine.PLAY_RIGHT - NeonBreakerEngine.PLAY_LEFT
            shapes.setColor(sc.r, sc.g, sc.b, 0.20f * shieldPulse + flashBoost * 0.25f)
            shapes.rect(NeonBreakerEngine.PLAY_LEFT, sy - 6f, barW, 12f)

            if (engine.shieldCharges >= 2) {
                // Solid double rail beam for 2 remaining saves
                shapes.setColor(sc.r, sc.g, sc.b, 0.92f)
                shapes.rect(NeonBreakerEngine.PLAY_LEFT, sy - 3f, barW, 2.5f)
                shapes.rect(NeonBreakerEngine.PLAY_LEFT, sy + 1f, barW, 2.5f)
                shapes.setColor(1f, 1f, 1f, 0.72f)
                shapes.rect(NeonBreakerEngine.PLAY_LEFT + 6f, sy - 0.6f, barW - 12f, 1.4f)
            } else {
                // Segmented single beam for 1 remaining save (non-color charge indicator)
                shapes.setColor(sc.r, sc.g, sc.b, 0.90f)
                var sx = NeonBreakerEngine.PLAY_LEFT
                while (sx < NeonBreakerEngine.PLAY_RIGHT) {
                    val segW = min(22f, NeonBreakerEngine.PLAY_RIGHT - sx)
                    shapes.rect(sx, sy - 1.8f, segW, 3.6f)
                    sx += 30f
                }
            }
            // Side wall emitter pips showing exact charge count (1 or 2 dots per side)
            shapes.setColor(sc.r, sc.g, sc.b, 1f)
            shapes.circle(NeonBreakerEngine.PLAY_LEFT + 5f, sy, 3.5f, 10)
            shapes.circle(NeonBreakerEngine.PLAY_RIGHT - 5f, sy, 3.5f, 10)
            if (engine.shieldCharges >= 2) {
                shapes.circle(NeonBreakerEngine.PLAY_LEFT + 14f, sy, 2.5f, 8)
                shapes.circle(NeonBreakerEngine.PLAY_RIGHT - 14f, sy, 2.5f, 8)
            }
        }

        for (i in 0 until engine.particles.size) {
            val p = engine.particles[i]
            val t = (p.life / p.maxLife).coerceIn(0f, 1f)
            setHexColor(p.colorRgb, t)
            shapes.circle(p.x, p.y, p.size * (0.4f + 0.6f * t), 8)
        }

        // Paddle (dynamic width + Expand emerald glow/wings + Laser twin turrets)
        val pw = engine.paddleWidth
        val px = engine.paddleX - pw * 0.5f
        val py = NeonBreakerEngine.PADDLE_Y - NeonBreakerEngine.PADDLE_H * 0.5f
        val basePaddleHex = if (engine.isExpandActive) {
            NeonBreakerPalette.POWERUP_EXPAND
        } else {
            NeonBreakerPalette.ACCENT_PRIMARY
        }
        val pcol = setScratchHex(basePaddleHex)
        if (!reducedMotion && engine.paddleFlash > 0f) {
            pcol.lerp(Color.WHITE, engine.paddleFlash * 0.6f)
        }
        shapes.setColor(pcol.r, pcol.g, pcol.b, 0.25f)
        shapes.rect(px - 4f, py - 4f, pw + 8f, NeonBreakerEngine.PADDLE_H + 8f)
        shapes.setColor(pcol.r, pcol.g, pcol.b, 1f)
        shapes.rect(px, py, pw, NeonBreakerEngine.PADDLE_H)
        shapes.setColor(1f, 1f, 1f, 0.55f)
        shapes.rect(px + 8f, py + NeonBreakerEngine.PADDLE_H - 6f, pw - 16f, 4f)

        if (engine.isExpandActive) {
            // Non-color outward wing chevrons on expanded paddle
            val pcy = NeonBreakerEngine.PADDLE_Y
            setHexColor(NeonBreakerPalette.BG_CANVAS, 0.85f)
            shapes.triangle(px + 6f, pcy, px + 14f, pcy + 5f, px + 14f, pcy - 5f)
            shapes.triangle(px + pw - 6f, pcy, px + pw - 14f, pcy + 5f, px + pw - 14f, pcy - 5f)
        }

        if (engine.isLaserActive) {
            // Twin neon laser turrets mounted on left and right edges of paddle
            val turretY = py + NeonBreakerEngine.PADDLE_H
            val leftTx = px + 10f
            val rightTx = px + pw - 10f
            setHexColor(NeonBreakerPalette.POWERUP_LASER, 1f)
            shapes.rect(leftTx - 4.5f, turretY - 2f, 9f, 9f)
            shapes.rect(rightTx - 4.5f, turretY - 2f, 9f, 9f)
            shapes.triangle(leftTx, turretY + 12f, leftTx - 4f, turretY + 6f, leftTx + 4f, turretY + 6f)
            shapes.triangle(rightTx, turretY + 12f, rightTx - 4f, turretY + 6f, rightTx + 4f, turretY + 6f)
            shapes.setColor(1f, 1f, 1f, 0.95f)
            shapes.circle(leftTx, turretY + 10f, 2.2f, 8)
            shapes.circle(rightTx, turretY + 10f, 2.2f, 8)
        }

        // Balls + motion trail + Pierce plasma aura
        val piercing = engine.isPierceActive
        for (i in 0 until engine.balls.size) {
            val b = engine.balls[i]
            val ballHex = if (piercing) NeonBreakerPalette.POWERUP_PIERCE else b.colorRgb
            val bc = setScratchHex(ballHex)
            if (!reducedMotion) {
                val trail = b.trail
                val trailSize = trail.size
                val total = trailSize.coerceAtLeast(1)
                for (ti in 0 until trailSize) {
                    val pt = trail[ti]
                    val frac = (ti + 1).toFloat() / total
                    shapes.setColor(bc.r, bc.g, bc.b, frac * (if (piercing) 0.50f else 0.35f))
                    shapes.circle(pt.x, pt.y, NeonBreakerEngine.BALL_RADIUS * frac * (if (piercing) 0.95f else 0.8f), 10)
                }
            }
            if (piercing) {
                shapes.setColor(bc.r, bc.g, bc.b, 0.32f)
                shapes.circle(b.x, b.y, NeonBreakerEngine.BALL_RADIUS + 7f, 18)
            }
            shapes.setColor(bc.r, bc.g, bc.b, 0.25f)
            shapes.circle(b.x, b.y, NeonBreakerEngine.BALL_RADIUS + 4f, 16)
            shapes.setColor(bc.r, bc.g, bc.b, 1f)
            shapes.circle(b.x, b.y, NeonBreakerEngine.BALL_RADIUS, 16)
            shapes.setColor(1f, 1f, 1f, 0.90f)
            shapes.circle(b.x - 2.5f, b.y + 2.5f, if (piercing) 3.8f else 3f, 8)
        }
        shapes.end()

        // High-contrast armor frames, crack zigzags, special brick borders, and piercing ball halo
        shapes.begin(ShapeRenderer.ShapeType.Line)
        for (i in 0 until engine.bricks.size) {
            val br = engine.bricks[i]
            val rx = br.rect.x
            val ry = br.rect.y
            val rw = br.rect.w
            val rh = br.rect.h
            when (br.type) {
                BrickType.ARMORED -> {
                    if (br.hp > 1) {
                        shapes.setColor(1f, 1f, 1f, 0.88f)
                        shapes.rect(rx + 2f, ry + 2f, rw - 4f, rh - 4f)
                        shapes.setColor(1f, 1f, 1f, 0.55f)
                        shapes.rect(rx + 4f, ry + 4f, rw - 8f, rh - 8f)
                    } else {
                        val x0 = rx + rw * 0.24f
                        val y0 = br.rect.top - 2f
                        val x1 = rx + rw * 0.44f
                        val y1 = ry + rh * 0.56f
                        val x2 = rx + rw * 0.60f
                        val y2 = ry + rh * 0.42f
                        val x3 = rx + rw * 0.78f
                        val y3 = ry + 2f

                        setHexColor(NeonBreakerPalette.BG_CANVAS, 0.95f)
                        shapes.line(x0, y0, x1, y1)
                        shapes.line(x1, y1, x2, y2)
                        shapes.line(x2, y2, x3, y3)

                        shapes.setColor(1f, 1f, 1f, 0.80f)
                        shapes.line(x0 + 1.5f, y0, x1 + 1.5f, y1)
                        shapes.line(x1 + 1.5f, y1, x2 + 1.5f, y2)
                        shapes.line(x2 + 1.5f, y2, x3 + 1.5f, y3)
                    }
                }
                BrickType.MULTIBALL,
                BrickType.EXPLOSIVE,
                BrickType.EXPAND,
                BrickType.LASER,
                BrickType.PIERCE,
                BrickType.SHIELD,
                BrickType.EXTRA_LIFE -> {
                    setHexColor(NeonBreakerPalette.BG_CANVAS, 0.85f)
                    shapes.rect(rx + 3.5f, ry + 3.5f, rw - 7f, rh - 7f)
                }
                BrickType.NORMAL -> Unit
            }
        }
        // Crisp non-color outer plasma halo ring around balls when Pierce is active
        if (piercing) {
            shapes.setColor(1f, 1f, 1f, 0.90f)
            for (i in 0 until engine.balls.size) {
                val b = engine.balls[i]
                shapes.circle(b.x, b.y, NeonBreakerEngine.BALL_RADIUS + 4.5f, 18)
            }
        }
        shapes.end()
    }

    private fun drawPlayfieldText() {
        batch.begin()
        val darkBadgeColor = setScratchHex(NeonBreakerPalette.TEXT_ON_BRIGHT_BADGE)
        for (i in 0 until engine.bricks.size) {
            val br = engine.bricks[i]
            val label = when (br.type) {
                BrickType.MULTIBALL -> "+2"
                BrickType.EXPLOSIVE -> "TNT"
                BrickType.EXPAND -> "W"
                BrickType.LASER -> "L"
                BrickType.PIERCE -> "P"
                BrickType.SHIELD -> "S"
                BrickType.EXTRA_LIFE -> "1UP"
                else -> null
            }
            if (label != null) {
                val scale = if (label.length >= 3) {
                    UiTypography.BRICK_BADGE_WIDE
                } else {
                    UiTypography.BRICK_BADGE_SHORT
                }
                drawCenteredText(
                    label,
                    br.rect.centerX,
                    br.rect.centerY,
                    scale,
                    darkBadgeColor,
                )
            }
        }
        for (i in 0 until engine.capsules.size) {
            val cap = engine.capsules[i]
            val label = when (cap.type) {
                PowerUpType.EXPAND -> "W"
                PowerUpType.LASER -> "L"
                PowerUpType.PIERCE -> "P"
                PowerUpType.SHIELD -> "S"
                PowerUpType.EXTRA_LIFE -> "1UP"
            }
            val scale = when {
                label.length >= 3 -> UiTypography.CAPSULE_BADGE_WIDE
                cap.type == PowerUpType.SHIELD -> UiTypography.CAPSULE_BADGE_SHIELD
                else -> UiTypography.CAPSULE_BADGE_SHORT
            }
            val xOffset = if (cap.type == PowerUpType.EXTRA_LIFE) 4f else 0f
            drawCenteredText(
                label,
                cap.x + xOffset,
                cap.y,
                scale,
                darkBadgeColor,
            )
        }
        for (i in 0 until engine.popups.size) {
            val pop = engine.popups[i]
            val t = (pop.life / pop.maxLife).coerceIn(0f, 1f)
            drawCenteredText(pop.text, pop.x, pop.y, UiTypography.POPUP_TEXT, setScratchHex(pop.colorRgb, t))
        }
        if (engine.waveBannerTimer > 0f && engine.state == GameState.PLAYING) {
            val a = min(1f, engine.waveBannerTimer * 1.5f)
            drawCenteredText(
                engine.waveBannerText,
                NeonBreakerEngine.WORLD_W * 0.5f,
                440f,
                UiTypography.WAVE_BANNER,
                setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY, a),
            )
        }
        batch.end()
    }

    private fun refreshCachedHudStrings() {
        if (engine.score != cachedScore || engine.combo != cachedCombo) {
            cachedScore = engine.score
            cachedCombo = engine.combo
            cachedScoreText = if (engine.combo > 1) {
                "SCORE ${engine.score} x${engine.combo}"
            } else {
                "SCORE ${engine.score}"
            }
        }
        if (engine.wave != cachedWave) {
            cachedWave = engine.wave
            cachedWaveText = "WAVE ${engine.wave}"
        }
        if (engine.lives != cachedLives) {
            cachedLives = engine.lives
            cachedLivesText = "LIVES ${engine.lives}"
        }
        if (engine.highScore != cachedBest) {
            cachedBest = engine.highScore
            cachedBestText = "BEST ${engine.highScore}"
        }
    }

    private fun drawHud() {
        refreshCachedHudStrings()
        enableAlphaBlend()
        val pauseBtn = MenuUiController.pauseBtnRect
        val chipW = 86f
        val chipH = 24f
        val chipGap = 8f
        val chipY = 838f

        shapes.begin(ShapeRenderer.ShapeType.Filled)
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(0f, 828f, NeonBreakerEngine.WORLD_W, 132f)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 0.65f)
        shapes.rect(0f, 958f, NeonBreakerEngine.WORLD_W, 2f)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 0.55f)
        shapes.rect(0f, 828f, NeonBreakerEngine.WORLD_W, 2f)

        // Pause button (>= 48dp equivalent touch target, icon-only bars/play triangle)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(pauseBtn.x, pauseBtn.y, pauseBtn.w, pauseBtn.h)
        setScratchHex(NeonBreakerPalette.TEXT_PRIMARY)
        if (engine.state == GameState.PAUSED) {
            NeonUiIcons.drawPlayIcon(shapes, pauseBtn.centerX, pauseBtn.centerY, scratchColor, scale = 1.15f)
        } else {
            NeonUiIcons.drawPauseIcon(shapes, pauseBtn.centerX, pauseBtn.centerY, scratchColor, scale = 1.15f)
        }

        // Compact active buff HUD chips (background + progress bar)
        var chipX = 16f
        if (engine.expandTimer > 0f) {
            drawBuffChipFill(chipX, chipY, chipW, chipH, NeonBreakerPalette.POWERUP_EXPAND, engine.expandTimer / NeonBreakerEngine.EXPAND_DURATION)
            chipX += chipW + chipGap
        }
        if (engine.laserTimer > 0f) {
            drawBuffChipFill(chipX, chipY, chipW, chipH, NeonBreakerPalette.POWERUP_LASER, engine.laserTimer / NeonBreakerEngine.LASER_DURATION)
            chipX += chipW + chipGap
        }
        if (engine.pierceTimer > 0f) {
            drawBuffChipFill(chipX, chipY, chipW, chipH, NeonBreakerPalette.POWERUP_PIERCE, engine.pierceTimer / NeonBreakerEngine.PIERCE_DURATION)
            chipX += chipW + chipGap
        }
        if (engine.shieldCharges > 0) {
            drawBuffChipFill(chipX, chipY, chipW, chipH, NeonBreakerPalette.POWERUP_SHIELD, engine.shieldCharges.toFloat() / NeonBreakerEngine.SHIELD_MAX_CHARGES)
        }
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(pauseBtn.x, pauseBtn.y, pauseBtn.w, pauseBtn.h)
        chipX = 16f
        if (engine.expandTimer > 0f) {
            setHexColor(NeonBreakerPalette.POWERUP_EXPAND, 0.95f)
            shapes.rect(chipX, chipY, chipW, chipH)
            chipX += chipW + chipGap
        }
        if (engine.laserTimer > 0f) {
            setHexColor(NeonBreakerPalette.POWERUP_LASER, 0.95f)
            shapes.rect(chipX, chipY, chipW, chipH)
            chipX += chipW + chipGap
        }
        if (engine.pierceTimer > 0f) {
            setHexColor(NeonBreakerPalette.POWERUP_PIERCE, 0.95f)
            shapes.rect(chipX, chipY, chipW, chipH)
            chipX += chipW + chipGap
        }
        if (engine.shieldCharges > 0) {
            setHexColor(NeonBreakerPalette.POWERUP_SHIELD, 0.95f)
            shapes.rect(chipX, chipY, chipW, chipH)
        }
        if (layoutMetrics.visibleLeft < -1f) {
            setHexColor(NeonBreakerPalette.BORDER_SUBTLE, 0.9f)
            shapes.line(0f, 828f, 0f, 960f)
            shapes.line(NeonBreakerEngine.WORLD_W, 828f, NeonBreakerEngine.WORLD_W, 960f)
        }
        shapes.end()

        batch.begin()
        drawLeftText(cachedScoreText, 16f, 942f, UiTypography.HUD_SCORE, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawLeftText(cachedWaveText, 16f, 904f, UiTypography.HUD_META, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawLeftText(cachedLivesText, 126f, 904f, UiTypography.HUD_META, setScratchHex(NeonBreakerPalette.ACCENT_DANGER))
        drawLeftText(cachedBestText, 232f, 904f, UiTypography.HUD_META, setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS))

        // Compact active buff chip labels (precomputed zero-allocation strings)
        chipX = 16f
        val chipCenterY = chipY + chipH * 0.5f + 2.4f
        if (engine.expandTimer > 0f) {
            val sec = ceil(engine.expandTimer.toDouble()).toInt().coerceIn(0, EXPAND_HUD_LABELS.lastIndex)
            drawCenteredText(EXPAND_HUD_LABELS[sec], chipX + chipW * 0.5f, chipCenterY, UiTypography.HUD_BUFF_CHIP, setScratchHex(NeonBreakerPalette.POWERUP_EXPAND))
            chipX += chipW + chipGap
        }
        if (engine.laserTimer > 0f) {
            val sec = ceil(engine.laserTimer.toDouble()).toInt().coerceIn(0, LASER_HUD_LABELS.lastIndex)
            drawCenteredText(LASER_HUD_LABELS[sec], chipX + chipW * 0.5f, chipCenterY, UiTypography.HUD_BUFF_CHIP, setScratchHex(NeonBreakerPalette.POWERUP_LASER))
            chipX += chipW + chipGap
        }
        if (engine.pierceTimer > 0f) {
            val sec = ceil(engine.pierceTimer.toDouble()).toInt().coerceIn(0, PIERCE_HUD_LABELS.lastIndex)
            drawCenteredText(PIERCE_HUD_LABELS[sec], chipX + chipW * 0.5f, chipCenterY, UiTypography.HUD_BUFF_CHIP, setScratchHex(NeonBreakerPalette.POWERUP_PIERCE))
            chipX += chipW + chipGap
        }
        if (engine.shieldCharges > 0) {
            val idx = engine.shieldCharges.coerceIn(0, SHIELD_HUD_LABELS.lastIndex)
            drawCenteredText(SHIELD_HUD_LABELS[idx], chipX + chipW * 0.5f, chipCenterY, UiTypography.HUD_BUFF_CHIP, setScratchHex(NeonBreakerPalette.POWERUP_SHIELD))
        }

        batch.end()
    }

    private fun drawBuffChipFill(x: Float, y: Float, w: Float, h: Float, accentRgb: Int, progress: Float) {
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(x, y, w, h)
        val clamped = progress.coerceIn(0f, 1f)
        setHexColor(accentRgb, 0.90f)
        shapes.rect(x + 1f, y + 1f, (w - 2f) * clamped, 3.5f)
    }

    private fun drawOverlay(systemReduced: Boolean) {
        when (menu.overlay) {
            OverlayScreen.CONFIRM_RESET_SCORE -> drawConfirmResetOverlay()
            OverlayScreen.ABOUT -> drawAboutOverlay()
            OverlayScreen.SETTINGS -> drawSettingsOverlay(systemReduced)
            OverlayScreen.NONE -> when (engine.state) {
                GameState.READY -> drawTitleOverlay()
                GameState.PAUSED -> drawPauseOverlay()
                GameState.GAME_OVER -> drawGameOverOverlay()
                GameState.PLAYING -> Unit
            }
        }
    }

    private fun drawFullScreenScrim(alpha: Float = 0.76f) {
        setHexColor(NeonBreakerPalette.SCRIM, alpha)
        shapes.rect(
            layoutMetrics.visibleLeft,
            layoutMetrics.visibleBottom,
            layoutMetrics.visibleWidth,
            layoutMetrics.visibleHeight,
        )
    }

    private fun drawPlayfieldScrimBelowHud(alpha: Float = 0.76f) {
        setHexColor(NeonBreakerPalette.SCRIM, alpha)
        shapes.rect(
            layoutMetrics.visibleLeft,
            layoutMetrics.visibleBottom,
            layoutMetrics.visibleWidth,
            NeonBreakerEngine.PLAY_TOP - layoutMetrics.visibleBottom,
        )
    }

    private fun drawTitleOverlay() {
        val card = MenuUiController.titleCardRect
        val playBtn = MenuUiController.titlePlayBtn
        val settingsBtn = MenuUiController.titleSettingsBtn
        val aboutBtn = MenuUiController.titleAboutBtn

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        drawFullScreenScrim()
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(NeonBreakerPalette.BUTTON_PRIMARY, 1f)
        shapes.rect(playBtn.x, playBtn.y, playBtn.w, playBtn.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(playBtn.x, playBtn.y, playBtn.w, playBtn.h)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText(appTitleUpper, cx, 696f, UiTypography.TITLE_HEADER, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("Break bricks & catch falling power-ups.", cx, 638f, UiTypography.BODY_SUBTITLE, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("+2 Multiball, TNT, Wide, Laser, Pierce & Shield.", cx, 602f, UiTypography.BODY_COMPACT, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        if (engine.highScore > 0 || engine.allTimeBestCombo > 0) {
            if (engine.highScore != cachedTitleBestHighScore || engine.allTimeBestCombo != cachedTitleBestCombo) {
                cachedTitleBestHighScore = engine.highScore
                cachedTitleBestCombo = engine.allTimeBestCombo
                cachedTitleBestText = "BEST: ${engine.highScore}  |  COMBO: x${engine.allTimeBestCombo}"
            }
            drawCenteredText(
                cachedTitleBestText,
                cx,
                562f,
                UiTypography.BODY_EMPHASIS,
                setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS),
            )
        } else {
            drawCenteredText("3 LIVES  |  COMBO UP TO x6", cx, 562f, UiTypography.BODY_SUBTITLE, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))
        }
        drawCenteredText("PLAY", playBtn.centerX, playBtn.centerY, UiTypography.PRIMARY_CTA_HERO, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        drawCenteredText("SETTINGS", settingsBtn.centerX + 14f, settingsBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("ABOUT", aboutBtn.centerX + 14f, aboutBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(titleFooterText, cx, 290f, UiTypography.BODY_COMPACT, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("Offline arcade - no ads", cx, 256f, UiTypography.BODY_COMPACT, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        batch.end()

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        val fgColor = setScratchHex(NeonBreakerPalette.TEXT_PRIMARY)
        NeonUiIcons.drawSettingsGearIcon(shapes, iconCenterX("SETTINGS", settingsBtn.centerX + 14f, UiTypography.MENU_BUTTON, 18f, 8f), settingsBtn.centerY, fgColor, surfaceElevatedColor, scale = 0.80f)
        NeonUiIcons.drawInfoIcon(shapes, iconCenterX("ABOUT", aboutBtn.centerX + 14f, UiTypography.MENU_BUTTON, 18f, 8f), aboutBtn.centerY, fgColor, surfaceElevatedColor, scale = 0.78f)
        shapes.end()
    }

    private fun drawSettingsOverlay(systemReduced: Boolean) {
        val card = MenuUiController.settingsCardRect
        val closeXBtn = MenuUiController.settingsCloseXBtn
        val soundBtn = MenuUiController.settingsSoundBtn
        val hapticsBtn = MenuUiController.settingsHapticsBtn
        val reducedBtn = MenuUiController.settingsReducedMotionBtn
        val resetBtn = MenuUiController.settingsResetScoreBtn
        val aboutBtn = MenuUiController.settingsAboutBtn
        val doneBtn = MenuUiController.settingsDoneBtn
        val hasSavedRecords = engine.highScore > 0 || engine.allTimeBestCombo > 0
        val reducedActive = settings.reducedMotion || systemReduced

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        drawFullScreenScrim()
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(closeXBtn.x, closeXBtn.y, closeXBtn.w, closeXBtn.h)
        shapes.rect(soundBtn.x, soundBtn.y, soundBtn.w, soundBtn.h)
        shapes.rect(hapticsBtn.x, hapticsBtn.y, hapticsBtn.w, hapticsBtn.h)
        shapes.rect(reducedBtn.x, reducedBtn.y, reducedBtn.w, reducedBtn.h)
        setHexColor(
            if (hasSavedRecords) NeonBreakerPalette.BUTTON_DANGER_FILL else NeonBreakerPalette.SURFACE_DISABLED,
            1f,
        )
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        setHexColor(NeonBreakerPalette.BUTTON_PRIMARY, 1f)
        shapes.rect(doneBtn.x, doneBtn.y, doneBtn.w, doneBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(doneBtn.x, doneBtn.y, doneBtn.w, doneBtn.h)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(closeXBtn.x, closeXBtn.y, closeXBtn.w, closeXBtn.h)
        setHexColor(
            if (settings.soundEnabled) NeonBreakerPalette.ACCENT_PRIMARY else NeonBreakerPalette.BORDER_INTERACTIVE,
            1f,
        )
        shapes.rect(soundBtn.x, soundBtn.y, soundBtn.w, soundBtn.h)
        setHexColor(
            if (settings.hapticsEnabled) NeonBreakerPalette.ACCENT_PRIMARY else NeonBreakerPalette.BORDER_INTERACTIVE,
            1f,
        )
        shapes.rect(hapticsBtn.x, hapticsBtn.y, hapticsBtn.w, hapticsBtn.h)
        setHexColor(
            if (reducedActive) NeonBreakerPalette.ACCENT_PRIMARY else NeonBreakerPalette.BORDER_INTERACTIVE,
            1f,
        )
        shapes.rect(reducedBtn.x, reducedBtn.y, reducedBtn.w, reducedBtn.h)
        setHexColor(
            if (hasSavedRecords) NeonBreakerPalette.ACCENT_DANGER else NeonBreakerPalette.BORDER_INTERACTIVE,
            1f,
        )
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("SETTINGS", cx, 790f, UiTypography.SETTINGS_TITLE, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("AUDIO & HAPTICS", cx, 744f, UiTypography.BODY_SUBTITLE, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))

        val soundLabel = if (settings.soundEnabled) "SOUND: ON" else "SOUND: OFF"
        drawCenteredText(soundLabel, soundBtn.centerX + 12f, soundBtn.centerY, UiTypography.SETTINGS_TOGGLE_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        val hapticsLabel = if (settings.hapticsEnabled) "HAPTICS: ON" else "HAPTICS: OFF"
        drawCenteredText(hapticsLabel, hapticsBtn.centerX + 12f, hapticsBtn.centerY, UiTypography.SETTINGS_TOGGLE_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))

        drawCenteredText("ACCESSIBILITY & DATA", cx, 622f, UiTypography.BODY_SUBTITLE, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))

        val reducedLabel = when {
            settings.reducedMotion -> "REDUCED MOTION: ON"
            systemReduced -> "REDUCED MOTION: SYSTEM"
            else -> "REDUCED MOTION: OFF"
        }
        drawCenteredText(reducedLabel, reducedBtn.centerX + 12f, reducedBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))

        val reducedHint = if (systemReduced && !settings.reducedMotion) {
            "System reduced motion active"
        } else {
            "Disables shake, flashes & trails"
        }
        drawCenteredText(reducedHint, cx, 502f, UiTypography.BODY_SUBTITLE, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))

        if (hasSavedRecords) {
            if (engine.highScore != cachedResetBestScore) {
                cachedResetBestScore = engine.highScore
                cachedResetBestText = "RESET BEST (${engine.highScore})"
            }
            drawCenteredText(
                cachedResetBestText,
                resetBtn.centerX,
                resetBtn.centerY,
                UiTypography.MENU_BUTTON,
                setScratchHex(NeonBreakerPalette.TEXT_PRIMARY),
            )
        } else {
            drawCenteredText(
                "NO RECORDS SAVED",
                resetBtn.centerX,
                resetBtn.centerY,
                UiTypography.MENU_BUTTON,
                setScratchHex(NeonBreakerPalette.TEXT_SECONDARY),
            )
        }

        drawCenteredText("ABOUT & LINKS", aboutBtn.centerX + 14f, aboutBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("DONE", doneBtn.centerX, doneBtn.centerY, UiTypography.PRIMARY_CTA, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        batch.end()

        // Crisp vector icons on Settings buttons (Speaker/Haptics/Motion with muted slash when OFF, About i, Close X)
        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        val closeFg = setScratchHex(NeonBreakerPalette.TEXT_PRIMARY)
        NeonUiIcons.drawCloseIcon(shapes, closeXBtn.centerX, closeXBtn.centerY, closeFg, scale = 1.0f)
        NeonUiIcons.drawSpeakerIcon(shapes, soundBtn.x + 22f, soundBtn.centerY, if (settings.soundEnabled) accentPrimaryColor else textSecondaryColor, muted = !settings.soundEnabled, scale = 0.88f)
        NeonUiIcons.drawHapticsIcon(shapes, hapticsBtn.x + 20f, hapticsBtn.centerY, if (settings.hapticsEnabled) accentPrimaryColor else textSecondaryColor, surfaceElevatedColor, muted = !settings.hapticsEnabled, scale = 0.86f)
        NeonUiIcons.drawMotionIcon(shapes, iconCenterX(reducedLabel, reducedBtn.centerX + 12f, UiTypography.MENU_BUTTON, 20f, 8f), reducedBtn.centerY, if (reducedActive) accentPrimaryColor else textSecondaryColor, reduced = reducedActive, scale = 0.90f)
        NeonUiIcons.drawInfoIcon(shapes, iconCenterX("ABOUT & LINKS", aboutBtn.centerX + 14f, UiTypography.MENU_BUTTON, 20f, 8f), aboutBtn.centerY, closeFg, surfaceElevatedColor, scale = 0.80f)
        shapes.end()
    }

    private fun drawConfirmResetOverlay() {
        val card = MenuUiController.confirmResetCardRect
        val cancelBtn = MenuUiController.confirmCancelBtn
        val resetBtn = MenuUiController.confirmResetBtn

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        drawFullScreenScrim()
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(cancelBtn.x, cancelBtn.y, cancelBtn.w, cancelBtn.h)
        setHexColor(NeonBreakerPalette.BUTTON_DANGER_FILL, 1f)
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_DANGER, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(cancelBtn.x, cancelBtn.y, cancelBtn.w, cancelBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        if (engine.highScore != cachedConfirmBestScore || engine.allTimeBestCombo != cachedConfirmBestCombo) {
            cachedConfirmBestScore = engine.highScore
            cachedConfirmBestCombo = engine.allTimeBestCombo
            cachedConfirmBestText = "Best: ${engine.highScore} | Combo: x${engine.allTimeBestCombo}"
        }
        drawCenteredText("RESET HIGH SCORE?", cx, 588f, UiTypography.MODAL_TITLE_COMPACT, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(cachedConfirmBestText, cx, 526f, UiTypography.BODY_EMPHASIS, setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS))
        drawCenteredText("Clears saved best score and combo.", cx, 480f, UiTypography.BODY_COMPACT, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("CANCEL", cancelBtn.centerX, cancelBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("RESET", resetBtn.centerX, resetBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        batch.end()
    }

    private fun drawAboutOverlay() {
        val card = MenuUiController.aboutCardRect
        val closeXBtn = MenuUiController.aboutCloseXBtn
        val pill = MenuUiController.aboutTrustPillRect
        val rateBtn = MenuUiController.aboutRateBtn
        val shareBtn = MenuUiController.aboutShareBtn
        val privacyBtn = MenuUiController.aboutPrivacyBtn
        val closeBtn = MenuUiController.aboutCloseBtn

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        drawFullScreenScrim()
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(closeXBtn.x, closeXBtn.y, closeXBtn.w, closeXBtn.h)
        shapes.rect(pill.x, pill.y, pill.w, pill.h)
        shapes.rect(rateBtn.x, rateBtn.y, rateBtn.w, rateBtn.h)
        shapes.rect(shareBtn.x, shareBtn.y, shareBtn.w, shareBtn.h)
        shapes.rect(privacyBtn.x, privacyBtn.y, privacyBtn.w, privacyBtn.h)
        setHexColor(NeonBreakerPalette.BUTTON_PRIMARY, 1f)
        shapes.rect(closeBtn.x, closeBtn.y, closeBtn.w, closeBtn.h)
        NeonUiIcons.drawCloseIcon(shapes, closeXBtn.centerX, closeXBtn.centerY, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY), scale = 1.0f)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(closeBtn.x, closeBtn.y, closeBtn.w, closeBtn.h)
        setHexColor(NeonBreakerPalette.ACCENT_SUCCESS, 0.85f)
        shapes.rect(pill.x, pill.y, pill.w, pill.h)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(closeXBtn.x, closeXBtn.y, closeXBtn.w, closeXBtn.h)
        shapes.rect(rateBtn.x, rateBtn.y, rateBtn.w, rateBtn.h)
        shapes.rect(shareBtn.x, shareBtn.y, shareBtn.w, shareBtn.h)
        shapes.rect(privacyBtn.x, privacyBtn.y, privacyBtn.w, privacyBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("ABOUT", cx, 838f, UiTypography.MODAL_TITLE_COMPACT, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))

        val texW = happyPuppyLogo.width.coerceAtLeast(1).toFloat()
        val texH = happyPuppyLogo.height.coerceAtLeast(1).toFloat()
        val logoScale = min(ABOUT_LOGO_MAX_W / texW, ABOUT_LOGO_MAX_H / texH)
        val drawW = texW * logoScale
        val drawH = texH * logoScale
        batch.setColor(1f, 1f, 1f, 1f)
        batch.draw(happyPuppyLogo, cx - drawW * 0.5f, 750f - drawH * 0.5f, drawW, drawH)

        drawCenteredText(appTitleUpper, cx, 666f, UiTypography.ABOUT_APP_TITLE, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(formattedVersion, cx, 626f, UiTypography.BODY_EMPHASIS, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("Happy Puppy Apps", cx, 594f, UiTypography.BODY_EMPHASIS, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(
            "Offline - Ad-free - No data collected",
            pill.centerX,
            pill.centerY,
            UiTypography.BODY_SUBTITLE,
            setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS),
        )
        drawCenteredText("MIT License - Open Source", cx, 498f, UiTypography.BODY_SUBTITLE, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("RATE US", rateBtn.centerX, rateBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("SHARE", shareBtn.centerX, shareBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("PRIVACY POLICY", privacyBtn.centerX, privacyBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(AppBuildInfo.PRIVACY_POLICY_DISPLAY, cx, 264f, UiTypography.BODY_COMPACT, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("CLOSE", closeBtn.centerX, closeBtn.centerY, UiTypography.PRIMARY_CTA, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        batch.end()
    }

    private fun drawPauseOverlay() {
        val card = MenuUiController.pauseCardRect
        val resumeBtn = MenuUiController.pauseResumeBtn
        val restartBtn = MenuUiController.pauseRestartBtn
        val settingsBtn = MenuUiController.pauseSettingsBtn
        val mainMenuBtn = MenuUiController.pauseMainMenuBtn

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        drawPlayfieldScrimBelowHud()
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(NeonBreakerPalette.BUTTON_PRIMARY, 1f)
        shapes.rect(resumeBtn.x, resumeBtn.y, resumeBtn.w, resumeBtn.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(restartBtn.x, restartBtn.y, restartBtn.w, restartBtn.h)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(resumeBtn.x, resumeBtn.y, resumeBtn.w, resumeBtn.h)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(restartBtn.x, restartBtn.y, restartBtn.w, restartBtn.h)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        if (engine.wave != cachedPauseWave || engine.score != cachedPauseScore) {
            cachedPauseWave = engine.wave
            cachedPauseScore = engine.score
            cachedPauseSubtitleText = "Wave ${engine.wave} | Score ${engine.score}"
        }
        drawCenteredText("PAUSED", cx, 632f, UiTypography.MODAL_TITLE_LARGE, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(cachedPauseSubtitleText, cx, 582f, UiTypography.BODY_EMPHASIS, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("RESUME", resumeBtn.centerX, resumeBtn.centerY, UiTypography.PRIMARY_CTA_RESUME, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        drawCenteredText("RESTART", restartBtn.centerX + 14f, restartBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("SETTINGS", settingsBtn.centerX + 14f, settingsBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("MAIN MENU", mainMenuBtn.centerX + 14f, mainMenuBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("Back key resumes play", cx, 236f, UiTypography.BODY_COMPACT, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        batch.end()

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        val fgColor = setScratchHex(NeonBreakerPalette.TEXT_PRIMARY)
        NeonUiIcons.drawRestartIcon(shapes, iconCenterX("RESTART", restartBtn.centerX + 14f, UiTypography.MENU_BUTTON, 18f, 8f), restartBtn.centerY, fgColor, scale = 0.80f)
        NeonUiIcons.drawSettingsGearIcon(shapes, iconCenterX("SETTINGS", settingsBtn.centerX + 14f, UiTypography.MENU_BUTTON, 18f, 8f), settingsBtn.centerY, fgColor, surfaceElevatedColor, scale = 0.80f)
        NeonUiIcons.drawHomeIcon(shapes, iconCenterX("MAIN MENU", mainMenuBtn.centerX + 14f, UiTypography.MENU_BUTTON, 20f, 8f), mainMenuBtn.centerY, fgColor, surfaceElevatedColor, scale = 0.78f)
        shapes.end()
    }

    private fun drawGameOverOverlay() {
        val card = MenuUiController.gameOverCardRect
        val badge = MenuUiController.gameOverBadgeRect
        val stats = MenuUiController.gameOverStatsRect
        val playAgainBtn = MenuUiController.gameOverPlayAgainBtn
        val mainMenuBtn = MenuUiController.gameOverMainMenuBtn
        val hasNewRecord = engine.isNewBestScore || engine.isNewBestCombo

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        drawPlayfieldScrimBelowHud()
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(stats.x, stats.y, stats.w, stats.h)
        if (hasNewRecord) {
            shapes.rect(badge.x, badge.y, badge.w, badge.h)
        }
        setHexColor(NeonBreakerPalette.BUTTON_PRIMARY, 1f)
        shapes.rect(playAgainBtn.x, playAgainBtn.y, playAgainBtn.w, playAgainBtn.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(playAgainBtn.x, playAgainBtn.y, playAgainBtn.w, playAgainBtn.h)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(stats.x, stats.y, stats.w, stats.h)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        if (hasNewRecord) {
            setHexColor(NeonBreakerPalette.ACCENT_SUCCESS, 1f)
            shapes.rect(badge.x, badge.y, badge.w, badge.h)
        }
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("GAME OVER", cx, 684f, UiTypography.MODAL_TITLE_LARGE, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        if (hasNewRecord) {
            val badgeText = when {
                engine.isNewBestScore && engine.isNewBestCombo -> "NEW BEST SCORE & COMBO!"
                engine.isNewBestScore -> "NEW BEST SCORE!"
                else -> "NEW BEST COMBO!"
            }
            drawCenteredText(badgeText, badge.centerX, badge.centerY, UiTypography.BODY_SUBTITLE, setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS))
        }
        if (engine.score != cachedGameOverScore || engine.highScore != cachedGameOverBest) {
            cachedGameOverScore = engine.score
            cachedGameOverBest = engine.highScore
            cachedGameOverScoreText = "SCORE ${engine.score}  |  BEST ${engine.highScore}"
        }
        val scoreLineColor = if (engine.isNewBestScore) NeonBreakerPalette.ACCENT_SUCCESS else NeonBreakerPalette.TEXT_PRIMARY
        drawCenteredText(
            cachedGameOverScoreText,
            cx,
            568f,
            UiTypography.BODY_EMPHASIS,
            setScratchHex(scoreLineColor),
        )
        if (engine.wave != cachedGameOverWave) {
            cachedGameOverWave = engine.wave
            cachedGameOverWaveText = "WAVE REACHED: ${engine.wave}"
        }
        drawCenteredText(
            cachedGameOverWaveText,
            cx,
            528f,
            UiTypography.BODY_EMPHASIS,
            setScratchHex(NeonBreakerPalette.TEXT_SECONDARY),
        )
        if (engine.bestCombo != cachedGameOverCombo || engine.allTimeBestCombo != cachedGameOverAllTimeCombo) {
            cachedGameOverCombo = engine.bestCombo
            cachedGameOverAllTimeCombo = engine.allTimeBestCombo
            cachedGameOverComboText = "BEST COMBO: x${engine.bestCombo}  (ALL-TIME x${engine.allTimeBestCombo})"
        }
        val comboLineColor = if (engine.isNewBestCombo) NeonBreakerPalette.ACCENT_SUCCESS else NeonBreakerPalette.ACCENT_GOLD
        drawCenteredText(
            cachedGameOverComboText,
            cx,
            488f,
            UiTypography.BODY_SUBTITLE,
            setScratchHex(comboLineColor),
        )
        drawCenteredText("PLAY AGAIN", playAgainBtn.centerX, playAgainBtn.centerY, UiTypography.PRIMARY_CTA, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        drawCenteredText("MAIN MENU", mainMenuBtn.centerX + 14f, mainMenuBtn.centerY, UiTypography.MENU_BUTTON, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        batch.end()

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        val fgColor = setScratchHex(NeonBreakerPalette.TEXT_PRIMARY)
        NeonUiIcons.drawHomeIcon(shapes, iconCenterX("MAIN MENU", mainMenuBtn.centerX + 14f, UiTypography.MENU_BUTTON, 20f, 8f), mainMenuBtn.centerY, fgColor, surfaceElevatedColor, scale = 0.78f)
        shapes.end()
    }

    private fun drawStartupIntro() {
        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.setColor(0.043f, 0.063f, 0.125f, splash.backdropAlpha)
        shapes.rect(
            layoutMetrics.visibleLeft,
            layoutMetrics.visibleBottom,
            layoutMetrics.visibleWidth,
            layoutMetrics.visibleHeight,
        )
        shapes.end()

        val ca = splash.contentAlpha
        if (ca <= 0.01f) return

        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        batch.begin()
        val lw = 240f * splash.contentScale
        val lh = lw * (happyPuppyLogo.height.toFloat() / happyPuppyLogo.width.coerceAtLeast(1))
        batch.setColor(1f, 1f, 1f, ca)
        batch.draw(happyPuppyLogo, cx - lw * 0.5f, 595f - lh * 0.5f, lw, lh)
        batch.setColor(1f, 1f, 1f, 1f)

        introSubtitleColor.a = ca
        introTitleColor.a = ca
        introHintColor.a = ca
        drawCenteredText("HAPPY PUPPY APPS PRESENTS", cx, 468f, UiTypography.SPLASH_SUBTITLE, introSubtitleColor)
        drawCenteredText(appTitleUpper, cx, 412f, UiTypography.SPLASH_TITLE, introTitleColor)
        drawCenteredText("TAP TO SKIP", cx, 270f, UiTypography.SPLASH_HINT, introHintColor)
        batch.end()

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        setHexColor(NeonBreakerPalette.SPLASH_TRACK, ca)
        shapes.rect(140f, 336f, 260f, 8f)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, ca)
        shapes.rect(140f, 336f, 260f * splash.progress, 8f)
        shapes.end()
    }

    private fun enableAlphaBlend() {
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun iconCenterX(text: String, textCenterX: Float, scale: Float, iconW: Float, gap: Float): Float {
        font.data.setScale(scale)
        layout.setText(font, text)
        return textCenterX - layout.width * 0.5f - gap - iconW * 0.5f
    }

    private fun drawCenteredText(text: String, cx: Float, cy: Float, scale: Float, color: Color) {
        font.data.setScale(scale)
        font.color = color
        layout.setText(font, text)
        font.draw(batch, layout, cx - layout.width * 0.5f, cy + layout.height * 0.5f)
    }

    private fun drawLeftText(text: String, x: Float, y: Float, scale: Float, color: Color) {
        font.data.setScale(scale)
        font.color = color
        font.draw(batch, text, x, y)
    }

    private fun setScratchHex(rgb: Int, alpha: Float = 1f): Color = scratchColor.set(
        ((rgb shr 16) and 0xFF) / 255f,
        ((rgb shr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f,
        alpha,
    )

    private fun colorFromHex(rgb: Int, alpha: Float = 1f): Color = Color(
        ((rgb shr 16) and 0xFF) / 255f,
        ((rgb shr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f,
        alpha,
    )

    private fun setHexColor(rgb: Int, alpha: Float) {
        shapes.setColor(
            ((rgb shr 16) and 0xFF) / 255f,
            ((rgb shr 8) and 0xFF) / 255f,
            (rgb and 0xFF) / 255f,
            alpha,
        )
    }

    override fun dispose() {
        persistProgressIfDirty()
        audio.dispose()
        shapes.dispose()
        batch.dispose()
        font.dispose()
        happyPuppyLogo.dispose()
    }
}
