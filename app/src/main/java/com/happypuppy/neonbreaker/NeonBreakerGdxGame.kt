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
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.utils.viewport.FitViewport
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class NeonBreakerGdxGame(
    private val buildInfo: AppBuildInfo = AppBuildInfo(),
    private val onRateApp: () -> Unit = {},
    private val onShareApp: () -> Unit = {},
    private val onPrivacyPolicy: () -> Unit = {},
    private val onFirstFrameRendered: () -> Unit = {},
) : ApplicationAdapter() {
    companion object {
        private const val BACK_DEBOUNCE_MS = 150L

        // Option A Dark-First Arcade Surface Palette
        private const val COLOR_BG_CANVAS = 0x0B1020
        private const val COLOR_SURFACE_HUD = 0x11182C
        private const val COLOR_SURFACE_ELEVATED = 0x18223D
        private const val COLOR_SURFACE_DISABLED = 0x141C30
        private const val COLOR_BORDER_SUBTLE = 0x2B3A5C
        private const val COLOR_SCRIM = 0x070B16
        private const val COLOR_TEXT_PRIMARY = 0xF8FAFC
        private const val COLOR_TEXT_SECONDARY = 0x94A3B8
        private const val COLOR_ACCENT_PRIMARY = 0x22D3EE
        private const val COLOR_BUTTON_PRIMARY = 0x0891B2
        private const val COLOR_ACCENT_SUCCESS = 0x34D399
        private const val COLOR_ACCENT_DANGER = 0xFB7185
        private const val COLOR_BUTTON_DANGER_FILL = 0x4C1D2D
        private const val COLOR_ACCENT_GOLD = 0xFDE047

        private const val ABOUT_LOGO_MAX_W = 124f
        private const val ABOUT_LOGO_MAX_H = 104f
    }

    private lateinit var camera: OrthographicCamera
    private lateinit var viewport: FitViewport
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
    private val frameEvents = ArrayList<NeonBreakerEvent>(16)
    private val touchPoint = Vector2()
    private val scratchColor = Color()
    private var firstFrameNotified = false
    private var persistedProgress = NeonBreakerProgress()
    private var settings = NeonBreakerSettings()
    private var lastBackHandledMs: Long = 0L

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

    override fun create() {
        camera = OrthographicCamera()
        viewport = FitViewport(NeonBreakerEngine.WORLD_W, NeonBreakerEngine.WORLD_H, camera)
        viewport.apply(true)
        shapes = ShapeRenderer()
        batch = SpriteBatch()
        font = BitmapFont().apply {
            region.texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        }
        layout = GlyphLayout()
        happyPuppyLogo = Texture(Gdx.files.internal("images/happy_puppy_logo.png")).apply {
            setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        }

        audio.load()
        loadPersistedProgress()
        syncMusicState()
        Gdx.input.setCatchKey(Input.Keys.BACK, true)

        Gdx.input.inputProcessor = object : InputAdapter() {
            override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (splash.isActive) {
                    splash.skip()
                    audio.playUiTap()
                    syncMusicState()
                    return true
                }
                viewport.unproject(touchPoint.set(screenX.toFloat(), screenY.toFloat()))
                val x = touchPoint.x
                val y = touchPoint.y

                val prevOverlay = menu.overlay
                val wasBlocking = menu.isModalBlockingGameplay(engine.state)
                val action = menu.handleTap(
                    engine.state,
                    x,
                    y,
                    engine.highScore,
                    engine.allTimeBestCombo,
                )
                if (action != MenuAction.None) {
                    executeMenuAction(action)
                    audio.playUiTap()
                    syncMusicState()
                    return true
                }
                if (menu.overlay != prevOverlay) {
                    audio.playUiTap()
                    syncMusicState()
                    return true
                }
                if (wasBlocking || menu.isModalBlockingGameplay(engine.state)) {
                    return true
                }

                if (y < NeonBreakerEngine.PLAY_TOP) {
                    engine.setPaddleTarget(x)
                    if (engine.launchDockedBalls()) {
                        audio.playPaddleLaunch(x)
                    }
                }
                return true
            }

            override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
                if (splash.isActive) return true
                if (menu.isModalBlockingGameplay(engine.state)) return true
                viewport.unproject(touchPoint.set(screenX.toFloat(), screenY.toFloat()))
                if (touchPoint.y <= NeonBreakerEngine.PLAY_TOP + 20f) {
                    engine.setPaddleTarget(touchPoint.x)
                }
                return true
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
            return
        }
        val prevOverlay = menu.overlay
        val result = menu.handleBackKey(engine.state)
        if (result.action != MenuAction.None) {
            executeMenuAction(result.action)
            audio.playUiTap()
            syncMusicState()
        } else if (menu.overlay != prevOverlay) {
            audio.playUiTap()
            syncMusicState()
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
        viewport.update(width, height, true)
    }

    override fun pause() {
        engine.pauseIfPlaying()
        audio.onAppPause()
        persistProgressIfDirty()
    }

    override fun resume() {
        engine.setReducedMotion(effectiveReducedMotion)
        audio.onAppResume()
        syncMusicState()
    }

    override fun render() {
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
        syncMusicState()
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
        camera.position.set(NeonBreakerEngine.WORLD_W * 0.5f + sx, NeonBreakerEngine.WORLD_H * 0.5f + sy, 0f)
        camera.update()

        Gdx.gl.glClearColor(0.043f, 0.063f, 0.125f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)

        enableAlphaBlend()

        shapes.projectionMatrix = camera.combined
        batch.projectionMatrix = camera.combined

        drawPlayfieldShapes(reducedMotion)
        drawPlayfieldText()

        // Reset camera for crisp unshaken HUD & overlays
        camera.position.set(NeonBreakerEngine.WORLD_W * 0.5f, NeonBreakerEngine.WORLD_H * 0.5f, 0f)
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

    private fun drawPlayfieldShapes(reducedMotion: Boolean) {
        // Grid + border lines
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

        shapes.setColor(0.133f, 0.827f, 0.933f, 0.45f)
        shapes.line(NeonBreakerEngine.PLAY_LEFT, NeonBreakerEngine.PLAY_TOP, NeonBreakerEngine.PLAY_RIGHT, NeonBreakerEngine.PLAY_TOP)
        shapes.line(NeonBreakerEngine.PLAY_LEFT, NeonBreakerEngine.PLAY_BOTTOM, NeonBreakerEngine.PLAY_LEFT, NeonBreakerEngine.PLAY_TOP)
        shapes.line(NeonBreakerEngine.PLAY_RIGHT, NeonBreakerEngine.PLAY_BOTTOM, NeonBreakerEngine.PLAY_RIGHT, NeonBreakerEngine.PLAY_TOP)

        for (rg in engine.rings) {
            val t = (rg.life / rg.maxLife).coerceIn(0f, 1f)
            setHexColor(rg.colorRgb, t * 0.85f)
            shapes.circle(rg.x, rg.y, rg.radius, 36)
        }
        shapes.end()

        // Filled elements: stars, bricks, particles, paddle, balls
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
            if (br.hitFlash > 0f) c.lerp(Color.WHITE, br.hitFlash * 0.7f)

            shapes.setColor(c.r, c.g, c.b, 0.22f)
            shapes.rect(br.rect.x - 2.5f, br.rect.y - 2.5f, br.rect.w + 5f, br.rect.h + 5f)
            shapes.setColor(c.r, c.g, c.b, 1f)
            shapes.rect(br.rect.x, br.rect.y, br.rect.w, br.rect.h)
            shapes.setColor(1f, 1f, 1f, 0.32f)
            shapes.rect(br.rect.x + 2f, br.rect.top - 6f, br.rect.w - 4f, 4f)
        }

        for (p in engine.particles) {
            val t = (p.life / p.maxLife).coerceIn(0f, 1f)
            setHexColor(p.colorRgb, t)
            shapes.circle(p.x, p.y, p.size * (0.4f + 0.6f * t), 8)
        }

        // Paddle
        val px = engine.paddleX - NeonBreakerEngine.PADDLE_W * 0.5f
        val py = NeonBreakerEngine.PADDLE_Y - NeonBreakerEngine.PADDLE_H * 0.5f
        val pcol = setScratchHex(COLOR_ACCENT_PRIMARY).lerp(Color.WHITE, engine.paddleFlash * 0.6f)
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

        // Armor brick inner frames
        shapes.begin(ShapeRenderer.ShapeType.Line)
        shapes.setColor(1f, 1f, 1f, 0.7f)
        for (br in engine.bricks) {
            if (br.hp > 1) {
                shapes.rect(br.rect.x + 3f, br.rect.y + 3f, br.rect.w - 6f, br.rect.h - 6f)
            }
        }
        shapes.end()
    }

    private fun drawPlayfieldText() {
        batch.begin()
        for (br in engine.bricks) {
            if (br.multiball) {
                drawCenteredText("+2", br.rect.centerX, br.rect.centerY, 1.15f, setScratchHex(COLOR_BG_CANVAS))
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
                setScratchHex(COLOR_ACCENT_PRIMARY, a),
            )
        }
        batch.end()
    }

    private fun drawHud() {
        enableAlphaBlend()
        val pauseBtn = MenuUiController.pauseBtnRect
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        setHexColor(COLOR_SURFACE_HUD, 0.96f)
        shapes.rect(0f, 828f, NeonBreakerEngine.WORLD_W, 132f)
        setHexColor(COLOR_ACCENT_PRIMARY, 0.45f)
        shapes.rect(0f, 828f, NeonBreakerEngine.WORLD_W, 2f)

        // Pause button
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(pauseBtn.x, pauseBtn.y, pauseBtn.w, pauseBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(pauseBtn.x, pauseBtn.y, pauseBtn.w, pauseBtn.h)
        shapes.end()

        batch.begin()
        val comboTxt = if (engine.combo > 1) " x${engine.combo}" else ""
        drawLeftText("SCORE ${engine.score}$comboTxt", 16f, 906f, 1.32f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawLeftText("WAVE ${engine.wave}", 16f, 868f, 1.08f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawLeftText("LIVES ${engine.lives}", 130f, 868f, 1.08f, setScratchHex(COLOR_ACCENT_DANGER))
        drawLeftText("BEST ${engine.highScore}", 244f, 868f, 1.08f, setScratchHex(COLOR_ACCENT_SUCCESS))

        val pauseLabel = if (engine.state == GameState.PAUSED) "RESUME" else "PAUSE"
        drawCenteredText(pauseLabel, pauseBtn.centerX, pauseBtn.centerY, 1.05f, setScratchHex(COLOR_TEXT_PRIMARY))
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

    private fun drawTitleOverlay() {
        val card = MenuUiController.titleCardRect
        val playBtn = MenuUiController.titlePlayBtn
        val settingsBtn = MenuUiController.titleSettingsBtn
        val aboutBtn = MenuUiController.titleAboutBtn

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        setHexColor(COLOR_SCRIM, 0.76f)
        shapes.rect(0f, 0f, NeonBreakerEngine.WORLD_W, NeonBreakerEngine.WORLD_H)
        setHexColor(COLOR_SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(COLOR_BUTTON_PRIMARY, 1f)
        shapes.rect(playBtn.x, playBtn.y, playBtn.w, playBtn.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(COLOR_ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(playBtn.x, playBtn.y, playBtn.w, playBtn.h)
        setHexColor(COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText(appTitleUpper, cx, 670f, 2.05f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("Drag the paddle. Break every brick.", cx, 616f, 1.12f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawCenteredText("Hit gold +2 bricks for multi-ball.", cx, 582f, 1.02f, setScratchHex(COLOR_TEXT_SECONDARY))
        if (engine.highScore > 0 || engine.allTimeBestCombo > 0) {
            drawCenteredText(
                "BEST: ${engine.highScore}  |  COMBO: x${engine.allTimeBestCombo}",
                cx,
                544f,
                1.08f,
                setScratchHex(COLOR_ACCENT_SUCCESS),
            )
        } else {
            drawCenteredText("3 LIVES  |  COMBO UP TO x6", cx, 544f, 1.02f, setScratchHex(COLOR_ACCENT_PRIMARY))
        }
        drawCenteredText("PLAY", playBtn.centerX, playBtn.centerY, 1.45f, Color.WHITE)
        drawCenteredText("SETTINGS", settingsBtn.centerX, settingsBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("ABOUT", aboutBtn.centerX, aboutBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText(titleFooterText, cx, 294f, 0.98f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawCenteredText("Offline arcade - no ads", cx, 264f, 0.92f, setScratchHex(COLOR_TEXT_SECONDARY))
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
        setHexColor(COLOR_SCRIM, 0.76f)
        shapes.rect(0f, 0f, NeonBreakerEngine.WORLD_W, NeonBreakerEngine.WORLD_H)
        setHexColor(COLOR_SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(soundBtn.x, soundBtn.y, soundBtn.w, soundBtn.h)
        shapes.rect(hapticsBtn.x, hapticsBtn.y, hapticsBtn.w, hapticsBtn.h)
        shapes.rect(reducedBtn.x, reducedBtn.y, reducedBtn.w, reducedBtn.h)
        setHexColor(if (hasSavedRecords) COLOR_BUTTON_DANGER_FILL else COLOR_SURFACE_DISABLED, 1f)
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        setHexColor(COLOR_BUTTON_PRIMARY, 1f)
        shapes.rect(doneBtn.x, doneBtn.y, doneBtn.w, doneBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(COLOR_ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(doneBtn.x, doneBtn.y, doneBtn.w, doneBtn.h)
        setHexColor(if (settings.soundEnabled) COLOR_ACCENT_PRIMARY else COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(soundBtn.x, soundBtn.y, soundBtn.w, soundBtn.h)
        setHexColor(if (settings.hapticsEnabled) COLOR_ACCENT_PRIMARY else COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(hapticsBtn.x, hapticsBtn.y, hapticsBtn.w, hapticsBtn.h)
        setHexColor(if (reducedActive) COLOR_ACCENT_PRIMARY else COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(reducedBtn.x, reducedBtn.y, reducedBtn.w, reducedBtn.h)
        setHexColor(if (hasSavedRecords) COLOR_ACCENT_DANGER else COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        setHexColor(COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(aboutBtn.x, aboutBtn.y, aboutBtn.w, aboutBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("SETTINGS", cx, 772f, 1.85f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("AUDIO & HAPTICS", cx, 724f, 0.96f, setScratchHex(COLOR_ACCENT_PRIMARY))

        val soundLabel = if (settings.soundEnabled) "SOUND: ON" else "SOUND: OFF"
        drawCenteredText(soundLabel, soundBtn.centerX, soundBtn.centerY, 1.05f, setScratchHex(COLOR_TEXT_PRIMARY))
        val hapticsLabel = if (settings.hapticsEnabled) "HAPTICS: ON" else "HAPTICS: OFF"
        drawCenteredText(hapticsLabel, hapticsBtn.centerX, hapticsBtn.centerY, 1.05f, setScratchHex(COLOR_TEXT_PRIMARY))

        drawCenteredText("ACCESSIBILITY & DATA", cx, 618f, 0.96f, setScratchHex(COLOR_ACCENT_PRIMARY))

        val reducedLabel = when {
            settings.reducedMotion -> "REDUCED MOTION: ON"
            systemReduced -> "REDUCED MOTION: SYSTEM"
            else -> "REDUCED MOTION: OFF"
        }
        drawCenteredText(reducedLabel, reducedBtn.centerX, reducedBtn.centerY, 1.12f, setScratchHex(COLOR_TEXT_PRIMARY))

        val reducedHint = if (systemReduced && !settings.reducedMotion) {
            "System reduced motion active"
        } else {
            "Disables shake & heavy particles"
        }
        drawCenteredText(reducedHint, cx, 502f, 0.90f, setScratchHex(COLOR_TEXT_SECONDARY))

        if (hasSavedRecords) {
            drawCenteredText(
                "RESET BEST (${engine.highScore})",
                resetBtn.centerX,
                resetBtn.centerY,
                1.08f,
                setScratchHex(COLOR_TEXT_PRIMARY),
            )
        } else {
            drawCenteredText(
                "NO RECORDS SAVED",
                resetBtn.centerX,
                resetBtn.centerY,
                1.05f,
                setScratchHex(COLOR_TEXT_SECONDARY),
            )
        }

        drawCenteredText("ABOUT & LINKS", aboutBtn.centerX, aboutBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("DONE", doneBtn.centerX, doneBtn.centerY, 1.35f, Color.WHITE)
        batch.end()
    }

    private fun drawConfirmResetOverlay() {
        val card = MenuUiController.confirmResetCardRect
        val cancelBtn = MenuUiController.confirmCancelBtn
        val resetBtn = MenuUiController.confirmResetBtn

        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        setHexColor(COLOR_SCRIM, 0.76f)
        shapes.rect(0f, 0f, NeonBreakerEngine.WORLD_W, NeonBreakerEngine.WORLD_H)
        setHexColor(COLOR_SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(cancelBtn.x, cancelBtn.y, cancelBtn.w, cancelBtn.h)
        setHexColor(COLOR_BUTTON_DANGER_FILL, 1f)
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(COLOR_ACCENT_DANGER, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(resetBtn.x, resetBtn.y, resetBtn.w, resetBtn.h)
        setHexColor(COLOR_ACCENT_PRIMARY, 1f)
        shapes.rect(cancelBtn.x, cancelBtn.y, cancelBtn.w, cancelBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("RESET HIGH SCORE?", cx, 578f, 1.6f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("Best: ${engine.highScore} | Combo: x${engine.allTimeBestCombo}", cx, 518f, 1.15f, setScratchHex(COLOR_ACCENT_SUCCESS))
        drawCenteredText("Clears saved best score and combo.", cx, 474f, 1.02f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawCenteredText("CANCEL", cancelBtn.centerX, cancelBtn.centerY, 1.25f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("RESET", resetBtn.centerX, resetBtn.centerY, 1.25f, setScratchHex(COLOR_TEXT_PRIMARY))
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
        setHexColor(COLOR_SCRIM, 0.76f)
        shapes.rect(0f, 0f, NeonBreakerEngine.WORLD_W, NeonBreakerEngine.WORLD_H)
        setHexColor(COLOR_SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(pill.x, pill.y, pill.w, pill.h)
        shapes.rect(rateBtn.x, rateBtn.y, rateBtn.w, rateBtn.h)
        shapes.rect(shareBtn.x, shareBtn.y, shareBtn.w, shareBtn.h)
        shapes.rect(privacyBtn.x, privacyBtn.y, privacyBtn.w, privacyBtn.h)
        setHexColor(COLOR_BUTTON_PRIMARY, 1f)
        shapes.rect(closeBtn.x, closeBtn.y, closeBtn.w, closeBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(COLOR_ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(closeBtn.x, closeBtn.y, closeBtn.w, closeBtn.h)
        setHexColor(COLOR_ACCENT_SUCCESS, 0.85f)
        shapes.rect(pill.x, pill.y, pill.w, pill.h)
        setHexColor(COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(rateBtn.x, rateBtn.y, rateBtn.w, rateBtn.h)
        shapes.rect(shareBtn.x, shareBtn.y, shareBtn.w, shareBtn.h)
        shapes.rect(privacyBtn.x, privacyBtn.y, privacyBtn.w, privacyBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("ABOUT", cx, 822f, 1.55f, setScratchHex(COLOR_ACCENT_PRIMARY))

        val texW = happyPuppyLogo.width.coerceAtLeast(1).toFloat()
        val texH = happyPuppyLogo.height.coerceAtLeast(1).toFloat()
        val logoScale = min(ABOUT_LOGO_MAX_W / texW, ABOUT_LOGO_MAX_H / texH)
        val drawW = texW * logoScale
        val drawH = texH * logoScale
        batch.setColor(1f, 1f, 1f, 1f)
        batch.draw(happyPuppyLogo, cx - drawW * 0.5f, 732f - drawH * 0.5f, drawW, drawH)

        drawCenteredText(appTitleUpper, cx, 646f, 1.75f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText(formattedVersion, cx, 606f, 1.08f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawCenteredText("Happy Puppy Apps", cx, 574f, 1.12f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText(
            "Offline, no ads, no data collected",
            pill.centerX,
            pill.centerY,
            0.96f,
            setScratchHex(COLOR_ACCENT_SUCCESS),
        )
        drawCenteredText("MIT License - Open Source", cx, 480f, 1.0f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawCenteredText("RATE US", rateBtn.centerX, rateBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("SHARE", shareBtn.centerX, shareBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("PRIVACY POLICY", privacyBtn.centerX, privacyBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText(AppBuildInfo.PRIVACY_POLICY_DISPLAY, cx, 266f, 0.86f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawCenteredText("CLOSE", closeBtn.centerX, closeBtn.centerY, 1.35f, Color.WHITE)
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
        setHexColor(COLOR_SCRIM, 0.76f)
        shapes.rect(0f, 0f, NeonBreakerEngine.WORLD_W, NeonBreakerEngine.PLAY_TOP)
        setHexColor(COLOR_SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(COLOR_BUTTON_PRIMARY, 1f)
        shapes.rect(resumeBtn.x, resumeBtn.y, resumeBtn.w, resumeBtn.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(restartBtn.x, restartBtn.y, restartBtn.w, restartBtn.h)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(COLOR_ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(resumeBtn.x, resumeBtn.y, resumeBtn.w, resumeBtn.h)
        setHexColor(COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(restartBtn.x, restartBtn.y, restartBtn.w, restartBtn.h)
        shapes.rect(settingsBtn.x, settingsBtn.y, settingsBtn.w, settingsBtn.h)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("PAUSED", cx, 616f, 1.95f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("Wave ${engine.wave} | Score ${engine.score}", cx, 566f, 1.15f, setScratchHex(COLOR_TEXT_SECONDARY))
        drawCenteredText("RESUME", resumeBtn.centerX, resumeBtn.centerY, 1.4f, Color.WHITE)
        drawCenteredText("RESTART", restartBtn.centerX, restartBtn.centerY, 1.12f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("SETTINGS", settingsBtn.centerX, settingsBtn.centerY, 1.12f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("MAIN MENU", mainMenuBtn.centerX, mainMenuBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        drawCenteredText("Back key resumes play", cx, 252f, 0.92f, setScratchHex(COLOR_TEXT_SECONDARY))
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
        setHexColor(COLOR_SCRIM, 0.76f)
        shapes.rect(0f, 0f, NeonBreakerEngine.WORLD_W, NeonBreakerEngine.PLAY_TOP)
        setHexColor(COLOR_SURFACE_HUD, 0.96f)
        shapes.rect(card.x, card.y, card.w, card.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(stats.x, stats.y, stats.w, stats.h)
        if (hasNewRecord) {
            shapes.rect(badge.x, badge.y, badge.w, badge.h)
        }
        setHexColor(COLOR_BUTTON_PRIMARY, 1f)
        shapes.rect(playAgainBtn.x, playAgainBtn.y, playAgainBtn.w, playAgainBtn.h)
        setHexColor(COLOR_SURFACE_ELEVATED, 1f)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(COLOR_ACCENT_PRIMARY, 1f)
        shapes.rect(card.x, card.y, card.w, card.h)
        shapes.rect(playAgainBtn.x, playAgainBtn.y, playAgainBtn.w, playAgainBtn.h)
        setHexColor(COLOR_BORDER_SUBTLE, 1f)
        shapes.rect(stats.x, stats.y, stats.w, stats.h)
        shapes.rect(mainMenuBtn.x, mainMenuBtn.y, mainMenuBtn.w, mainMenuBtn.h)
        if (hasNewRecord) {
            setHexColor(COLOR_ACCENT_SUCCESS, 1f)
            shapes.rect(badge.x, badge.y, badge.w, badge.h)
        }
        shapes.end()

        batch.begin()
        val cx = NeonBreakerEngine.WORLD_W * 0.5f
        drawCenteredText("GAME OVER", cx, 668f, 1.95f, setScratchHex(COLOR_TEXT_PRIMARY))
        if (hasNewRecord) {
            val badgeText = when {
                engine.isNewBestScore && engine.isNewBestCombo -> "NEW BEST SCORE & COMBO!"
                engine.isNewBestScore -> "NEW BEST SCORE!"
                else -> "NEW BEST COMBO!"
            }
            drawCenteredText(badgeText, badge.centerX, badge.centerY, 1.02f, setScratchHex(COLOR_ACCENT_SUCCESS))
        }
        val scoreLineColor = if (engine.isNewBestScore) COLOR_ACCENT_SUCCESS else COLOR_TEXT_PRIMARY
        drawCenteredText(
            "SCORE ${engine.score}  |  BEST ${engine.highScore}",
            cx,
            558f,
            1.15f,
            setScratchHex(scoreLineColor),
        )
        drawCenteredText(
            "WAVE REACHED: ${engine.wave}",
            cx,
            518f,
            1.08f,
            setScratchHex(COLOR_TEXT_SECONDARY),
        )
        val comboLineColor = if (engine.isNewBestCombo) COLOR_ACCENT_SUCCESS else COLOR_ACCENT_GOLD
        drawCenteredText(
            "BEST COMBO: x${engine.bestCombo}  (ALL-TIME x${engine.allTimeBestCombo})",
            cx,
            480f,
            0.98f,
            setScratchHex(comboLineColor),
        )
        drawCenteredText("PLAY AGAIN", playAgainBtn.centerX, playAgainBtn.centerY, 1.35f, Color.WHITE)
        drawCenteredText("MAIN MENU", mainMenuBtn.centerX, mainMenuBtn.centerY, 1.15f, setScratchHex(COLOR_TEXT_PRIMARY))
        batch.end()
    }

    private fun drawStartupIntro() {
        enableAlphaBlend()
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.setColor(0.043f, 0.063f, 0.125f, splash.backdropAlpha)
        shapes.rect(0f, 0f, NeonBreakerEngine.WORLD_W, NeonBreakerEngine.WORLD_H)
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
        setHexColor(0x1C2947, ca)
        shapes.rect(140f, 336f, 260f, 8f)
        setHexColor(COLOR_ACCENT_PRIMARY, ca)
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
