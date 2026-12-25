package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM verification of Neon Breaker's icon-over-text control registry, 72u touch targets,
 * symmetric modal close-button clearance, and pure-Kotlin isolation.
 */
class UiIconControlsTest {

    @Test
    fun registryHasUniqueIdsDescriptionsAndValidTouchFloors() {
        val ids = HashSet<String>()
        for (spec in NeonUiControls.ALL) {
            assertTrue("Duplicate control id '${spec.id}'", ids.add(spec.id))
            assertTrue("Empty contentDescription on '${spec.id}'", spec.contentDescription.isNotBlank())
            assertTrue(
                "Control '${spec.id}' minSize ${spec.minSize} must be >= ${NeonUiControls.MIN_TOUCH_TARGET}",
                spec.minSize >= NeonUiControls.MIN_TOUCH_TARGET,
            )
        }
        assertEquals(ControlPresentationTier.ICON_ONLY, NeonUiControls.HUD_PAUSE.tier)
        assertEquals(ControlPresentationTier.ICON_ONLY, NeonUiControls.SETTINGS_CLOSE.tier)
        assertEquals(ControlPresentationTier.ICON_ONLY, NeonUiControls.ABOUT_CLOSE.tier)
        assertEquals(ControlPresentationTier.ICON_AND_LABEL, NeonUiControls.SETTINGS_SOUND.tier)
        assertEquals(ControlPresentationTier.ICON_AND_LABEL, NeonUiControls.SETTINGS_HAPTICS.tier)
    }

    @Test
    fun iconButtonsMeetTouchFloorsAndSymmetricCloseClearance() {
        assertTrue(MenuUiController.pauseBtnRect.w >= 72f && MenuUiController.pauseBtnRect.h >= 72f)
        val settingsX = MenuUiController.settingsCloseXBtn
        assertTrue(settingsX.w >= 72f && settingsX.h >= 72f)
        assertTrue(settingsX.right <= MenuUiController.settingsCardRect.right - 6f)
        assertTrue(settingsX.y >= MenuUiController.settingsSoundBtn.top + 14f)
        assertTrue("Settings title clears closeX", MenuUiController.settingsCardRect.centerX + 70f <= settingsX.x - 16f)

        val aboutX = MenuUiController.aboutCloseXBtn
        assertTrue(aboutX.w >= 72f && aboutX.h >= 72f)
        assertTrue(aboutX.right <= MenuUiController.aboutCardRect.right - 6f)
        assertFalse("About closeX must not overlap logo", overlaps(aboutX, RectF(210f, 700f, 120f, 100f)))
    }

    @Test
    fun modalCloseXButtonsCloseSettingsAndAbout() {
        val controller = MenuUiController()
        controller.handleTap(GameState.READY, MenuUiController.titleSettingsBtn.centerX, MenuUiController.titleSettingsBtn.centerY, 0)
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)
        controller.handleTap(GameState.READY, MenuUiController.settingsCloseXBtn.centerX, MenuUiController.settingsCloseXBtn.centerY, 0)
        assertEquals(OverlayScreen.NONE, controller.overlay)

        controller.handleTap(GameState.READY, MenuUiController.titleAboutBtn.centerX, MenuUiController.titleAboutBtn.centerY, 0)
        assertEquals(OverlayScreen.ABOUT, controller.overlay)
        controller.handleTap(GameState.READY, MenuUiController.aboutCloseXBtn.centerX, MenuUiController.aboutCloseXBtn.centerY, 0)
        assertEquals(OverlayScreen.NONE, controller.overlay)
    }

    private fun overlaps(a: RectF, b: RectF): Boolean =
        a.x < b.right - 0.01f && a.right > b.x + 0.01f &&
            a.y < b.top - 0.01f && a.top > b.y + 0.01f
}
