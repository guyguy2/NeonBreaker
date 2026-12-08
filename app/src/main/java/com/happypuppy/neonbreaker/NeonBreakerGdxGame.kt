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
) : ApplicationAdapter() {
    companion object {
        private const val BACK_DEBOUNCE_MS = 150L
        private const val ABOUT_LOGO_MAX_W = 120f
        private const val ABOUT_LOGO_MAX_H = 100f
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

    val currentSettings: NeonBreakerSettings
        get() = settings

    // Precomputed immutable display labels (zero allocation in render loop)
    private val appTitleUpper = buildInfo.appName.uppercase()
    private val formattedVersion = buildInfo.formattedVersion
    private val titleFooterText = "Happy Puppy Apps  |  ${buildInfo.shortVersion}"

    // Scratch colors reused across startup intro frames (allocation-free render loop)
    private val introSubtitleColor = Color(0.580f, 0.639f, 0.722f, 1f)
    private val introTitleColor = Color(0.133f, 0.827f, 0.933f, 1f)
    private val introHintColor = Color(0.973f, 0.980f, 0.988f, 1f)

    private val effectiveReducedMotion: Boolean
        get() = settings.reducedMotion || buildInfo.systemReducedMotionProvider()

    fun updateSafeInsets(insets: SafeInsetsPx) {
        pendingSafeInsets = insets.clamped()
    }

    override fun create() {
        camera = OrthographicCamera()
        shapes = ShapeRenderer()
        batch = SpriteBatch()
        font = BitmapFont().apply {
            region.texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        }
        layout = GlyphLayout()
        happyPuppyLogo = Texture(Gdx.files.internal("images/happy_puppy_logo.png")).apply {
            setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        }

        applyFullScreenViewport(Gdx.graphics.width, Gdx.graphics.height, pendingSafeInsets)
        audio.load()
        loadPersistedProgress()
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
        val desired = if (!splash.isActive && engine.state == GameState.PLAYING && menu.overlay == OverlayScreen.NONE) {
            ScreenLayoutCalculator.paddleGestureExclusionRects(layoutMetrics, Gdx.graphics.density)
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
        val reducedMotion = effectiveReducedMotion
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
            drawOverlay()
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
        for (s in extendedStars) {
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

        for (rg in engine.rings) {
            val t = (rg.life / rg.maxLife).coerceIn(0f, 1f)
            setHexColor(rg.colorRgb, t * 0.85f)
            shapes.circle(rg.x, rg.y, rg.radius, 36)
        }
        shapes.end()

        // Filled elements: stars, bricks + non-color markings, particles, paddle, balls
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        for (s in engine.stars) {
            val alpha = if (reducedMotion) {
                0.42f
            } else {
                0.25f + 0.35f * (0.5f + 0.5f * sin(engine.elapsed * 2.2f + s.phase))
            }
            shapes.setColor(0.75f, 0.88f, 1f, alpha)
            shapes.circle(s.x, s.y, s.r, 8)
        }

        for (br in engine.bricks) {
            val c = setScratchHex(br.colorRgb)
            if (br.maxHp > 1 && br.hp == 1) c.mul(0.68f, 0.68f, 0.68f, 1f)
            if (!reducedMotion && br.hitFlash > 0f) c.lerp(Color.WHITE, br.hitFlash * 0.7f)

            val rx = br.rect.x
            val ry = br.rect.y
            val rw = br.rect.w
            val rh = br.rect.h

            // Soft outer glow + brick body + top sheen
            shapes.setColor(c.r, c.g, c.b, 0.22f)
            shapes.rect(rx - 2.5f, ry - 2.5f, rw + 5f, rh + 5f)
            shapes.setColor(c.r, c.g, c.b, 1f)
            shapes.rect(rx, ry, rw, rh)
            shapes.setColor(1f, 1f, 1f, 0.30f)
            shapes.rect(rx + 2f, br.rect.top - 6f, rw - 4f, 4f)

            // Non-color-only shape & marking cues:
            // 1) Armored 2-HP bricks: corner rivets + twin HP pips when intact, single pip + crack when damaged.
            if (br.maxHp > 1) {
                val rivetSize = 4f
                val rivetAlpha = if (br.hp > 1) 0.92f else 0.45f
                shapes.setColor(1f, 1f, 1f, rivetAlpha)
                shapes.rect(rx + 4f, ry + 4f, rivetSize, rivetSize)
                shapes.rect(br.rect.right - 4f - rivetSize, ry + 4f, rivetSize, rivetSize)
                shapes.rect(rx + 4f, br.rect.top - 4f - rivetSize, rivetSize, rivetSize)
                shapes.rect(br.rect.right - 4f - rivetSize, br.rect.top - 4f - rivetSize, rivetSize, rivetSize)

                // Armor HP indicator pips centered inside the brick (2 pips intact, 1 pip cracked)
                val pipW = 10f
                val pipH = 4f
                val pipY = br.rect.centerY - pipH * 0.5f
                val leftPipX = br.rect.centerX - pipW - 3f
                val rightPipX = br.rect.centerX + 3f
                setHexColor(NeonBreakerPalette.BG_CANVAS, 0.72f)
                shapes.rect(leftPipX - 1f, pipY - 1f, pipW + 2f, pipH + 2f)
                shapes.rect(rightPipX - 1f, pipY - 1f, pipW + 2f, pipH + 2f)
                shapes.setColor(1f, 1f, 1f, 0.95f)
                shapes.rect(leftPipX, pipY, pipW, pipH)
                if (br.hp > 1) {
                    shapes.rect(rightPipX, pipY, pipW, pipH)
                }
            }

            // 2) Multiball bricks: chamfered corner notches + flanking ball icons alongside "+2" text.
            if (br.multiball) {
                val notch = 5f
                setHexColor(NeonBreakerPalette.BG_CANVAS, 0.92f)
                // Chamfered corner cutouts giving multiball bricks a distinct octagonal silhouette
                shapes.triangle(rx, ry, rx + notch, ry, rx, ry + notch)
                shapes.triangle(br.rect.right, ry, br.rect.right - notch, ry, br.rect.right, ry + notch)
                shapes.triangle(rx, br.rect.top, rx + notch, br.rect.top, rx, br.rect.top - notch)
                shapes.triangle(br.rect.right, br.rect.top, br.rect.right - notch, br.rect.top, br.rect.right, br.rect.top - notch)

                // Twin flanking ball dots (o +2 o)
                shapes.circle(rx + 12f, br.rect.centerY, 3.2f, 10)
                shapes.circle(br.rect.right - 12f, br.rect.centerY, 3.2f, 10)
            }
        }

        for (p in engine.particles) {
            val t = (p.life / p.maxLife).coerceIn(0f, 1f)
            setHexColor(p.colorRgb, t)
            shapes.circle(p.x, p.y, p.size * (0.4f + 0.6f * t), 8)
        }

        // Paddle
        val px = engine.paddleX - NeonBreakerEngine.PADDLE_W * 0.5f
        val py = NeonBreakerEngine.PADDLE_Y - NeonBreakerEngine.PADDLE_H * 0.5f
        val pcol = setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY)
        if (!reducedMotion && engine.paddleFlash > 0f) {
            pcol.lerp(Color.WHITE, engine.paddleFlash * 0.6f)
        }
        shapes.setColor(0.133f, 0.827f, 0.933f, 0.25f)
        shapes.rect(px - 4f, py - 4f, NeonBreakerEngine.PADDLE_W + 8f, NeonBreakerEngine.PADDLE_H + 8f)
        shapes.setColor(pcol.r, pcol.g, pcol.b, 1f)
        shapes.rect(px, py, NeonBreakerEngine.PADDLE_W, NeonBreakerEngine.PADDLE_H)
        shapes.setColor(1f, 1f, 1f, 0.55f)
        shapes.rect(px + 8f, py + NeonBreakerEngine.PADDLE_H - 6f, NeonBreakerEngine.PADDLE_W - 16f, 4f)

        // Balls + motion trail
        for (b in engine.balls) {
            val bc = setScratchHex(b.colorRgb)
            if (!reducedMotion) {
                val total = b.trail.size.coerceAtLeast(1)
                var idx = 0
                for (pt in b.trail) {
                    val frac = (idx + 1).toFloat() / total
                    shapes.setColor(bc.r, bc.g, bc.b, frac * 0.35f)
                    shapes.circle(pt.x, pt.y, NeonBreakerEngine.BALL_RADIUS * frac * 0.8f, 10)
                    idx++
                }
            }
            shapes.setColor(bc.r, bc.g, bc.b, 0.25f)
            shapes.circle(b.x, b.y, NeonBreakerEngine.BALL_RADIUS + 4f, 16)
            shapes.setColor(bc.r, bc.g, bc.b, 1f)
            shapes.circle(b.x, b.y, NeonBreakerEngine.BALL_RADIUS, 16)
            shapes.setColor(1f, 1f, 1f, 0.85f)
            shapes.circle(b.x - 2.5f, b.y + 2.5f, 3f, 8)
        }
        shapes.end()

        // High-contrast armor frames, crack zigzags, and multiball inner emblem borders
        shapes.begin(ShapeRenderer.ShapeType.Line)
        for (br in engine.bricks) {
            val rx = br.rect.x
            val ry = br.rect.y
            val rw = br.rect.w
            val rh = br.rect.h
            if (br.maxHp > 1 && br.hp > 1) {
                // Double metallic inset frame for intact 2-HP armored bricks
                shapes.setColor(1f, 1f, 1f, 0.88f)
                shapes.rect(rx + 2f, ry + 2f, rw - 4f, rh - 4f)
                shapes.setColor(1f, 1f, 1f, 0.55f)
                shapes.rect(rx + 4f, ry + 4f, rw - 8f, rh - 8f)
            } else if (br.maxHp > 1 && br.hp == 1) {
                // Distinct zigzag crack line across damaged armored brick (non-color state cue)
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
            if (br.multiball) {
                setHexColor(NeonBreakerPalette.BG_CANVAS, 0.85f)
                shapes.rect(rx + 3.5f, ry + 3.5f, rw - 7f, rh - 7f)
            }
        }
        shapes.end()
    }

    private fun drawPlayfieldText() {
        batch.begin()
        for (br in engine.bricks) {
            if (br.multiball) {
                drawCenteredText(
                    "+2",
                    br.rect.centerX,
                    br.rect.centerY,
                    1.15f,
                    setScratchHex(NeonBreakerPalette.TEXT_ON_GOLD_BRICK),
                )
            }
        }
        for (pop in engine.popups) {
            val t = (pop.life / pop.maxLife).coerceIn(0f, 1f)
            drawCenteredText(pop.text, pop.x, pop.y, 1.15f, setScratchHex(pop.colorRgb, t))
        }
        if (engine.waveBannerTimer > 0f && engine.state == GameState.PLAYING) {
            val a = min(1f, engine.waveBannerTimer * 1.5f)
            drawCenteredText(
                engine.waveBannerText,
                NeonBreakerEngine.WORLD_W * 0.5f,
                440f,
                2.2f,
                setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY, a),
            )
        }
        batch.end()
    }

    private fun drawHud() {
        enableAlphaBlend()
        val pauseBtn = MenuUiController.pauseBtnRect
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(0f, 828f, NeonBreakerEngine.WORLD_W, 132f)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 0.65f)
        shapes.rect(0f, 958f, NeonBreakerEngine.WORLD_W, 2f)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 0.55f)
        shapes.rect(0f, 828f, NeonBreakerEngine.WORLD_W, 2f)

        // Pause button (>= 48dp equivalent touch target)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
        shapes.rect(pauseBtn.x, pauseBtn.y, pauseBtn.w, pauseBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(pauseBtn.x, pauseBtn.y, pauseBtn.w, pauseBtn.h)
        if (layoutMetrics.visibleLeft < -1f) {
            setHexColor(NeonBreakerPalette.BORDER_SUBTLE, 0.9f)
            shapes.line(0f, 828f, 0f, 960f)
            shapes.line(NeonBreakerEngine.WORLD_W, 828f, NeonBreakerEngine.WORLD_W, 960f)
        }
        shapes.end()

        batch.begin()
        val comboTxt = if (engine.combo > 1) " x${engine.combo}" else ""
        drawLeftText("SCORE ${engine.score}$comboTxt", 16f, 912f, 1.32f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawLeftText("WAVE ${engine.wave}", 16f, 870f, 1.08f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawLeftText("LIVES ${engine.lives}", 126f, 870f, 1.08f, setScratchHex(NeonBreakerPalette.ACCENT_DANGER))
        drawLeftText("BEST ${engine.highScore}", 232f, 870f, 1.08f, setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS))

        val pauseLabel = if (engine.state == GameState.PAUSED) "RESUME" else "PAUSE"
        drawCenteredText(
            pauseLabel,
            pauseBtn.centerX,
            pauseBtn.centerY,
            1.08f,
            setScratchHex(NeonBreakerPalette.TEXT_PRIMARY),
        )
        batch.end()
    }

    private fun drawOverlay() {
        when (menu.overlay) {
            OverlayScreen.CONFIRM_RESET_SCORE -> drawConfirmResetOverlay()
            OverlayScreen.ABOUT -> drawAboutOverlay()
            OverlayScreen.SETTINGS -> drawSettingsOverlay()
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
        drawCenteredText(appTitleUpper, cx, 696f, 2.05f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("Drag the paddle. Break every brick.", cx, 638f, 1.12f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("Hit gold +2 bricks for multi-ball.", cx, 602f, 1.02f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        if (engine.highScore > 0 || engine.allTimeBestCombo > 0) {
            drawCenteredText(
                "BEST: ${engine.highScore}  |  COMBO: x${engine.allTimeBestCombo}",
                cx,
                562f,
                1.08f,
                setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS),
            )
        } else {
            drawCenteredText("3 LIVES  |  COMBO UP TO x6", cx, 562f, 1.02f, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))
        }
        drawCenteredText("PLAY", playBtn.centerX, playBtn.centerY, 1.48f, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        drawCenteredText("SETTINGS", settingsBtn.centerX, settingsBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("ABOUT", aboutBtn.centerX, aboutBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(titleFooterText, cx, 290f, 0.98f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("Offline arcade - no ads", cx, 256f, 0.92f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        batch.end()
    }

    private fun drawSettingsOverlay() {
        val card = MenuUiController.settingsCardRect
        val soundBtn = MenuUiController.settingsSoundBtn
        val hapticsBtn = MenuUiController.settingsHapticsBtn
        val reducedBtn = MenuUiController.settingsReducedMotionBtn
        val resetBtn = MenuUiController.settingsResetScoreBtn
        val aboutBtn = MenuUiController.settingsAboutBtn
        val doneBtn = MenuUiController.settingsDoneBtn
        val hasSavedRecords = engine.highScore > 0 || engine.allTimeBestCombo > 0
        val systemReduced = buildInfo.systemReducedMotionProvider()
        val reducedActive = settings.reducedMotion || systemReduced

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        drawFullScreenScrim()
        setHexColor(NeonBreakerPalette.SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(NeonBreakerPalette.SURFACE_ELEVATED, 1f)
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

        // Non-color-only toggle status pips (filled bright indicator when active)
        if (settings.soundEnabled) {
            setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
            shapes.rect(soundBtn.x + 12f, soundBtn.centerY - 6f, 12f, 12f)
        }
        if (settings.hapticsEnabled) {
            setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
            shapes.rect(hapticsBtn.x + 12f, hapticsBtn.centerY - 6f, 12f, 12f)
        }
        if (reducedActive) {
            setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
            shapes.rect(reducedBtn.x + 16f, reducedBtn.centerY - 6f, 12f, 12f)
        }
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(doneBtn.x, doneBtn.y, doneBtn.w, doneBtn.h)
        setHexColor(
            if (settings.soundEnabled) NeonBreakerPalette.ACCENT_PRIMARY else NeonBreakerPalette.BORDER_INTERACTIVE,
            1f,
        )
        shapes.rect(soundBtn.x, soundBtn.y, soundBtn.w, soundBtn.h)
        shapes.rect(soundBtn.x + 12f, soundBtn.centerY - 6f, 12f, 12f)
        setHexColor(
            if (settings.hapticsEnabled) NeonBreakerPalette.ACCENT_PRIMARY else NeonBreakerPalette.BORDER_INTERACTIVE,
            1f,
        )
        shapes.rect(hapticsBtn.x, hapticsBtn.y, hapticsBtn.w, hapticsBtn.h)
        shapes.rect(hapticsBtn.x + 12f, hapticsBtn.centerY - 6f, 12f, 12f)
        setHexColor(
            if (reducedActive) NeonBreakerPalette.ACCENT_PRIMARY else NeonBreakerPalette.BORDER_INTERACTIVE,
            1f,
        )
        shapes.rect(reducedBtn.x, reducedBtn.y, reducedBtn.w, reducedBtn.h)
        shapes.rect(reducedBtn.x + 16f, reducedBtn.centerY - 6f, 12f, 12f)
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
        drawCenteredText("SETTINGS", cx, 790f, 1.85f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("AUDIO & HAPTICS", cx, 744f, 0.96f, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))

        val soundLabel = if (settings.soundEnabled) "SOUND: ON" else "SOUND: OFF"
        drawCenteredText(soundLabel, soundBtn.centerX + 8f, soundBtn.centerY, 1.04f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        val hapticsLabel = if (settings.hapticsEnabled) "HAPTICS: ON" else "HAPTICS: OFF"
        drawCenteredText(hapticsLabel, hapticsBtn.centerX + 8f, hapticsBtn.centerY, 1.02f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))

        drawCenteredText("ACCESSIBILITY & DATA", cx, 622f, 0.96f, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))

        val reducedLabel = when {
            settings.reducedMotion -> "REDUCED MOTION: ON"
            systemReduced -> "REDUCED MOTION: SYSTEM"
            else -> "REDUCED MOTION: OFF"
        }
        drawCenteredText(reducedLabel, reducedBtn.centerX + 8f, reducedBtn.centerY, 1.10f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))

        val reducedHint = if (systemReduced && !settings.reducedMotion) {
            "System reduced motion active"
        } else {
            "Disables shake, flashes & trails"
        }
        drawCenteredText(reducedHint, cx, 502f, 0.90f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))

        if (hasSavedRecords) {
            drawCenteredText(
                "RESET BEST (${engine.highScore})",
                resetBtn.centerX,
                resetBtn.centerY,
                1.08f,
                setScratchHex(NeonBreakerPalette.TEXT_PRIMARY),
            )
        } else {
            drawCenteredText(
                "NO RECORDS SAVED",
                resetBtn.centerX,
                resetBtn.centerY,
                1.05f,
                setScratchHex(NeonBreakerPalette.TEXT_SECONDARY),
            )
        }

        drawCenteredText("ABOUT & LINKS", aboutBtn.centerX, aboutBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("DONE", doneBtn.centerX, doneBtn.centerY, 1.38f, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        batch.end()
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
        drawCenteredText("RESET HIGH SCORE?", cx, 588f, 1.6f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("Best: ${engine.highScore} | Combo: x${engine.allTimeBestCombo}", cx, 526f, 1.15f, setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS))
        drawCenteredText("Clears saved best score and combo.", cx, 480f, 1.02f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("CANCEL", cancelBtn.centerX, cancelBtn.centerY, 1.25f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("RESET", resetBtn.centerX, resetBtn.centerY, 1.25f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        batch.end()
    }

    private fun drawAboutOverlay() {
        val card = MenuUiController.aboutCardRect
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
        shapes.rect(pill.x, pill.y, pill.w, pill.h)
        shapes.rect(rateBtn.x, rateBtn.y, rateBtn.w, rateBtn.h)
        shapes.rect(shareBtn.x, shareBtn.y, shareBtn.w, shareBtn.h)
        shapes.rect(privacyBtn.x, privacyBtn.y, privacyBtn.w, privacyBtn.h)
        setHexColor(NeonBreakerPalette.BUTTON_PRIMARY, 1f)
        shapes.rect(closeBtn.x, closeBtn.y, closeBtn.w, closeBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(NeonBreakerPalette.ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(closeBtn.x, closeBtn.y, closeBtn.w, closeBtn.h)
        setHexColor(NeonBreakerPalette.ACCENT_SUCCESS, 0.85f)
        shapes.rect(pill.x, pill.y, pill.w, pill.h)
        setHexColor(NeonBreakerPalette.BORDER_INTERACTIVE, 1f)
        shapes.rect(rateBtn.x, rateBtn.y, rateBtn.w, rateBtn.h)
        shapes.rect(shareBtn.x, shareBtn.y, shareBtn.w, shareBtn.h)
        shapes.rect(privacyBtn.x, privacyBtn.y, privacyBtn.w, privacyBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("ABOUT", cx, 838f, 1.55f, setScratchHex(NeonBreakerPalette.ACCENT_PRIMARY))

        val texW = happyPuppyLogo.width.coerceAtLeast(1).toFloat()
        val texH = happyPuppyLogo.height.coerceAtLeast(1).toFloat()
        val logoScale = min(ABOUT_LOGO_MAX_W / texW, ABOUT_LOGO_MAX_H / texH)
        val drawW = texW * logoScale
        val drawH = texH * logoScale
        batch.setColor(1f, 1f, 1f, 1f)
        batch.draw(happyPuppyLogo, cx - drawW * 0.5f, 750f - drawH * 0.5f, drawW, drawH)

        drawCenteredText(appTitleUpper, cx, 666f, 1.75f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(formattedVersion, cx, 626f, 1.08f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("Happy Puppy Apps", cx, 594f, 1.12f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(
            "Offline, no ads, no data collected",
            pill.centerX,
            pill.centerY,
            0.96f,
            setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS),
        )
        drawCenteredText("MIT License - Open Source", cx, 498f, 1.0f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("RATE US", rateBtn.centerX, rateBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("SHARE", shareBtn.centerX, shareBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("PRIVACY POLICY", privacyBtn.centerX, privacyBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText(AppBuildInfo.PRIVACY_POLICY_DISPLAY, cx, 264f, 0.86f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("CLOSE", closeBtn.centerX, closeBtn.centerY, 1.38f, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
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
        drawCenteredText("PAUSED", cx, 632f, 1.95f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("Wave ${engine.wave} | Score ${engine.score}", cx, 582f, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        drawCenteredText("RESUME", resumeBtn.centerX, resumeBtn.centerY, 1.42f, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        drawCenteredText("RESTART", restartBtn.centerX, restartBtn.centerY, 1.12f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("SETTINGS", settingsBtn.centerX, settingsBtn.centerY, 1.12f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("MAIN MENU", mainMenuBtn.centerX, mainMenuBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        drawCenteredText("Back key resumes play", cx, 236f, 0.92f, setScratchHex(NeonBreakerPalette.TEXT_SECONDARY))
        batch.end()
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
        drawCenteredText("GAME OVER", cx, 684f, 1.95f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        if (hasNewRecord) {
            val badgeText = when {
                engine.isNewBestScore && engine.isNewBestCombo -> "NEW BEST SCORE & COMBO!"
                engine.isNewBestScore -> "NEW BEST SCORE!"
                else -> "NEW BEST COMBO!"
            }
            drawCenteredText(badgeText, badge.centerX, badge.centerY, 1.02f, setScratchHex(NeonBreakerPalette.ACCENT_SUCCESS))
        }
        val scoreLineColor = if (engine.isNewBestScore) NeonBreakerPalette.ACCENT_SUCCESS else NeonBreakerPalette.TEXT_PRIMARY
        drawCenteredText(
            "SCORE ${engine.score}  |  BEST ${engine.highScore}",
            cx,
            568f,
            1.15f,
            setScratchHex(scoreLineColor),
        )
        drawCenteredText(
            "WAVE REACHED: ${engine.wave}",
            cx,
            528f,
            1.08f,
            setScratchHex(NeonBreakerPalette.TEXT_SECONDARY),
        )
        val comboLineColor = if (engine.isNewBestCombo) NeonBreakerPalette.ACCENT_SUCCESS else NeonBreakerPalette.ACCENT_GOLD
        drawCenteredText(
            "BEST COMBO: x${engine.bestCombo}  (ALL-TIME x${engine.allTimeBestCombo})",
            cx,
            488f,
            0.98f,
            setScratchHex(comboLineColor),
        )
        drawCenteredText("PLAY AGAIN", playAgainBtn.centerX, playAgainBtn.centerY, 1.38f, setScratchHex(NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON))
        drawCenteredText("MAIN MENU", mainMenuBtn.centerX, mainMenuBtn.centerY, 1.15f, setScratchHex(NeonBreakerPalette.TEXT_PRIMARY))
        batch.end()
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
        drawCenteredText("HAPPY PUPPY APPS PRESENTS", cx, 468f, 1.25f, introSubtitleColor)
        drawCenteredText(appTitleUpper, cx, 412f, 2.2f, introTitleColor)
        drawCenteredText("TAP TO SKIP", cx, 270f, 1.1f, introHintColor)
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
