package com.iamginsley.barte.feature.about

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.BarteApplication
import com.iamginsley.barte.core.service.Notifications
import com.iamginsley.barte.core.service.Push
import com.iamginsley.barte.design.FormRow

/**
 * Asks for notifications when they start to matter (inviting, joining). Does nothing without push,
 * when it was already asked, or when they are already on.
 */
@Composable
fun rememberNotificationRequest(isExplicit: Boolean = false, onAnswer: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val app = (context.applicationContext as BarteApplication).state()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        app.preferences.askedForNotifications = true
        if (granted) app.registerForPush()
        onAnswer()
    }
    return {
        val mayAsk = isExplicit || !app.preferences.askedForNotifications
        if (Push.isConfigured && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && Notifications.needsPermission(context) && mayAsk) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Shows whether notifications are on and offers the one step that makes sense from here. */
@Composable
fun NotificationRow(app: AppState) {
    val context = LocalContext.current
    var isOn by remember { mutableStateOf(Notifications.areEnabled(context)) }
    val ask = rememberNotificationRequest(isExplicit = true) { isOn = Notifications.areEnabled(context) }
    // Coming back from the system settings.
    LifecycleResumeEffect(Unit) {
        isOn = Notifications.areEnabled(context)
        if (isOn) app.registerForPush()
        onPauseOrDispose { }
    }
    when {
        !Push.isConfigured -> FormRow(stringResource(R.string.push_unavailable), icon = Icons.Outlined.NotificationsOff)
        isOn -> FormRow(stringResource(R.string.notifications_are_on), icon = Icons.Outlined.NotificationsActive) {
            TextButton(onClick = { context.openNotificationSettings() }) { Text(stringResource(R.string.adjust)) }
        }
        Notifications.needsPermission(context) && !app.preferences.askedForNotifications ->
            FormRow(stringResource(R.string.allow_notifications), icon = Icons.Outlined.Notifications, onClick = ask)
        else -> FormRow(
            stringResource(R.string.allow_notifications_settings), icon = Icons.Outlined.NotificationsOff,
            onClick = { context.openNotificationSettings() },
        )
    }
}

private fun Context.openNotificationSettings() =
    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
