package io.github.coki83.carservice.tracking

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import io.github.coki83.carservice.data.Store

/**
 * Knows whether Blitzer.de is running. Two signals:
 *  - [AppWatcher] (accessibility) reports which app is on screen;
 *  - [BlitzerNotifications] (notification access) sees Blitzer.de's "running" notification, which
 *    Android makes it show while it works in the background, and which goes away when you exit it.
 * With notification access a Blitzer.de trip runs until Blitzer.de is exited, however long you park.
 */
object BlitzerWatch {
    /** Package of the app last seen on screen. */
    @Volatile var foregroundPkg: String? = null

    fun isBlitzer(pkg: String?) = pkg != null && (pkg == "de.blitzer" || pkg.startsWith("de.blitzer."))

    /** True when we can see Blitzer.de's notifications, so we can tell when it is closed. */
    fun canTellWhenClosed(): Boolean = BlitzerNotifications.instance != null

    fun onScreen(): Boolean = isBlitzer(foregroundPkg)

    /** Blitzer.de on screen, or its notification showing. */
    fun running(): Boolean = onScreen() || BlitzerNotifications.blitzerShowing()

    fun notificationAccess(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
}

/** Notification access, used only to see whether Blitzer.de has a notification up. Reads nothing else. */
class BlitzerNotifications : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        // Blitzer.de may already be running (e.g. it started itself in the car).
        if (blitzerShowing()) startTrip()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && BlitzerWatch.isBlitzer(sbn.packageName) && sbn.isOngoing) startTrip()
    }

    private fun startTrip() {
        if (Store.get(this).state.value.settings.blitzerStart) AutoStart.start(this, AutoReason.BLITZER)
    }

    companion object {
        @Volatile var instance: BlitzerNotifications? = null
            private set

        fun blitzerShowing(): Boolean = runCatching {
            instance?.activeNotifications?.any { BlitzerWatch.isBlitzer(it.packageName) && it.isOngoing } == true
        }.getOrDefault(false)
    }
}
