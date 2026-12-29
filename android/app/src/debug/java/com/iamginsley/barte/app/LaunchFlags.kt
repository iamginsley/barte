package com.iamginsley.barte.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.iamginsley.barte.R
import com.iamginsley.barte.core.demo.DemoAccountService
import com.iamginsley.barte.core.demo.DemoData
import com.iamginsley.barte.core.demo.DemoGroupRepository
import com.iamginsley.barte.core.model.BarteLink
import com.iamginsley.barte.core.model.Money
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.core.service.Notifications
import com.iamginsley.barte.core.service.Preferences
import com.iamginsley.barte.core.service.PushMessage
import com.iamginsley.barte.core.service.WidgetSnapshot
import com.iamginsley.barte.core.service.WidgetSync
import com.iamginsley.barte.widget.BalanceWidgetReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Launch flags for screenshots and tests, like `-BarteDemo` on the iPhone. Debug builds only:
 * - `--ez demo true`: sample groups in memory, signed in as Dominik, no server
 * - `--ez empty true`: start without groups
 * - `--ez signedOut true`: show the sign-in screen
 * - `--ei group <n>`: open the n-th group (0 = top card)
 * - `--ez push true`: show sample notifications, as if the server had sent them
 * - `--ez widget true`: fill the widget with the sample groups and offer to add it to the home screen
 * - `--es screen settle|expense|edit|invite|history|chat|about|payment|group|join|code`: also open a screen
 */
object LaunchFlags {
    fun demo(intent: Intent?, scope: CoroutineScope): AppState? {
        if (intent?.getBooleanExtra("demo", false) != true) return null
        val groups = if (intent.getBooleanExtra("empty", false)) emptyList() else DemoData.groups()
        return AppState(
            repository = DemoGroupRepository(groups),
            account = DemoAccountService(signedIn = !intent.getBooleanExtra("signedOut", false)),
            scope = scope,
            preferences = Preferences().apply { myName = DemoData.ME },
        )
    }

    fun start(intent: Intent?, context: Context, scope: CoroutineScope): DebugStart? {
        if (intent?.getBooleanExtra("demo", false) != true) return null
        val group = intent.getIntExtra("group", -1).takeIf { it >= 0 }
        return DebugStart(group, intent.getStringExtra("screen")) { extras(context, intent, scope) }
    }

    private fun extras(context: Context, intent: Intent, scope: CoroutineScope) {
        val groups = DemoData.groups()
        if (intent.getBooleanExtra("push", false)) {
            val group = (context.applicationContext as BarteApplication).state().groups.firstOrNull() ?: groups.first()
            val body = "Anna: " + Money.format(3250, group.currency)
            Notifications.show(context, PushMessage(group.name, body, BarteLink.settle(group.id), "${group.id}", false, null))
            Notifications.show(context, PushMessage("Anna · ${group.name}", tr(R.string.demo_msg_me), BarteLink.chat(group.id), "chat-${group.id}", false, PushMessage.CATEGORY_CHAT))
        }
        if (intent.getBooleanExtra("widget", false)) scope.launch {
            WidgetSync.write(context, WidgetSnapshot.of(groups, DemoData.userId))
            AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, BalanceWidgetReceiver::class.java), null, null)
        }
    }
}
