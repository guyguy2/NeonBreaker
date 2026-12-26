package com.happypuppy.neonbreaker

/**
 * Pure-Kotlin build metadata and store/policy URL builders (zero Android or libGDX imports).
 */
data class AppBuildInfo(
    val appName: String = DEFAULT_APP_NAME,
    val packageName: String = DEFAULT_PACKAGE_NAME,
    val versionName: String = DEFAULT_VERSION_NAME,
    val versionCode: Long = DEFAULT_VERSION_CODE,
    val systemReducedMotion: Boolean = false,
    val systemReducedMotionProvider: () -> Boolean = { systemReducedMotion },
) {
    val formattedVersion: String
        get() = "Version $versionName ($versionCode)"

    val shortVersion: String
        get() = "v$versionName"

    companion object {
        const val DEFAULT_APP_NAME = "Neon Breaker"
        const val DEFAULT_PACKAGE_NAME = "com.happypuppy.neonbreaker"
        const val DEFAULT_VERSION_NAME = "1.0.0"
        const val DEFAULT_VERSION_CODE = 1L
        const val PRIVACY_POLICY_URL = "https://guyguy2.github.io/NeonBreaker/privacy.html"
        const val PRIVACY_POLICY_DISPLAY = "guyguy2.github.io/NeonBreaker/privacy.html"

        fun playStoreMarketUri(packageName: String = DEFAULT_PACKAGE_NAME): String =
            "market://details?id=$packageName"

        fun playStoreWebUrl(packageName: String = DEFAULT_PACKAGE_NAME): String =
            "https://play.google.com/store/apps/details?id=$packageName"

        fun shareMessage(
            appName: String = DEFAULT_APP_NAME,
            packageName: String = DEFAULT_PACKAGE_NAME,
        ): String = "Play $appName - offline neon brick breaker: ${playStoreWebUrl(packageName)}"
    }
}

/**
 * Thread-safe cache for system reduced-motion state so the GL render thread never performs
 * synchronous Settings.Global IPC per frame. Refresh on Activity create/resume/focus gain.
 */
class ReducedMotionCache(
    private val reader: () -> Boolean,
) {
    @Volatile
    private var cached: Boolean = false

    fun refresh(): Boolean {
        val fresh = reader()
        cached = fresh
        return fresh
    }

    fun get(): Boolean = cached
}
