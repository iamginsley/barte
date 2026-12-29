package com.iamginsley.barte.core.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.iamginsley.barte.R
import com.iamginsley.barte.app.BarteApplication
import com.iamginsley.barte.app.MainActivity
import com.iamginsley.barte.core.model.BarteLink
import kotlinx.coroutines.launch

/** A push as the `notify` function sends it: ready-made texts in this phone's language. */
data class PushMessage(val title: String, val body: String, val link: String, val threadId: String, val passive: Boolean, val category: String?) {
    val channel: String
        get() = when {
            category == CATEGORY_CHAT -> Notifications.CHAT
            BarteLink.opensSettle(link) -> Notifications.REMINDERS
            else -> Notifications.CHANGES
        }

    companion object {
        const val CATEGORY_CHAT = "CHAT_MESSAGE"

        fun of(data: Map<String, String>): PushMessage? = PushMessage(
            title = data["title"] ?: return null,
            body = data["body"] ?: return null,
            link = data["link"] ?: return null,
            threadId = data["threadId"].orEmpty(),
            passive = data["passive"] == "true",
            category = data["category"],
        )
    }
}

/** Permission, channels and showing pushes. */
object Notifications {
    const val CHANGES = "changes"
    const val CHAT = "chat"
    const val REMINDERS = "reminders"
    private const val REPLY = "reply"

    fun createChannels(context: Context) {
        fun channel(id: String, name: Int) = NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_DEFAULT)
        NotificationManagerCompat.from(context).createNotificationChannels(
            listOf(channel(CHANGES, R.string.push_channel_changes), channel(CHAT, R.string.push_channel_chat), channel(REMINDERS, R.string.push_channel_reminders)),
        )
    }

    fun areEnabled(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** From Android 13 on, notifications need the person's permission. */
    fun needsPermission(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    // areEnabled covers the permission.
    @SuppressLint("MissingPermission")
    fun show(context: Context, message: PushMessage, id: Int = message.hashCode()) {
        if (!areEnabled(context)) return
        val open = Intent(Intent.ACTION_VIEW, message.link.toUri(), context, MainActivity::class.java)
        val notification = NotificationCompat.Builder(context, message.channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setGroup(message.threadId)
            .setSilent(message.passive)
            .setAutoCancel(true)
        if (message.category == PushMessage.CATEGORY_CHAT) notification.addAction(replyAction(context, message, id))
        NotificationManagerCompat.from(context).notify(id, notification.build())
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    /** Chat pushes can be answered right from the notification. */
    private fun replyAction(context: Context, message: PushMessage, id: Int): NotificationCompat.Action {
        val intent = Intent(context, ReplyReceiver::class.java).setData(message.link.toUri()).putExtra("id", id)
            .putExtra("title", message.title).putExtra("thread", message.threadId)
        // Mutable, because the system adds the typed text to it.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        return NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(R.string.reply), pending)
            .addRemoteInput(RemoteInput.Builder(REPLY).setLabel(context.getString(R.string.message)).build())
            .setAuthenticationRequired(true)
            .build()
    }

    fun replyText(intent: Intent): String? = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString()
}

/** Sends the answer typed into a chat notification. */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as BarteApplication
        val link = intent.dataString ?: return
        val groupId = BarteLink.groupId(link) ?: return
        val text = Notifications.replyText(intent) ?: return
        val id = intent.getIntExtra("id", 0)
        val finishing = goAsync()
        app.scope.launch {
            try {
                if (app.state().sendReply(text, groupId)) {
                    Notifications.cancel(context, id)
                } else {
                    // The text would be lost otherwise: show it again, with the reply field.
                    val failed = PushMessage(
                        title = intent.getStringExtra("title").orEmpty(), body = context.getString(R.string.not_sent) + "\n" + text, link = link,
                        threadId = intent.getStringExtra("thread").orEmpty(), passive = true, category = PushMessage.CATEGORY_CHAT,
                    )
                    Notifications.show(context, failed, id)
                }
            } finally {
                finishing.finish()
            }
        }
    }
}

/** Pushes arrive as data, so the app decides how they look and whether they show at all. */
class PushService : FirebaseMessagingService() {
    private val app get() = applicationContext as BarteApplication

    @Deprecated("See PushTokens.token")
    override fun onNewToken(token: String) = app.state().registerForPush()

    override fun onMessageReceived(message: RemoteMessage) {
        val push = PushMessage.of(message.data) ?: return
        // Only the chat that is already on screen stays quiet.
        if (BarteLink.opensChat(push.link) && BarteLink.groupId(push.link) == app.state().visibleChat) return
        Notifications.show(this, push, id = message.messageId?.hashCode() ?: push.hashCode())
    }
}
