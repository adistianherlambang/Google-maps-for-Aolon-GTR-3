package com.aolon.gtr3maps.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.aolon.gtr3maps.AolonMapsApp
import com.aolon.gtr3maps.data.BridgeRepository
import com.aolon.gtr3maps.maps.MapsNavigationParser
import com.aolon.gtr3maps.maps.ParsedNavigation
import com.aolon.gtr3maps.maps.RawMapsNotification

class MapsNotificationListenerService : NotificationListenerService() {

    private val repository: BridgeRepository
        get() = (application as AolonMapsApp).repository

    override fun onListenerConnected() {
        super.onListenerConnected()
        repository.registerActiveNavProvider { findCurrentActiveMapsNav() }
        val active = findCurrentActiveMapsNav()
        if (active != null) {
            repository.onMapsNavigationUpdate(active)
        }
    }

    override fun onListenerDisconnected() {
        repository.registerActiveNavProvider(null)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBar = sbn ?: return
        if (statusBar.packageName != GOOGLE_MAPS_PACKAGE) return
        val parsed = parseStatusBarNotification(statusBar) ?: return
        repository.onMapsNavigationUpdate(parsed)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val statusBar = sbn ?: return
        if (statusBar.packageName != GOOGLE_MAPS_PACKAGE) return
        val notification = statusBar.notification
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        // Avoid clearing active navigation if another Google Maps nav notification remains posted.
        if (findCurrentActiveMapsNav() == null) {
            repository.onMapsNavigationRemoved()
        }
    }

    private fun findCurrentActiveMapsNav(): ParsedNavigation? {
        val active = runCatching { activeNotifications }.getOrNull() ?: return null
        for (item in active) {
            if (item.packageName == GOOGLE_MAPS_PACKAGE) {
                val parsed = parseStatusBarNotification(item)
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private fun parseStatusBarNotification(sbn: StatusBarNotification): ParsedNavigation? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras
        val raw = RawMapsNotification(
            packageName = sbn.packageName,
            category = notification.category,
            isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0,
            title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        )
        return MapsNavigationParser.parse(raw)
    }

    companion object {
        private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
    }
}
