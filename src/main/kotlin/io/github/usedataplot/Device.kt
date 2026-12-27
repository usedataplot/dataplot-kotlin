package io.github.usedataplot

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Display
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val BYTES_PER_GB = 1_073_741_824.0

/** The usual line between a phone and a tablet, on the short side. */
private const val TABLET_WIDTH_DP = 600

/**
 * What an Android device can tell without asking for permission. Only read once the policy is known
 * and the person has agreed if they have to, and then only kept as far as the policy allows.
 */
internal fun deviceFacts(context: Context): Map<String, Any?> {
    val configuration = context.resources.configuration
    val night = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    val memory = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
    // About the app and not the person, so no policy has to allow it.
    val app = context.packageManager.getPackageInfo(context.packageName, 0)
    val facts =
        mapOf(
            "device_type" to deviceType(context),
            "device_brand" to Build.BRAND,
            "device_model" to Build.MODEL,
            "os_name" to "Android",
            "os_version" to Build.VERSION.RELEASE,
            "language" to Locale.getDefault().toLanguageTag(),
            "timezone" to TimeZone.getDefault().id,
            "cpu_cores" to Runtime.getRuntime().availableProcessors(),
            "memory_gb" to (memory.totalMem / BYTES_PER_GB).roundToLong(),
            "color_scheme" to if (night == Configuration.UI_MODE_NIGHT_YES) "dark" else "light",
            "touch" to context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN),
            "app_version" to app.versionName,
            "app_build" to versionCode(app).toString(),
        )
    return Json.copy(facts + screenFacts(context)).filterValues { it != null }
}

private fun deviceType(context: Context): String {
    val configuration = context.resources.configuration
    val mode = context.getSystemService(UiModeManager::class.java)?.currentModeType
    return when {
        mode == Configuration.UI_MODE_TYPE_TELEVISION -> "tv"
        mode == Configuration.UI_MODE_TYPE_WATCH -> "watch"
        mode == Configuration.UI_MODE_TYPE_VR_HEADSET -> "headset"
        mode == Configuration.UI_MODE_TYPE_DESK -> "desktop"
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PC) -> "desktop"
        configuration.smallestScreenWidthDp >= TABLET_WIDTH_DP -> "tablet"
        else -> "phone"
    }
}

/** The whole screen, in the points layouts use. */
private fun screenFacts(context: Context): Map<String, Any?> {
    val display =
        context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return emptyMap()
    val metrics = DisplayMetrics()
    // Its replacement needs a window, which an app may not have yet.
    @Suppress("DEPRECATION") display.getRealMetrics(metrics)
    return mapOf(
        "screen_width" to (metrics.widthPixels / metrics.density).roundToInt(),
        "screen_height" to (metrics.heightPixels / metrics.density).roundToInt(),
        "pixel_ratio" to metrics.density,
    )
}

private fun versionCode(app: android.content.pm.PackageInfo): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) app.longVersionCode
    else @Suppress("DEPRECATION") app.versionCode.toLong()

/** Says when the last screen of the app is left, as the system may stop it at any moment after. */
internal fun watchApp(context: Context, onLeave: () -> Unit, onReturn: () -> Unit) {
    val app = context as? Application ?: return
    app.registerActivityLifecycleCallbacks(
        object : Application.ActivityLifecycleCallbacks {
            private var visible = 0

            override fun onActivityStarted(activity: Activity) {
                if (visible == 0) onReturn()
                visible += 1
            }

            override fun onActivityStopped(activity: Activity) {
                // Below zero if the client was made while a screen was open already.
                visible = maxOf(0, visible - 1)
                if (visible == 0) onLeave()
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit

            override fun onActivityResumed(activity: Activity) = Unit

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) = Unit
        },
    )
}
