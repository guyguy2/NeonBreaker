package com.happypuppy.orbitalbreak

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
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

class OrbitalBreakGdxGame(
    private val isReducedMotion: () -> Boolean = { false },
    private val onFirstFrameRendered: () -> Unit = {},
) : ApplicationAdapter() {
    private lateinit var camera: OrthographicCamera
    private lateinit var viewport: FitViewport
    private lateinit var shapes: ShapeRenderer
    private lateinit var batch: SpriteBatch
    private lateinit var font: BitmapFont
    private lateinit var layout: GlyphLayout
    private lateinit var happyPuppyLogo: Texture

    private val engine = OrbitalBreakEngine()
    private val splash = StartupSplashController()
    private val touchPoint = Vector2()
    private var firstFrameNotified = false

    // Scratch colors reused across startup intro frames (allocation-free render loop)
    private val introSubtitleColor = Color(0.580f, 0.639f, 0.722f, 1f)
    private val introTitleColor = Color(0.133f, 0.827f, 0.933f, 1f)
    private val introHintColor = Color(0.973f, 0.980f, 0.988f, 1f)

    // Interactive HUD & overlay hit rects in Y-up world coords (540 x 960)
    private val pauseBtnRect = RectF(428f, 854f, 96f, 48f)
    private val primaryBtnRect = RectF(160f, 412f, 220f, 52f)
    private val secondaryBtnRect = RectF(160f, 348f, 220f, 48f)

    override fun create() {
        camera = OrthographicCamera()
        viewport = FitViewport(OrbitalBreakEngine.WORLD_W, OrbitalBreakEngine.WORLD_H, camera)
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

        Gdx.input.inputProcessor = object : InputAdapter() {
            override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
                if (splash.isActive) {
                    splash.skip()
                    return true
                }
                viewport.unproject(touchPoint.set(screenX.toFloat(), screenY.toFloat()))
                val x = touchPoint.x
                val y = touchPoint.y

                if (contains(pauseBtnRect, x, y)) {
                    engine.togglePause()
                    return true
                }

                if (engine.state != GameState.PLAYING) {
                    if (contains(primaryBtnRect, x, y)) {
                        when (engine.state) {
                            GameState.READY -> engine.startPlay()
                            GameState.PAUSED -> engine.togglePause()
                            GameState.GAME_OVER -> engine.resetGame(true)
                            GameState.PLAYING -> Unit
                        }
                        return true
                    }
                    if (engine.state == GameState.PAUSED && contains(secondaryBtnRect, x, y)) {
                        engine.resetGame(true)
                        return true
                    }
                    if (engine.state == GameState.READY && y < OrbitalBreakEngine.PLAY_TOP) {
                        engine.setPaddleTarget(x)
                        engine.startPlay()
                        return true
                    }
                    return true
                }

                if (y < OrbitalBreakEngine.PLAY_TOP) {
                    engine.setPaddleTarget(x)
                    engine.launchDockedBalls()
                }
                return true
            }

            override fun touchDragged(screenX: Int, screenY: Int, pointer: Int): Boolean {
                if (splash.isActive) return true
                if (engine.state != GameState.PLAYING && engine.state != GameState.READY) return false
                viewport.unproject(touchPoint.set(screenX.toFloat(), screenY.toFloat()))
                if (touchPoint.y <= OrbitalBreakEngine.PLAY_TOP + 20f) {
                    engine.setPaddleTarget(touchPoint.x)
                }
                return true
            }
        }
    }

    override fun resize(width: Int, height: Int) {
        viewport.update(width, height, true)
    }

    override fun render() {
        val rawDt = Gdx.graphics.deltaTime
        if (splash.isActive) {
            splash.step(rawDt, isReducedMotion())
        }
        engine.step(rawDt)

        val sx = if (engine.shakeIntensity > 0f) (Random.nextFloat() * 2f - 1f) * engine.shakeIntensity else 0f
        val sy = if (engine.shakeIntensity > 0f) (Random.nextFloat() * 2f - 1f) * engine.shakeIntensity else 0f
        camera.position.set(OrbitalBreakEngine.WORLD_W * 0.5f + sx, OrbitalBreakEngine.WORLD_H * 0.5f + sy, 0f)
        camera.update()

        Gdx.gl.glClearColor(0.043f, 0.063f, 0.125f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)

        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        shapes.projectionMatrix = camera.combined
        batch.projectionMatrix = camera.combined

        drawPlayfieldShapes()
        drawPlayfieldText()

        // Reset camera for crisp unshaken HUD & overlays
        camera.position.set(OrbitalBreakEngine.WORLD_W * 0.5f, OrbitalBreakEngine.WORLD_H * 0.5f, 0f)
        camera.update()
        shapes.projectionMatrix = camera.combined
        batch.projectionMatrix = camera.combined

        drawHud()
        if (engine.state != GameState.PLAYING) {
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

    private fun drawPlayfieldShapes() {
        // Grid + border lines
        shapes.begin(ShapeRenderer.ShapeType.Line)
        shapes.setColor(0.11f, 0.16f, 0.28f, 0.45f)
        var gx = 36f
        while (gx < OrbitalBreakEngine.WORLD_W) {
            shapes.line(gx, OrbitalBreakEngine.PLAY_BOTTOM, gx, OrbitalBreakEngine.PLAY_TOP)
            gx += 48f
        }
        var gy = OrbitalBreakEngine.PLAY_BOTTOM + 48f
        while (gy < OrbitalBreakEngine.PLAY_TOP) {
            shapes.line(OrbitalBreakEngine.PLAY_LEFT, gy, OrbitalBreakEngine.PLAY_RIGHT, gy)
            gy += 48f
        }

        shapes.setColor(0.133f, 0.827f, 0.933f, 0.45f)
        shapes.line(OrbitalBreakEngine.PLAY_LEFT, OrbitalBreakEngine.PLAY_TOP, OrbitalBreakEngine.PLAY_RIGHT, OrbitalBreakEngine.PLAY_TOP)
        shapes.line(OrbitalBreakEngine.PLAY_LEFT, OrbitalBreakEngine.PLAY_BOTTOM, OrbitalBreakEngine.PLAY_LEFT, OrbitalBreakEngine.PLAY_TOP)
        shapes.line(OrbitalBreakEngine.PLAY_RIGHT, OrbitalBreakEngine.PLAY_BOTTOM, OrbitalBreakEngine.PLAY_RIGHT, OrbitalBreakEngine.PLAY_TOP)

        for (rg in engine.rings) {
            val t = (rg.life / rg.maxLife).coerceIn(0f, 1f)
            setHexColor(rg.colorRgb, t * 0.85f)
            shapes.circle(rg.x, rg.y, rg.radius, 36)
        }
        shapes.end()

        // Filled elements: stars, bricks, particles, paddle, balls
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        for (s in engine.stars) {
            val alpha = 0.25f + 0.35f * (0.5f + 0.5f * sin(engine.elapsed * 2.2f + s.phase))
            shapes.setColor(0.75f, 0.88f, 1f, alpha)
            shapes.circle(s.x, s.y, s.r, 8)
        }

        for (br in engine.bricks) {
            val c = hexColor(br.colorRgb)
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
        val px = engine.paddleX - OrbitalBreakEngine.PADDLE_W * 0.5f
        val py = OrbitalBreakEngine.PADDLE_Y - OrbitalBreakEngine.PADDLE_H * 0.5f
        val pcol = hexColor(0x22D3EE).lerp(Color.WHITE, engine.paddleFlash * 0.6f)
        shapes.setColor(0.133f, 0.827f, 0.933f, 0.25f)
        shapes.rect(px - 4f, py - 4f, OrbitalBreakEngine.PADDLE_W + 8f, OrbitalBreakEngine.PADDLE_H + 8f)
        shapes.setColor(pcol.r, pcol.g, pcol.b, 1f)
        shapes.rect(px, py, OrbitalBreakEngine.PADDLE_W, OrbitalBreakEngine.PADDLE_H)
        shapes.setColor(1f, 1f, 1f, 0.55f)
        shapes.rect(px + 8f, py + OrbitalBreakEngine.PADDLE_H - 6f, OrbitalBreakEngine.PADDLE_W - 16f, 4f)

        // Balls + motion trail
        for (b in engine.balls) {
            val bc = hexColor(b.colorRgb)
            val total = b.trail.size.coerceAtLeast(1)
            var idx = 0
            for (pt in b.trail) {
                val frac = (idx + 1).toFloat() / total
                shapes.setColor(bc.r, bc.g, bc.b, frac * 0.35f)
                shapes.circle(pt.x, pt.y, OrbitalBreakEngine.BALL_RADIUS * frac * 0.8f, 10)
                idx++
            }
            shapes.setColor(bc.r, bc.g, bc.b, 0.25f)
            shapes.circle(b.x, b.y, OrbitalBreakEngine.BALL_RADIUS + 4f, 16)
            shapes.setColor(bc.r, bc.g, bc.b, 1f)
            shapes.circle(b.x, b.y, OrbitalBreakEngine.BALL_RADIUS, 16)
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
                drawCenteredText("+2", br.rect.centerX, br.rect.centerY, 1.15f, hexColor(0x0B1020))
            }
        }
        for (pop in engine.popups) {
            val t = (pop.life / pop.maxLife).coerceIn(0f, 1f)
            val c = hexColor(pop.colorRgb).apply { a = t }
            drawCenteredText(pop.text, pop.x, pop.y, 1.15f, c)
        }
        if (engine.waveBannerTimer > 0f && engine.state == GameState.PLAYING) {
            val a = min(1f, engine.waveBannerTimer * 1.5f)
            drawCenteredText(engine.waveBannerText, OrbitalBreakEngine.WORLD_W * 0.5f, 440f, 2.2f, Color(0.133f, 0.827f, 0.933f, a))
        }
        batch.end()
    }

    private fun drawHud() {
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.setColor(0.067f, 0.094f, 0.173f, 0.96f)
        shapes.rect(0f, 828f, OrbitalBreakEngine.WORLD_W, 132f)
        shapes.setColor(0.133f, 0.827f, 0.933f, 0.45f)
        shapes.rect(0f, 828f, OrbitalBreakEngine.WORLD_W, 2f)

        // Pause button
        setHexColor(0x334155, 1f)
        shapes.rect(pauseBtnRect.x, pauseBtnRect.y, pauseBtnRect.w, pauseBtnRect.h)
        shapes.end()

        batch.begin()
        val comboTxt = if (engine.combo > 1) " x${engine.combo}" else ""
        drawLeftText("SCORE ${engine.score}$comboTxt", 16f, 904f, 1.35f, hexColor(0xF8FAFC))
        drawLeftText("WAVE ${engine.wave}", 16f, 872f, 1.15f, hexColor(0x94A3B8))
        drawLeftText("LIVES: ${engine.lives}", 144f, 872f, 1.15f, hexColor(0xFB7185))

        val pauseLabel = if (engine.state == GameState.PAUSED) "RESUME" else "PAUSE"
        drawCenteredText(pauseLabel, pauseBtnRect.centerX, pauseBtnRect.centerY, 1.0f, Color.WHITE)
        batch.end()
    }

    private fun drawOverlay() {
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        val cardRect = RectF(85f, 320f, 370f, 320f)
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.setColor(0.03f, 0.05f, 0.10f, 0.72f)
        shapes.rect(0f, 0f, OrbitalBreakEngine.WORLD_W, 828f)

        shapes.setColor(0.067f, 0.094f, 0.173f, 0.96f)
        shapes.rect(cardRect.x, cardRect.y, cardRect.w, cardRect.h)

        setHexColor(0x0891B2, 1f)
        shapes.rect(primaryBtnRect.x, primaryBtnRect.y, primaryBtnRect.w, primaryBtnRect.h)
        if (engine.state == GameState.PAUSED) {
            setHexColor(0x334155, 1f)
            shapes.rect(secondaryBtnRect.x, secondaryBtnRect.y, secondaryBtnRect.w, secondaryBtnRect.h)
        }
        shapes.end()

        shapes.begin(ShapeRenderer.ShapeType.Line)
        setHexColor(0x22D3EE, 1f)
        shapes.rect(cardRect.x, cardRect.y, cardRect.w, cardRect.h)
        shapes.end()

        batch.begin()
        when (engine.state) {
            GameState.READY -> {
                drawCenteredText("ORBITAL BREAK", 270f, 592f, 2.0f, hexColor(0xF8FAFC))
                drawCenteredText("Drag the paddle. Break every brick.", 270f, 540f, 1.15f, hexColor(0x94A3B8))
                drawCenteredText("Hit gold +2 bricks for multi-ball.", 270f, 504f, 1.05f, hexColor(0x94A3B8))
                drawCenteredText("PLAY", primaryBtnRect.centerX, primaryBtnRect.centerY, 1.45f, Color.WHITE)
            }
            GameState.PAUSED -> {
                drawCenteredText("PAUSED", 270f, 592f, 2.0f, hexColor(0xF8FAFC))
                drawCenteredText("Wave ${engine.wave} | Score ${engine.score}", 270f, 536f, 1.15f, hexColor(0x94A3B8))
                drawCenteredText("RESUME", primaryBtnRect.centerX, primaryBtnRect.centerY, 1.4f, Color.WHITE)
                drawCenteredText("RESTART", secondaryBtnRect.centerX, secondaryBtnRect.centerY, 1.2f, Color.WHITE)
            }
            GameState.GAME_OVER -> {
                drawCenteredText("GAME OVER", 270f, 592f, 2.0f, hexColor(0xF8FAFC))
                drawCenteredText("Score: ${engine.score} | Wave: ${engine.wave}", 270f, 540f, 1.2f, hexColor(0x94A3B8))
                drawCenteredText("Best Combo: x${engine.bestCombo}", 270f, 510f, 1.15f, hexColor(0xFDE047))
                drawCenteredText("PLAY AGAIN", primaryBtnRect.centerX, primaryBtnRect.centerY, 1.35f, Color.WHITE)
            }
            GameState.PLAYING -> Unit
        }
        batch.end()
    }

    private fun drawStartupIntro() {
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.setColor(0.043f, 0.063f, 0.125f, splash.backdropAlpha)
        shapes.rect(0f, 0f, OrbitalBreakEngine.WORLD_W, OrbitalBreakEngine.WORLD_H)
        shapes.end()

        val ca = splash.contentAlpha
        if (ca <= 0.01f) return

        val cx = OrbitalBreakEngine.WORLD_W * 0.5f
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
        drawCenteredText("ORBITAL BREAK", cx, 412f, 2.2f, introTitleColor)
        drawCenteredText("TAP TO SKIP", cx, 270f, 1.1f, introHintColor)
        batch.end()

        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        setHexColor(0x1C2947, ca)
        shapes.rect(140f, 336f, 260f, 8f)
        setHexColor(0x22D3EE, ca)
        shapes.rect(140f, 336f, 260f * splash.progress, 8f)
        shapes.end()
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

    private fun contains(r: RectF, x: Float, y: Float): Boolean =
        x >= r.x && x <= r.right && y >= r.y && y <= r.top

    private fun hexColor(rgb: Int): Color =
        Color(((rgb shr 16) and 0xFF) / 255f, ((rgb shr 8) and 0xFF) / 255f, (rgb and 0xFF) / 255f, 1f)

    private fun setHexColor(rgb: Int, alpha: Float) {
        shapes.setColor(((rgb shr 16) and 0xFF) / 255f, ((rgb shr 8) and 0xFF) / 255f, (rgb and 0xFF) / 255f, alpha)
    }

    override fun dispose() {
        shapes.dispose()
        batch.dispose()
        font.dispose()
        happyPuppyLogo.dispose()
    }
}
