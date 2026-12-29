package com.iamginsley.barte.app

import android.app.Application
import android.content.Intent
import com.iamginsley.barte.core.model.Texts
import com.iamginsley.barte.core.repository.NhostGroupRepository
import com.iamginsley.barte.core.service.NhostAccountService
import com.iamginsley.barte.core.service.NhostApi
import com.iamginsley.barte.core.service.NhostSession
import com.iamginsley.barte.core.service.Notifications
import com.iamginsley.barte.core.service.OkHttp
import com.iamginsley.barte.core.service.Preferences
import com.iamginsley.barte.core.service.PreferencesSessionStore
import com.iamginsley.barte.core.service.Push
import com.iamginsley.barte.core.service.PushTokens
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
        val http = OkHttp()
        val session = NhostSession(http, PreferencesSessionStore(getSharedPreferences("session", MODE_PRIVATE)))
        val api = NhostApi(http, session)
        return AppState(
            repository = NhostGroupRepository(api),
            account = NhostAccountService(session),
            scope = scope,
            preferences = Preferences.of(this),
            push = PushTokens(api, this),
            showInWidget = { WidgetSync.write(this, it) },
        )
    }
}
