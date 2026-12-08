package com.jake.duolauncher

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Packages (per Android profile) that currently have a badge-worthy notification. */
internal object NotificationDots {
    private val mutableActive = MutableStateFlow<Set<String>>(emptySet())
    private val mutableConnected = MutableStateFlow(false)
    val active: StateFlow<Set<String>> = mutableActive.asStateFlow()
    val connected: StateFlow<Boolean> = mutableConnected.asStateFlow()

    fun key(packageName: String, user: UserHandle) = "$packageName|${user.hashCode()}"

    internal fun publish(keys: Set<String>) { mutableActive.value = keys }
    internal fun setConnected(value: Boolean) {
        mutableConnected.value = value
        if (!value) mutableActive.value = emptySet()
    }

    fun component(context: Context) = ComponentName(context, NotificationDotService::class.java)

    fun isGranted(context: Context): Boolean = runCatching {
        context.getSystemService(android.app.NotificationManager::class.java)
            .isNotificationListenerAccessGranted(component(context))
    }.getOrDefault(false)

    /** Opens Android's notification-access page, scoped to Duo where the platform allows it. */
    fun openSettings(context: Context) {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val general = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(detail) }.recoverCatching { context.startActivity(general) }
    }
}

class NotificationDotService : NotificationListenerService() {
    override fun onListenerConnected() {
        NotificationDots.setConnected(true)
        publish()
    }

    override fun onListenerDisconnected() {
        NotificationDots.setConnected(false)
        runCatching { NotificationListenerService.requestRebind(NotificationDots.component(this)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()
    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) = publish()
    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?) = publish()
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = publish()

    private fun publish() {
        val notifications = runCatching { activeNotifications }.getOrNull() ?: return
        val ranking = runCatching { currentRanking }.getOrNull()
        val scratch = Ranking()
        val keys = notifications.filter { sbn ->
            val flags = sbn.notification.flags
            val ongoing = sbn.isOngoing || flags and Notification.FLAG_FOREGROUND_SERVICE != 0
            val badgeAllowed = ranking == null || !ranking.getRanking(sbn.key, scratch) || scratch.canShowBadge()
            !ongoing && badgeAllowed
        }.mapTo(mutableSetOf()) { NotificationDots.key(it.packageName, it.user) }
        NotificationDots.publish(keys)
    }
}

@Composable
internal fun BoxScope.NotificationDot(app: AppEntry, iconSize: Float) {
    val active by NotificationDots.active.collectAsState()
    if (NotificationDots.key(app.packageName, app.user) in active) Dot(iconSize, "dot-${app.id}")
}

@Composable
internal fun BoxScope.FolderNotificationDot(folder: FolderEntry, apps: Map<String, AppEntry>, iconSize: Float) {
    val active by NotificationDots.active.collectAsState()
    val any = folder.appIds.any { id -> apps[id]?.let { NotificationDots.key(it.packageName, it.user) in active } == true }
    if (any) Dot(iconSize, "dot-${folder.id}")
}

@Composable
private fun BoxScope.Dot(iconSize: Float, tag: String) {
    val diameter = (iconSize * .22f).coerceIn(9f, 16f)
    Box(Modifier.align(Alignment.Center)
        .offset(x = (iconSize * .36f).dp, y = (-iconSize * .36f).dp)
        .size(diameter.dp)
        .background(Color(0xFFE5484D), CircleShape)
        .border(1.5.dp, Color.White, CircleShape)
        .testTag(tag))
}
