package com.iamginsley.barte.app

import android.app.Application
import android.content.Intent
import com.iamginsley.barte.core.model.Texts
import com.iamginsley.barte.core.repository.SupabaseGroupRepository
import com.iamginsley.barte.core.service.Backend
import com.iamginsley.barte.core.service.Notifications
import com.iamginsley.barte.core.service.Preferences
import com.iamginsley.barte.core.service.Push
import com.iamginsley.barte.core.service.PushTokens
import com.iamginsley.barte.core.service.SupabaseAccountService
import com.iamginsley.barte.core.service.WidgetSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope

/** Owns the app state, so a notification can answer a chat without any screen. */
class BarteApplication : Application() {
    val scope: CoroutineScope = MainScope()
    private var current: AppState? = null

    override fun onCreate() {
        super.onCreate()
        Texts.source = Texts.FromResources(this)
        Notifications.createChannels(this)
        Push.start(this)
    }

    /** Created on first use, so the launch flags of a debug build can switch it to demo data. */
    fun state(intent: Intent? = null): AppState = current ?: (LaunchFlags.demo(intent, scope) ?: create()).also {
        current = it
        it.start()
    }

    private fun create(): AppState {
        val client = Backend.client
        return AppState(
            repository = client?.let(::SupabaseGroupRepository),
            account = client?.let(::SupabaseAccountService),
            scope = scope,
            preferences = Preferences.of(this),
            push = client?.let { PushTokens(it, this) },
            showInWidget = { WidgetSync.write(this, it) },
        )
    }
}
