package com.happypuppy.neonbreaker

import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.graphics.g2d.BitmapFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * Verifies the 36px `arcade_ui.fnt` + `arcade_ui.png` bitmap font asset, optical centering,
 * crisp downsampled typography tokens (`<= 1.00f`), readability floors, glyph-fit margins across
 * every screen/modal/HUD/playfield control, and `>= 48` (72u = 48dp+) touch target heights.
 */
class UiTypographyAndFontTest {
    private data class GlyphMetric(val width: Int, val xOffset: Int, val xAdvance: Int)

    private val repoRoot: File by lazy {
        var dir = File(requireNotNull(System.getProperty("user.dir"))).canonicalFile
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").exists()) {
            dir = requireNotNull(dir.parentFile)
        }
        dir
    }

    private fun assetFile(relPath: String): File = File(repoRoot, "app/src/main/assets/$relPath")

    private val glyphs: Map<Int, GlyphMetric> by lazy {
        val fntFile = assetFile("fonts/arcade_ui.fnt")
        assertTrue("arcade_ui.fnt must exist", fntFile.isFile)
        val map = HashMap<Int, GlyphMetric>(128)
        val kvRegex = Regex("""(\w+)=([-0-9]+)""")
        for (line in fntFile.readLines()) {
            if (!line.startsWith("char ")) continue
            val attrs = kvRegex.findAll(line).associate { it.groupValues[1] to it.groupValues[2].toInt() }
            val id = attrs["id"] ?: continue
            map[id] = GlyphMetric(
                width = attrs["width"] ?: 0,
                xOffset = attrs["xoffset"] ?: 0,
                xAdvance = attrs["xadvance"] ?: 0,
            )
        }
        assertTrue("arcade_ui.fnt must declare ASCII glyphs", map.size >= 95)
        map
    }

    private fun textWidth(text: String, scale: Float): Float {
        if (text.isEmpty()) return 0f
        var x = 0
        var maxRight = 0
        for (ch in text) {
            val g = glyphs[ch.code] ?: error("Missing glyph '$ch' (${ch.code}) in arcade_ui.fnt")
            val right = x + g.xOffset + g.width
            if (right > maxRight) maxRight = right
            x += g.xAdvance
        }
        return maxOf(x, maxRight) * scale
    }

    private fun capHeight(scale: Float): Float = UiTypography.ARCADE_FONT_CAP_HEIGHT * scale

    private fun inkTop(centerY: Float, scale: Float): Float = centerY + capHeight(scale) * 0.5f

    private fun inkBottom(centerY: Float, scale: Float): Float =
        centerY - capHeight(scale) * 0.5f - UiTypography.ARCADE_FONT_DESCENT * scale

    @Test
    fun arcadeFontAssetParsesCleanlyAndOpticallyCentersCapsAndDigits() {
        val fntFile = assetFile("fonts/arcade_ui.fnt")
        val pngFile = assetFile("fonts/arcade_ui.png")
        assertTrue("arcade_ui.fnt must exist", fntFile.isFile)
        assertTrue("arcade_ui.png must exist", pngFile.isFile)

        val headerLine = fntFile.readLines().firstOrNull { it.startsWith("info ") }.orEmpty()
        assertTrue("arcade_ui.fnt must declare size=36", headerLine.contains("size=36"))

        val data = BitmapFont.BitmapFontData(FileHandle(fntFile), false)
        val image = ImageIO.read(pngFile)
        assertNotNull("arcade_ui.png must decode cleanly", image)

        assertEquals(UiTypography.ARCADE_FONT_CAP_HEIGHT, data.capHeight, 0.5f)
        assertEquals(-UiTypography.ARCADE_FONT_DESCENT, data.descent, 0.5f)
        assertEquals(1f, data.padTop, 0.01f)
        assertEquals(1f, data.padBottom, 0.01f)

        val centerY = 100f
        val drawY = centerY + data.capHeight * 0.5f
        val yAfterAscent = drawY + data.ascent

        for (ch in ('A'..'Z') + ('0'..'9')) {
            val g = data.getGlyph(ch)
            assertNotNull("Missing glyph '$ch'", g)
            val solidRows = (0 until g.height).filter { ry ->
                (0 until g.width).any { rx ->
                    ((image.getRGB(g.srcX + rx, g.srcY + ry) ushr 24) and 0xFF) >= 128
                }
            }
            assertTrue("Glyph '$ch' must contain visible ink", solidRows.isNotEmpty())
            val quadBot = yAfterAscent + g.yoffset
            val quadTop = quadBot + g.height
            val inkTopY = quadTop - solidRows.first().toFloat()
            val inkBotY = quadTop - (solidRows.last() + 1).toFloat()
            val inkMidY = (inkTopY + inkBotY) * 0.5f
            assertTrue(
                "Cap '$ch' ink mid ($inkMidY) must be within 1.0 atlas px of centerY ($centerY)",
                abs(inkMidY - centerY) <= 1.0f,
            )
        }

        // 1px transparent vertical safety rows for GL_LINEAR filtering on every visible ASCII glyph.
        for (id in 33..126) {
            val ch = id.toChar()
            val g = data.getGlyph(ch)
            assertNotNull("Missing ASCII glyph '$ch' ($id)", g)
            val topAlpha = (0 until g.width).maxOf { rx -> (image.getRGB(g.srcX + rx, g.srcY) ushr 24) and 0xFF }
            val botAlpha = (0 until g.width).maxOf { rx -> (image.getRGB(g.srcX + rx, g.srcY + g.height - 1) ushr 24) and 0xFF }
            assertEquals("Glyph '$ch' top padding row must be transparent", 0, topAlpha)
            assertEquals("Glyph '$ch' bottom padding row must be transparent", 0, botAlpha)
        }

        val digitAdvances = ('0'..'9').map { data.getGlyph(it).xadvance }.toSet()
        assertEquals("Digits 0-9 must use tabular uniform xadvance", 1, digitAdvances.size)
    }

    @Test
    fun allTypographyScalesStayDownsampledAndMeetRoleReadabilityFloors() {
        for ((name, scale) in UiTypography.allScales()) {
            assertTrue("$name ($scale) must be > 0f", scale > 0f)
            assertTrue(
                "$name ($scale) must be <= ${UiTypography.MAX_SCALE} so 36px atlas always downsamples crisply",
                scale <= UiTypography.MAX_SCALE,
            )
        }

        // Titles & banners: 0.68 - 0.84 (18.7 - 23.0 sp)
        for (s in listOf(
            UiTypography.SPLASH_TITLE,
            UiTypography.WAVE_BANNER,
            UiTypography.TITLE_HEADER,
            UiTypography.MODAL_TITLE_LARGE,
            UiTypography.SETTINGS_TITLE,
            UiTypography.ABOUT_APP_TITLE,
            UiTypography.MODAL_TITLE_COMPACT,
        )) {
            assertTrue("Title scale $s must be in 0.68..0.84", s in 0.68f..0.84f)
        }

        // Primary CTAs: 0.56 - 0.62 (15.4 - 17.0 sp)
        for (s in listOf(
            UiTypography.PRIMARY_CTA_HERO,
            UiTypography.PRIMARY_CTA_RESUME,
            UiTypography.PRIMARY_CTA,
        )) {
            assertTrue("Primary CTA scale $s must be in 0.56..0.62", s in 0.56f..0.62f)
        }

        // Settings & Menu buttons: 0.50 - 0.54 (13.7 - 14.8 sp)
        for (s in listOf(UiTypography.MENU_BUTTON, UiTypography.SETTINGS_TOGGLE_BUTTON)) {
            assertTrue("Button scale $s must be in 0.50..0.54", s in 0.50f..0.54f)
        }

        // Subtitles, trust pill, URL, hints: 0.42 - 0.46 (11.5 - 12.6 sp)
        for (s in listOf(
            UiTypography.SPLASH_SUBTITLE,
            UiTypography.SPLASH_HINT,
            UiTypography.BODY_EMPHASIS,
            UiTypography.BODY_SUBTITLE,
            UiTypography.BODY_COMPACT,
        )) {
            assertTrue("Body/subtitle scale $s must be in 0.42..0.46", s in 0.42f..0.46f)
        }

        // HUD: 0.40 - 0.54
        for (s in listOf(
            UiTypography.HUD_SCORE,
            UiTypography.HUD_PAUSE_BUTTON,
            UiTypography.HUD_META,
            UiTypography.HUD_BUFF_CHIP,
        )) {
            assertTrue("HUD scale $s must be in 0.40..0.54", s in 0.40f..0.54f)
        }
    }

    @Test
    fun rendererUsesHiResArcadeFontWithLinearFilterSubpixelPositionsAndNoUpscaling() {
        val gdxGameFile = File(repoRoot, "app/src/main/java/com/happypuppy/neonbreaker/NeonBreakerGdxGame.kt")
        assertTrue("NeonBreakerGdxGame.kt must exist", gdxGameFile.isFile)
        val source = gdxGameFile.readText()

        assertFalse(
            "NeonBreakerGdxGame must not construct default 15px BitmapFont()",
            Regex("""BitmapFont\s*\(\s*\)""").containsMatchIn(source),
        )
        assertTrue(
            "NeonBreakerGdxGame must load fonts/arcade_ui.fnt",
            source.contains("""BitmapFont(Gdx.files.internal("fonts/arcade_ui.fnt"))"""),
        )
        assertTrue(
            "NeonBreakerGdxGame must configure Linear texture filtering",
            source.contains("Texture.TextureFilter.Linear, Texture.TextureFilter.Linear"),
        )
        assertTrue(
            "NeonBreakerGdxGame must disable integer glyph snapping for smooth downsampling",
            source.contains("setUseIntegerPositions(false)"),
        )
        val invalidScaleCalls = mutableListOf<String>()
        val callStartRegex = Regex("""(?<!fun\s)\b(drawCenteredText|drawLeftText|setScale)\s*\(""")
        for (match in callStartRegex.findAll(source)) {
            val fnName = match.groupValues[1]
            var depth = 1
            var i = match.range.last + 1
            var inString = false
            val args = mutableListOf<String>()
            val current = StringBuilder()
            while (i < source.length && depth > 0) {
                val ch = source[i]
                if (inString) {
                    current.append(ch)
                    if (ch == '\\' && i + 1 < source.length) {
                        current.append(source[++i])
                    } else if (ch == '"') {
                        inString = false
                    }
                } else {
                    when (ch) {
                        '"' -> {
                            inString = true
                            current.append(ch)
                        }
                        '(' -> {
                            depth++
                            current.append(ch)
                        }
                        ')' -> {
                            depth--
                            if (depth > 0) current.append(ch)
                        }
                        ',' -> {
                            if (depth == 1) {
                                args.add(current.toString().trim())
                                current.clear()
                            } else {
                                current.append(ch)
                            }
                        }
                        else -> current.append(ch)
                    }
                }
                i++
            }
            if (current.isNotBlank()) args.add(current.toString().trim())

            val scaleArg = when (fnName) {
                "setScale" -> args.getOrNull(0)
                else -> args.getOrNull(3)
            } ?: continue

            val literal = scaleArg.removeSuffix("f").removeSuffix("F").toFloatOrNull()
            if (literal != null) {
                if (literal > UiTypography.MAX_SCALE) {
                    invalidScaleCalls.add("$fnName scale=$scaleArg (> ${UiTypography.MAX_SCALE})")
                }
            } else if (fnName != "setScale" && scaleArg != "scale" && !scaleArg.startsWith("UiTypography.")) {
                invalidScaleCalls.add("$fnName unexpected scale expression: $scaleArg")
            }
        }
        assertTrue(
            "NeonBreakerGdxGame must only pass UiTypography tokens or <= 1.00f scales: $invalidScaleCalls",
            invalidScaleCalls.isEmpty(),
        )
    }

    @Test
    fun settingsButtonsAboutTrustPillAndAllLabelsFitBoundsWithTouchTargetHeight() {
        // Every interactive control must keep >= 48 touch height (72u >= 48dp).
        for (rect in MenuUiController.allInteractiveRects()) {
            assertTrue("Touch target height ${rect.h} must be >= 48", rect.h >= 48f)
            assertTrue("Touch target height ${rect.h} must meet workspace 72u floor", rect.h >= MenuUiController.MIN_TOUCH_TARGET_WORLD)
        }

        // Settings buttons (including left toggle pip clearance)
        val soundBtn = MenuUiController.settingsSoundBtn
        val hapticsBtn = MenuUiController.settingsHapticsBtn
        val reducedBtn = MenuUiController.settingsReducedMotionBtn
        val resetBtn = MenuUiController.settingsResetScoreBtn
        val aboutBtn = MenuUiController.settingsAboutBtn
        val doneBtn = MenuUiController.settingsDoneBtn

        for ((btn, label, pipRightOffset) in listOf(
            Triple(soundBtn, "SOUND: OFF", 24f),
            Triple(soundBtn, "SOUND: ON", 24f),
            Triple(hapticsBtn, "HAPTICS: OFF", 24f),
            Triple(hapticsBtn, "HAPTICS: ON", 24f),
        )) {
            val w = textWidth(label, UiTypography.SETTINGS_TOGGLE_BUTTON)
            val textLeft = (btn.centerX + 8f) - w * 0.5f
            val textRight = (btn.centerX + 8f) + w * 0.5f
            assertTrue("'$label' left ($textLeft) must clear toggle pip (${btn.x + pipRightOffset})", textLeft >= btn.x + pipRightOffset + 10f)
            assertTrue("'$label' right ($textRight) must clear button right (${btn.right})", textRight <= btn.right - 10f)
            assertTrue("'$label' height must fit button", capHeight(UiTypography.SETTINGS_TOGGLE_BUTTON) <= btn.h - 20f)
        }

        for (label in listOf("REDUCED MOTION: ON", "REDUCED MOTION: OFF", "REDUCED MOTION: SYSTEM")) {
            val w = textWidth(label, UiTypography.MENU_BUTTON)
            val textLeft = (reducedBtn.centerX + 8f) - w * 0.5f
            val textRight = (reducedBtn.centerX + 8f) + w * 0.5f
            assertTrue("'$label' left ($textLeft) must clear toggle pip (${reducedBtn.x + 28f})", textLeft >= reducedBtn.x + 28f + 16f)
            assertTrue("'$label' right ($textRight) must clear button right (${reducedBtn.right})", textRight <= reducedBtn.right - 16f)
        }

        for ((btn, label, scale) in listOf(
            Triple(resetBtn, "RESET BEST (999999)", UiTypography.MENU_BUTTON),
            Triple(resetBtn, "NO RECORDS SAVED", UiTypography.MENU_BUTTON),
            Triple(aboutBtn, "ABOUT & LINKS", UiTypography.MENU_BUTTON),
            Triple(doneBtn, "DONE", UiTypography.PRIMARY_CTA),
            Triple(MenuUiController.titlePlayBtn, "PLAY", UiTypography.PRIMARY_CTA_HERO),
            Triple(MenuUiController.titleSettingsBtn, "SETTINGS", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.titleAboutBtn, "ABOUT", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.confirmCancelBtn, "CANCEL", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.confirmResetBtn, "RESET", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.aboutRateBtn, "RATE US", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.aboutShareBtn, "SHARE", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.aboutPrivacyBtn, "PRIVACY POLICY", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.aboutCloseBtn, "CLOSE", UiTypography.PRIMARY_CTA),
            Triple(MenuUiController.pauseResumeBtn, "RESUME", UiTypography.PRIMARY_CTA_RESUME),
            Triple(MenuUiController.pauseRestartBtn, "RESTART", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.pauseSettingsBtn, "SETTINGS", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.pauseMainMenuBtn, "MAIN MENU", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.gameOverPlayAgainBtn, "PLAY AGAIN", UiTypography.PRIMARY_CTA),
            Triple(MenuUiController.gameOverMainMenuBtn, "MAIN MENU", UiTypography.MENU_BUTTON),
            Triple(MenuUiController.pauseBtnRect, "PAUSE", UiTypography.HUD_PAUSE_BUTTON),
            Triple(MenuUiController.pauseBtnRect, "RESUME", UiTypography.HUD_PAUSE_BUTTON),
        )) {
            val w = textWidth(label, scale)
            assertTrue("'$label' ($w) must fit button width (${btn.w}) with margin", w + 24f <= btn.w)
            assertTrue("'$label' height must fit button height (${btn.h})", capHeight(scale) + 20f <= btn.h)
        }

        // About trust pill, URL, and modal text lines fit without auto-shrinking
        val pill = MenuUiController.aboutTrustPillRect
        val trustText = "Offline - Ad-free - No data collected"
        assertTrue(
            "Trust pill text must fit inside pill (${pill.w}) with generous margin at full scale",
            textWidth(trustText, UiTypography.BODY_SUBTITLE) + 32f <= pill.w,
        )
        assertTrue(
            "Trust pill text height must fit pill (${pill.h})",
            capHeight(UiTypography.BODY_SUBTITLE) + 12f <= pill.h,
        )
        assertTrue(
            "About privacy policy URL must fit inside card (${MenuUiController.aboutCardRect.w})",
            textWidth(AppBuildInfo.PRIVACY_POLICY_DISPLAY, UiTypography.BODY_COMPACT) + 32f <= MenuUiController.aboutCardRect.w,
        )

        // Title and Settings subtitles / hints fit inside their cards
        val cardInnerW = MenuUiController.titleCardRect.w - 32f
        for ((text, scale) in listOf(
            "NEON BREAKER" to UiTypography.TITLE_HEADER,
            "Break bricks & catch falling power-ups." to UiTypography.BODY_SUBTITLE,
            "+2 Multiball, TNT, Wide, Laser, Pierce & Shield." to UiTypography.BODY_COMPACT,
            "BEST: 999999  |  COMBO: x6" to UiTypography.BODY_EMPHASIS,
            "Happy Puppy Apps  |  v1.1.0" to UiTypography.BODY_COMPACT,
            "Offline arcade - no ads" to UiTypography.BODY_COMPACT,
            "Disables shake, flashes & trails" to UiTypography.BODY_SUBTITLE,
            "System reduced motion active" to UiTypography.BODY_SUBTITLE,
            "RESET HIGH SCORE?" to UiTypography.MODAL_TITLE_COMPACT,
            "Clears saved best score and combo." to UiTypography.BODY_COMPACT,
            "MIT License - Open Source" to UiTypography.BODY_SUBTITLE,
            "Back key resumes play" to UiTypography.BODY_COMPACT,
        )) {
            assertTrue("'$text' must fit inside modal card ($cardInnerW)", textWidth(text, scale) <= cardInnerW)
        }

        // Game Over badge and stats box
        assertTrue(
            "Game Over badge text must fit badge (${MenuUiController.gameOverBadgeRect.w})",
            textWidth("NEW BEST SCORE & COMBO!", UiTypography.BODY_SUBTITLE) + 24f <= MenuUiController.gameOverBadgeRect.w,
        )
        val statsInnerW = MenuUiController.gameOverStatsRect.w - 24f
        assertTrue(textWidth("SCORE 999999  |  BEST 999999", UiTypography.BODY_EMPHASIS) <= statsInnerW)
        assertTrue(textWidth("WAVE REACHED: 99", UiTypography.BODY_EMPHASIS) <= statsInnerW)
        assertTrue(textWidth("BEST COMBO: x6  (ALL-TIME x6)", UiTypography.BODY_SUBTITLE) <= statsInnerW)

        // HUD non-overlap checks
        val pauseLeft = MenuUiController.pauseBtnRect.x
        assertTrue(16f + textWidth("SCORE 999999 x6", UiTypography.HUD_SCORE) + 16f <= pauseLeft)
        assertTrue(16f + textWidth("WAVE 99", UiTypography.HUD_META) + 16f <= 126f)
        assertTrue(126f + textWidth("LIVES 9", UiTypography.HUD_META) + 16f <= 232f)
        assertTrue(232f + textWidth("BEST 999999", UiTypography.HUD_META) + 16f <= pauseLeft)
        for (buff in listOf("W 15s", "L 15s", "P 15s", "S x2")) {
            assertTrue("Buff chip '$buff' must fit inside 86u chip", textWidth(buff, UiTypography.HUD_BUFF_CHIP) + 16f <= 86f)
        }
    }

    @Test
    fun verticalTextStacksClearAdjacentControlsAcrossSettingsAboutAndModals() {
        fun assertOrderedStack(screen: String, items: List<Triple<String, Float, Float>>) {
            for (i in 0 until items.size - 1) {
                val (upperName, _, upperBottom) = items[i]
                val (lowerName, lowerTop, _) = items[i + 1]
                assertTrue(
                    "$screen: $upperName bottom ($upperBottom) must clear $lowerName top ($lowerTop) by >= 8u",
                    upperBottom - lowerTop >= 8f,
                )
            }
        }

        // Settings modal vertical stack
        assertOrderedStack(
            "Settings",
            listOf(
                Triple("cardTop", MenuUiController.settingsCardRect.top, MenuUiController.settingsCardRect.top),
                Triple("title", inkTop(790f, UiTypography.SETTINGS_TITLE), inkBottom(790f, UiTypography.SETTINGS_TITLE)),
                Triple("audioHeader", inkTop(744f, UiTypography.BODY_SUBTITLE), inkBottom(744f, UiTypography.BODY_SUBTITLE)),
                Triple("soundHaptics", MenuUiController.settingsSoundBtn.top, MenuUiController.settingsSoundBtn.y),
                Triple("a11yHeader", inkTop(622f, UiTypography.BODY_SUBTITLE), inkBottom(622f, UiTypography.BODY_SUBTITLE)),
                Triple("reducedBtn", MenuUiController.settingsReducedMotionBtn.top, MenuUiController.settingsReducedMotionBtn.y),
                Triple("reducedHint", inkTop(502f, UiTypography.BODY_SUBTITLE), inkBottom(502f, UiTypography.BODY_SUBTITLE)),
                Triple("resetBtn", MenuUiController.settingsResetScoreBtn.top, MenuUiController.settingsResetScoreBtn.y),
                Triple("aboutBtn", MenuUiController.settingsAboutBtn.top, MenuUiController.settingsAboutBtn.y),
                Triple("doneBtn", MenuUiController.settingsDoneBtn.top, MenuUiController.settingsDoneBtn.y),
                Triple("cardBot", MenuUiController.settingsCardRect.y, MenuUiController.settingsCardRect.y),
            ),
        )

        // About modal vertical stack
        assertOrderedStack(
            "About",
            listOf(
                Triple("cardTop", MenuUiController.aboutCardRect.top, MenuUiController.aboutCardRect.top),
                Triple("header", inkTop(838f, UiTypography.MODAL_TITLE_COMPACT), inkBottom(838f, UiTypography.MODAL_TITLE_COMPACT)),
                Triple("logo", 800f, 700f),
                Triple("appTitle", inkTop(666f, UiTypography.ABOUT_APP_TITLE), inkBottom(666f, UiTypography.ABOUT_APP_TITLE)),
                Triple("version", inkTop(626f, UiTypography.BODY_EMPHASIS), inkBottom(626f, UiTypography.BODY_EMPHASIS)),
                Triple("studio", inkTop(594f, UiTypography.BODY_EMPHASIS), inkBottom(594f, UiTypography.BODY_EMPHASIS)),
                Triple("trustPill", MenuUiController.aboutTrustPillRect.top, MenuUiController.aboutTrustPillRect.y),
                Triple("mit", inkTop(498f, UiTypography.BODY_SUBTITLE), inkBottom(498f, UiTypography.BODY_SUBTITLE)),
                Triple("rateShare", MenuUiController.aboutRateBtn.top, MenuUiController.aboutRateBtn.y),
                Triple("privacy", MenuUiController.aboutPrivacyBtn.top, MenuUiController.aboutPrivacyBtn.y),
                Triple("url", inkTop(264f, UiTypography.BODY_COMPACT), inkBottom(264f, UiTypography.BODY_COMPACT)),
                Triple("closeBtn", MenuUiController.aboutCloseBtn.top, MenuUiController.aboutCloseBtn.y),
                Triple("cardBot", MenuUiController.aboutCardRect.y, MenuUiController.aboutCardRect.y),
            ),
        )

        // Title modal vertical stack
        assertOrderedStack(
            "Title",
            listOf(
                Triple("cardTop", MenuUiController.titleCardRect.top, MenuUiController.titleCardRect.top),
                Triple("title", inkTop(696f, UiTypography.TITLE_HEADER), inkBottom(696f, UiTypography.TITLE_HEADER)),
                Triple("sub1", inkTop(638f, UiTypography.BODY_SUBTITLE), inkBottom(638f, UiTypography.BODY_SUBTITLE)),
                Triple("sub2", inkTop(602f, UiTypography.BODY_COMPACT), inkBottom(602f, UiTypography.BODY_COMPACT)),
                Triple("best", inkTop(562f, UiTypography.BODY_EMPHASIS), inkBottom(562f, UiTypography.BODY_EMPHASIS)),
                Triple("playBtn", MenuUiController.titlePlayBtn.top, MenuUiController.titlePlayBtn.y),
                Triple("secBtns", MenuUiController.titleSettingsBtn.top, MenuUiController.titleSettingsBtn.y),
                Triple("footer", inkTop(290f, UiTypography.BODY_COMPACT), inkBottom(290f, UiTypography.BODY_COMPACT)),
                Triple("offline", inkTop(256f, UiTypography.BODY_COMPACT), inkBottom(256f, UiTypography.BODY_COMPACT)),
                Triple("cardBot", MenuUiController.titleCardRect.y, MenuUiController.titleCardRect.y),
            ),
        )

        // Pause modal vertical stack
        assertOrderedStack(
            "Pause",
            listOf(
                Triple("cardTop", MenuUiController.pauseCardRect.top, MenuUiController.pauseCardRect.top),
                Triple("title", inkTop(632f, UiTypography.MODAL_TITLE_LARGE), inkBottom(632f, UiTypography.MODAL_TITLE_LARGE)),
                Triple("stats", inkTop(582f, UiTypography.BODY_EMPHASIS), inkBottom(582f, UiTypography.BODY_EMPHASIS)),
                Triple("resumeBtn", MenuUiController.pauseResumeBtn.top, MenuUiController.pauseResumeBtn.y),
                Triple("midBtns", MenuUiController.pauseRestartBtn.top, MenuUiController.pauseRestartBtn.y),
                Triple("menuBtn", MenuUiController.pauseMainMenuBtn.top, MenuUiController.pauseMainMenuBtn.y),
                Triple("hint", inkTop(236f, UiTypography.BODY_COMPACT), inkBottom(236f, UiTypography.BODY_COMPACT)),
                Triple("cardBot", MenuUiController.pauseCardRect.y, MenuUiController.pauseCardRect.y),
            ),
        )

        // Game Over stats stack
        assertOrderedStack(
            "GameOverStats",
            listOf(
                Triple("boxTop", MenuUiController.gameOverStatsRect.top, MenuUiController.gameOverStatsRect.top),
                Triple("score", inkTop(568f, UiTypography.BODY_EMPHASIS), inkBottom(568f, UiTypography.BODY_EMPHASIS)),
                Triple("wave", inkTop(528f, UiTypography.BODY_EMPHASIS), inkBottom(528f, UiTypography.BODY_EMPHASIS)),
                Triple("combo", inkTop(488f, UiTypography.BODY_SUBTITLE), inkBottom(488f, UiTypography.BODY_SUBTITLE)),
                Triple("boxBot", MenuUiController.gameOverStatsRect.y, MenuUiController.gameOverStatsRect.y),
            ),
        )
    }
}
