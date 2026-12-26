package com.happypuppy.neonbreaker

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import kotlin.math.max

/**
 * Android entry point for Neon Breaker.
 *
 * System bars & `useImmersiveMode` decision:
 * We intentionally keep `useImmersiveMode = true` combined with explicit Android 11+
 * `WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`, `setDecorFitsSystemWindows(false)`,
 * and `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` (API 30+) / `SHORT_EDGES` (API 28-29).
 * Rationale: Fast-paced portrait arcade play benefits from uninterrupted full-screen immersion
 * while keeping transient system bars one swipe away. Rather than relying on immersive mode alone,
 * we observe live `WindowInsets` (`displayCutout`, `mandatorySystemGestures`, `navigationBars`)
 * and pass pixel safe insets into `NeonBreakerGdxGame` so the HUD, Pause button, and bottom
 * paddle drag band always clear camera cutouts and gesture bars while the starfield and modal
 * scrims extend seamlessly edge-to-edge across the entire physical display.
 */
class AndroidLauncher : AndroidApplication() {
    @Volatile
    private var firstFrameRendered: Boolean = false
    private lateinit var game: NeonBreakerGdxGame
    private var backInvokedCallback: Any? = null
    private val reducedMotionCache = ReducedMotionCache(::readSystemReducedMotion)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val splashStartMs = SystemClock.uptimeMillis()
        splashScreen.setKeepOnScreenCondition {
            StartupSplashController.shouldHoldSystemSplash(
                firstFrameRendered = firstFrameRendered,
                elapsedMs = SystemClock.uptimeMillis() - splashStartMs,
            )
        }
        super.onCreate(savedInstanceState)
        configureEdgeToEdgeSystemBars()
        val config = AndroidApplicationConfiguration().apply {
            useAccelerometer = false
            useCompass = false
            // See class KDoc for the useImmersiveMode decision.
            useImmersiveMode = true
        }
        val debugWave = if (BuildConfig.DEBUG) intent?.getIntExtra("debug_wave", 0) ?: 0 else 0
        val debugBuffs = if (BuildConfig.DEBUG) intent?.getStringExtra("debug_buffs").orEmpty() else ""
        game = NeonBreakerGdxGame(
            buildInfo = readAppBuildInfo(),
            onRateApp = ::openPlayStore,
            onShareApp = ::shareApp,
            onPrivacyPolicy = ::openPrivacyPolicy,
            onFirstFrameRendered = { firstFrameRendered = true },
            onUpdateGestureExclusion = ::applySystemGestureExclusion,
            debugPreviewWave = debugWave,
            debugPreviewBuffs = debugBuffs,
        )
        initialize(game, config)
        installWindowInsetsObserver()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback {
                game.onSystemBackInvoked()
            }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback,
            )
            backInvokedCallback = callback
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backInvokedCallback as? OnBackInvokedCallback)?.let { callback ->
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
            }
            backInvokedCallback = null
        }
        super.onDestroy()
    }

    override fun onResume() {
        reducedMotionCache.refresh()
        super.onResume()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            reducedMotionCache.refresh()
            configureEdgeToEdgeSystemBars()
            window.decorView.requestApplyInsets()
        }
    }

    private fun installWindowInsetsObserver() {
        val decorView = window.decorView
        decorView.setOnApplyWindowInsetsListener { view, insets ->
            game.updateSafeInsets(extractSafeInsets(insets))
            view.onApplyWindowInsets(insets)
        }
        decorView.rootWindowInsets?.let { existing ->
            game.updateSafeInsets(extractSafeInsets(existing))
        }
        decorView.requestApplyInsets()
    }

    private fun extractSafeInsets(insets: WindowInsets): SafeInsetsPx {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cutout = insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout())
            val nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
            val mandatoryGestures = insets.getInsetsIgnoringVisibility(
                WindowInsets.Type.mandatorySystemGestures(),
            )
            SafeInsetsPx(
                left = max(cutout.left, nav.left),
                top = cutout.top,
                right = max(cutout.right, nav.right),
                bottom = max(cutout.bottom, max(nav.bottom, mandatoryGestures.bottom)),
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cutout = insets.displayCutout
            @Suppress("DEPRECATION")
            val legacyBottom = insets.stableInsetBottom
            SafeInsetsPx(
                left = cutout?.safeInsetLeft ?: 0,
                top = cutout?.safeInsetTop ?: 0,
                right = cutout?.safeInsetRight ?: 0,
                bottom = max(cutout?.safeInsetBottom ?: 0, legacyBottom),
            )
        } else {
            @Suppress("DEPRECATION")
            SafeInsetsPx(
                left = 0,
                top = 0,
                right = 0,
                bottom = insets.stableInsetBottom,
            )
        }
    }

    private fun applySystemGestureExclusion(rects: List<PixelRect>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val androidRects = if (rects.isEmpty()) {
            emptyList()
        } else {
            rects.map { Rect(it.left, it.top, it.right, it.bottom) }
        }
        runOnUiThread {
            window.decorView.systemGestureExclusionRects = androidRects
        }
    }

    private fun readAppBuildInfo(): AppBuildInfo {
        val appName = getString(R.string.app_name)
        val pkgName = packageName
        var versionName = AppBuildInfo.DEFAULT_VERSION_NAME
        var versionCode = AppBuildInfo.DEFAULT_VERSION_CODE
        try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(pkgName, 0)
            }
            versionName = packageInfo.versionName?.takeIf { it.isNotBlank() }
                ?: AppBuildInfo.DEFAULT_VERSION_NAME
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        } catch (_: Exception) {
            // Keep default metadata if package info cannot be resolved.
        }
        val reducedMotion = reducedMotionCache.refresh()
        return AppBuildInfo(
            appName = appName,
            packageName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            systemReducedMotion = reducedMotion,
            systemReducedMotionProvider = reducedMotionCache::get,
        )
    }

    private fun openPlayStore() {
        runOnUiThread {
            val marketIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse(AppBuildInfo.playStoreMarketUri(packageName)),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(marketIntent)
            } catch (_: ActivityNotFoundException) {
                openWebUrl(AppBuildInfo.playStoreWebUrl(packageName))
            } catch (_: SecurityException) {
                openWebUrl(AppBuildInfo.playStoreWebUrl(packageName))
            }
        }
    }

    private fun shareApp() {
        runOnUiThread {
            val appName = getString(R.string.app_name)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, appName)
                putExtra(
                    Intent.EXTRA_TEXT,
                    getString(R.string.share_text, appName, AppBuildInfo.playStoreWebUrl(packageName)),
                )
            }
            val chooser = Intent.createChooser(sendIntent, getString(R.string.share_chooser_title))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(chooser)
            } catch (_: ActivityNotFoundException) {
                // No share target installed; fail safely without crashing.
            } catch (_: SecurityException) {
                // Share intent blocked; fail safely without crashing.
            }
        }
    }

    private fun openPrivacyPolicy() {
        runOnUiThread {
            openWebUrl(AppBuildInfo.PRIVACY_POLICY_URL)
        }
    }

    private fun openWebUrl(url: String) {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(webIntent)
        } catch (_: ActivityNotFoundException) {
            // No browser installed; fail safely without crashing.
        } catch (_: SecurityException) {
            // Browser launch blocked; fail safely without crashing.
        }
    }

    private fun configureEdgeToEdgeSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            window.attributes = attrs
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.setDecorFitsSystemWindows(false)
            }
            window.insetsController?.apply {
                setSystemBarsAppearance(
                    0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                )
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = attrs
            }
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                )
        }
    }

    private fun readSystemReducedMotion(): Boolean {
        val animScale = try {
            Settings.Global.getFloat(
                contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f,
            )
        } catch (_: Exception) {
            1.0f
        }
        return animScale == 0f
    }
}
