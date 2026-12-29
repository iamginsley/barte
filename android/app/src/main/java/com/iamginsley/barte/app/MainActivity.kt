package com.iamginsley.barte.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.iamginsley.barte.design.BarteTheme
import com.iamginsley.barte.design.Loading
import com.iamginsley.barte.feature.auth.SignInScreen
import kotlinx.coroutines.launch

/** Where a debug launch should open, for screenshots. */
class DebugStart(val group: Int?, val screen: String?, val extras: () -> Unit = {})

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        app = (application as BarteApplication).state(intent)
        val start = if (savedInstanceState == null) LaunchFlags.start(intent, this, lifecycleScope) else null
        if (savedInstanceState == null) app.open(intent?.dataString)

        // Live updates only while someone looks; coming back fetches once and listens again.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.whileSignedIn {
                    launch { app.reload() }
                    app.registerForPush()
                    app.followChanges()
                }
            }
        }

        setContent {
            BarteTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    when (app.phase) {
                        AppState.Phase.Launching -> Loading(Modifier.fillMaxSize())
                        AppState.Phase.SignedOut -> SignInScreen(app)
                        AppState.Phase.Ready -> BarteNavigation(app, start)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        app.open(intent.dataString)
    }
}
