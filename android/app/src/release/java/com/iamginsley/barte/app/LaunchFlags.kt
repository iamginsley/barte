package com.iamginsley.barte.app

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope

/** Release builds ignore launch flags: no demo data, ever. */
@Suppress("UNUSED_PARAMETER")
object LaunchFlags {
    fun demo(intent: Intent?, scope: CoroutineScope): AppState? = null
    fun start(intent: Intent?, context: Context, scope: CoroutineScope): DebugStart? = null
}
