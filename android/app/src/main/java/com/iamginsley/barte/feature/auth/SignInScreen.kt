package com.iamginsley.barte.feature.auth

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.core.model.Legal
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.BarteLogo
import com.iamginsley.barte.design.openLink
import com.iamginsley.barte.design.rememberReduceMotion
import kotlinx.coroutines.launch

class SignInViewModel(private val app: AppState) : ViewModel() {
    var isWorking by mutableStateOf(false)
        private set
    var error by mutableStateOf(if (app.isConfigured) null else tr(R.string.not_configured))
        private set

    fun signIn(activity: Context) {
        if (isWorking) return
        viewModelScope.launch {
            isWorking = true
            error = app.signIn(activity)
            isWorking = false
        }
    }
}

/** The one screen before the cards: what Barte does and "Mit Google anmelden". */
@Composable
fun SignInScreen(app: AppState) {
    val model = viewModel { SignInViewModel(app) }
    val activity = LocalActivity.current
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Hero()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Point(Icons.Filled.Style, stringResource(R.string.sign_in_point_card))
                Point(Icons.Filled.People, stringResource(R.string.sign_in_point_invite))
                Point(Icons.AutoMirrored.Filled.CompareArrows, stringResource(R.string.sign_in_point_transfers))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                model.error?.let {
                    Text(
                        it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Barte.colors.negative,
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    )
                }
                Button(
                    onClick = { activity?.let(model::signIn) }, Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    enabled = app.isConfigured && !model.isWorking,
                ) {
                    if (model.isWorking) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
                    } else {
                        Text(stringResource(R.string.sign_in_google), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text(
                    stringResource(R.string.free_no_ads), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { context.openLink(Legal.privacyPolicy) }) { Text(stringResource(R.string.privacy)) }
            }
        }
    }
}

@Composable
private fun Hero() {
    val reduceMotion = rememberReduceMotion()
    val split = remember { Animatable(if (reduceMotion) 1f else 0f) }
    // The card halves slide apart once, like the icon.
    LaunchedEffect(Unit) { split.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BarteLogo(Modifier.padding(bottom = 12.dp), size = 120.dp, split = split.value)
        Text(
            stringResource(R.string.app_name), Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.sign_in_tagline), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
