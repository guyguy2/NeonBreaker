package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBuildInfoTest {
    @Test
    fun defaultsMatchExpectedAppMetadata() {
        val info = AppBuildInfo()
        assertEquals(AppBuildInfo.DEFAULT_APP_NAME, info.appName)
        assertEquals(AppBuildInfo.DEFAULT_PACKAGE_NAME, info.packageName)
        assertEquals(AppBuildInfo.DEFAULT_VERSION_NAME, info.versionName)
        assertEquals(AppBuildInfo.DEFAULT_VERSION_CODE, info.versionCode)
        assertFalse(info.systemReducedMotion)
        assertFalse(info.systemReducedMotionProvider())
        assertEquals("Version 1.0.0 (1)", info.formattedVersion)
        assertEquals("v1.0.0", info.shortVersion)
    }

    @Test
    fun customVersionFormattingAndReducedMotionProvider() {
        var reduced = false
        val info = AppBuildInfo(
            appName = "Neon Breaker",
            packageName = "com.happypuppy.neonbreaker",
            versionName = "2.4.1",
            versionCode = 42L,
            systemReducedMotion = false,
            systemReducedMotionProvider = { reduced },
        )
        assertEquals("Version 2.4.1 (42)", info.formattedVersion)
        assertEquals("v2.4.1", info.shortVersion)
        assertFalse(info.systemReducedMotionProvider())
        reduced = true
        assertTrue(info.systemReducedMotionProvider())
    }

    @Test
    fun storeAndPrivacyUrlsAreWellFormed() {
        assertEquals(
            "market://details?id=com.happypuppy.neonbreaker",
            AppBuildInfo.playStoreMarketUri(),
        )
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.happypuppy.neonbreaker",
            AppBuildInfo.playStoreWebUrl(),
        )
        assertEquals(
            "market://details?id=com.example.custom",
            AppBuildInfo.playStoreMarketUri("com.example.custom"),
        )
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.example.custom",
            AppBuildInfo.playStoreWebUrl("com.example.custom"),
        )
        assertEquals(
            "https://guyguy2.github.io/NeonBreaker/privacy.html",
            AppBuildInfo.PRIVACY_POLICY_URL,
        )
        assertEquals(
            "guyguy2.github.io/NeonBreaker/privacy.html",
            AppBuildInfo.PRIVACY_POLICY_DISPLAY,
        )
        assertTrue(AppBuildInfo.PRIVACY_POLICY_URL.endsWith(AppBuildInfo.PRIVACY_POLICY_DISPLAY))
    }

    @Test
    fun shareMessageIncludesAppNameAndPlayWebUrl() {
        val msg = AppBuildInfo.shareMessage()
        assertTrue(msg.contains(AppBuildInfo.DEFAULT_APP_NAME))
        assertTrue(msg.contains(AppBuildInfo.playStoreWebUrl()))
        assertFalse("Share message must not contain em dash", msg.contains('\u2014'))

        val custom = AppBuildInfo.shareMessage("Custom Game", "com.example.game")
        assertTrue(custom.contains("Custom Game"))
        assertTrue(custom.contains("https://play.google.com/store/apps/details?id=com.example.game"))
    }

    @Test
    fun reducedMotionCacheUpdatesOnRefreshWithoutRequeryingPerRead() {
        var readerCalls = 0
        var systemSetting = false
        val cache = ReducedMotionCache {
            readerCalls++
            systemSetting
        }

        // Initial refresh reads once
        assertFalse(cache.refresh())
        assertEquals(1, readerCalls)

        // Repeated per-frame reads use cached value without invoking reader
        systemSetting = true
        repeat(10) {
            assertFalse(cache.get())
        }
        assertEquals(1, readerCalls)

        // Lifecycle refresh updates cached value
        assertTrue(cache.refresh())
        assertEquals(2, readerCalls)
        repeat(5) {
            assertTrue(cache.get())
        }
        assertEquals(2, readerCalls)
    }
}
