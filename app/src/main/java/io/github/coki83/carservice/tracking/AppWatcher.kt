package io.github.coki83.carservice.tracking

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import io.github.coki83.carservice.data.Store

/**
 * Notices when Blitzer.de comes to the screen and starts a trip. Android has no broadcast for
 * "another app was opened"; an accessibility service that only listens for window changes is the
 * one way to get told right away without polling. It reads nothing but the package name.
 */
class AppWatcher : AccessibilityService() {

    private var lastStart = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // The notification shade and keyboards also fire window events; they don't mean another app opened.
        if (pkg != "com.android.systemui" && !pkg.contains("inputmethod", ignoreCase = true)) BlitzerWatch.foregroundPkg = pkg
        if (!isBlitzer(pkg)) return
        if (!Store.get(this).state.value.settings.blitzerStart) return
        val now = System.currentTimeMillis()
        if (now - lastStart < 60_000) return // Blitzer.de fires many window events; once a minute is plenty.
        lastStart = now
        AutoStart.start(this, AutoReason.BLITZER)
    }

    override fun onInterrupt() {}

    companion object {
        /** Blitzer.de (de.blitzer) and its PRO/Plus variants. */
        fun isBlitzer(pkg: String) = BlitzerWatch.isBlitzer(pkg)

        /** True when the user has switched this service on in Android's accessibility settings. */
        fun enabled(context: Context): Boolean {
            val me = ComponentName(context, AppWatcher::class.java).flattenToString()
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
