package app.smallthings.airbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.net.Uri

internal fun Context.createSessionChannel(notifications: NotificationManager) {
    notifications.createNotificationChannel(
        NotificationChannel(BridgeService.CHANNEL_ID, "${getString(R.string.app_name)} sessions", NotificationManager.IMPORTANCE_LOW),
    )
}

internal fun Context.sessionNotification(
    detail: String,
    systemMediaPublication: SystemMediaPublication,
    decorate: (Notification.Builder, PendingIntent) -> Unit,
): MediaNotification<Notification> {
    val open = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val (builder, complete) = systemMediaPublication.notificationBuilder(
        base = {
            Notification.Builder(this, BridgeService.CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(detail)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
        },
        decorate = { decorate(it, open) },
    )
    return MediaNotification(builder.build(), complete)
}

internal fun renderMediaControls(
    context: Context,
    builder: Notification.Builder,
    value: RemoteMediaPlayer,
    subtitle: String,
    media: MediaSession,
    actionScope: String,
) {
    builder.setContentTitle(value.title ?: value.label).setContentText(subtitle).setLargeIcon(value.artwork)
    val style = Notification.MediaStyle().setMediaSession(media.sessionToken)
    val buttons = listOf(
        Triple(RemoteMediaCommand.PREVIOUS, android.R.drawable.ic_media_previous, "Previous"),
        if (value.playing) Triple(RemoteMediaCommand.PAUSE, android.R.drawable.ic_media_pause, "Pause")
        else Triple(RemoteMediaCommand.PLAY, android.R.drawable.ic_media_play, "Play"),
        Triple(RemoteMediaCommand.NEXT, android.R.drawable.ic_media_next, "Next"),
    ).filter { value.showsControl(it.first) }
    buttons.forEach { (command, icon, name) ->
        val intent = Intent(context, BridgeService::class.java).setAction(BridgeMediaSession.ACTION_CONTROL)
            .setData(Uri.Builder().scheme("vow-control").authority(actionScope).appendPath(command.name).build())
        val pending = PendingIntent.getService(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        builder.addAction(Notification.Action.Builder(Icon.createWithResource(context, icon), name, pending).build())
    }
    builder.setStyle(style.setShowActionsInCompactView(*buttons.indices.toList().toIntArray()))
}
