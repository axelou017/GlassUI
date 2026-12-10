package com.glassui.app

import android.app.Notification
import android.content.ComponentName
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class NotifListener : NotificationListenerService() {
    private val lastAlert = HashMap<String, Long>()
    private var msm: MediaSessionManager? = null
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pickMedia(list) }

    override fun onListenerConnected() {
        Hub.listener = this
        refresh()
        val cn = ComponentName(this, NotifListener::class.java)
        try {
            msm = getSystemService(MediaSessionManager::class.java)
            msm?.addOnActiveSessionsChangedListener(sessionsListener, cn, mainHandler)
            pickMedia(msm?.getActiveSessions(cn))
        } catch (_: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        if (Hub.listener === this) Hub.listener = null
        try {
            msm?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
    }

    private fun pickMedia(list: List<MediaController>?) {
        val l = list ?: emptyList()
        val playing = l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        Hub.setMedia(playing ?: l.firstOrNull())
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        refresh()
        try {
            pickMedia(msm?.getActiveSessions(ComponentName(this, NotifListener::class.java)))
        } catch (_: Exception) {
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        refresh()
    }

    /** Do Not Disturb on / off (used by "flip to silence"). */
    fun setSilent(on: Boolean) {
        try {
            requestInterruptionFilter(if (on) INTERRUPTION_FILTER_PRIORITY else INTERRUPTION_FILTER_ALL)
        } catch (_: Exception) {
        }
    }

    fun refresh() {
        val all = try {
            activeNotifications?.toList() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        val groupsWithChildren = all.filter { !Hub.isSummary(it) && it.notification.group != null }
            .map { it.packageName + "|" + it.notification.group }.toSet()
        val visible = all.filter { sbn ->
            if (sbn.packageName == packageName) return@filter false
            if (Hub.isMedia(sbn)) return@filter false
            if (Hub.isSummary(sbn) && groupsWithChildren.contains(sbn.packageName + "|" + sbn.notification.group)) return@filter false
            if (sbn.isOngoing && (sbn.packageName == "android" || sbn.packageName == "com.android.systemui")) return@filter false
            val e = sbn.notification.extras
            !(e.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank() && e.getCharSequence(Notification.EXTRA_TEXT).isNullOrBlank())
        }.sortedByDescending { it.postTime }
        Hub.setNotifications(visible)
    }
}
