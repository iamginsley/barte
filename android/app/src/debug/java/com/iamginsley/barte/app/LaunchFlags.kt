package com.iamginsley.barte.app

import android.content.Intent
import com.iamginsley.barte.core.demo.DemoAccountService
import com.iamginsley.barte.core.demo.DemoData
import com.iamginsley.barte.core.demo.DemoGroupRepository
import com.iamginsley.barte.core.service.Preferences
import kotlinx.coroutines.CoroutineScope

/**
 * Launch flags for screenshots and tests, like `-BarteDemo` on the iPhone. Debug builds only:
 * - `--ez demo true`: sample groups in memory, signed in as Dominik, no server
 * - `--ez empty true`: start without groups
 * - `--ez signedOut true`: show the sign-in screen
 * - `--ei group <n>`: open the n-th group (0 = top card)
 * - `--es screen settle|expense|edit|invite|history|chat|about|payment|group|join`: also open a screen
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

    fun start(intent: Intent?): DebugStart? {
        val group = intent?.getIntExtra("group", -1)?.takeIf { it >= 0 }
        val screen = intent?.getStringExtra("screen")
        return if (group == null && screen == null) null else DebugStart(group, screen)
    }
}
