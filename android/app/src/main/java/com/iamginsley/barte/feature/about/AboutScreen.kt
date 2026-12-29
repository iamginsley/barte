package com.iamginsley.barte.feature.about

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.BuildConfig
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.core.model.Legal
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.BarteLogo
import com.iamginsley.barte.design.ConfirmDialog
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.FormRow
import com.iamginsley.barte.design.FormScreen
import com.iamginsley.barte.design.FormSection
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.openLink
import com.iamginsley.barte.design.rememberReduceMotion
import kotlinx.coroutines.launch

class AboutViewModel(private val app: AppState) : ViewModel() {
    var name by mutableStateOf(app.myName)
    var nameError by mutableStateOf<String?>(null)
        private set
    var isDeleting by mutableStateOf(false)
        private set
    var deleteError by mutableStateOf<String?>(null)

    /** Renames me in every group; an empty field puts the current name back. */
    fun saveName() {
        val clean = name.trim()
        if (clean.isEmpty()) name = app.myName
        if (clean.isEmpty() || clean == app.myName) return
        viewModelScope.launch {
            nameError = app.setMyName(clean)
            if (nameError == null) name = app.myName
        }
    }

    fun deleteAccount(context: Context) {
        if (isDeleting) return
        viewModelScope.launch {
            isDeleting = true
            deleteError = app.deleteAccount(context)
            isDeleting = false
        }
    }
}

/** About Barte: my name, payment details, how the math works, the account, privacy and contact. */
@Composable
fun AboutScreen(app: AppState, onBack: () -> Unit, onPaymentDetails: () -> Unit) {
    val model = viewModel { AboutViewModel(app) }
    val context = LocalContext.current
    var confirmsSignOut by remember { mutableStateOf(false) }
    var confirmsDeletion by remember { mutableStateOf(false) }

    FormScreen(stringResource(R.string.about), Leave.Back, onBack) {
        Logo()
        NameSection(model)
        FormSection(footer = stringResource(R.string.payment_and_push_help)) {
            FormRow(stringResource(R.string.payment_details), icon = Icons.Outlined.CreditCard, onClick = onPaymentDetails) {
                Text(paymentSummary(app), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            NotificationRow(app)
        }
        FormSection(stringResource(R.string.how_title)) {
            Explanation(1, stringResource(R.string.how_1))
            Explanation(2, stringResource(R.string.how_2))
            Explanation(3, stringResource(R.string.how_3))
        }
        FormSection(stringResource(R.string.account), footer = stringResource(R.string.signed_in_with_google)) {
            FormRow(stringResource(R.string.sign_out), icon = Icons.AutoMirrored.Filled.Logout, onClick = { confirmsSignOut = true })
            FormRow(
                stringResource(R.string.delete_account), icon = Icons.Outlined.DeleteForever, color = Barte.colors.negative,
                enabled = !model.isDeleting, onClick = { confirmsDeletion = true },
            ) { if (model.isDeleting) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
        }
        FormSection(footer = stringResource(R.string.about_footer, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")) {
            FormRow(stringResource(R.string.privacy), icon = Icons.Outlined.PrivacyTip, onClick = { context.openLink(Legal.privacyPolicy) })
            FormRow(stringResource(R.string.send_feedback), icon = Icons.Outlined.Mail, onClick = { context.openLink("mailto:${Legal.CONTACT}?subject=Barte") })
        }
    }

    if (confirmsSignOut) {
        ConfirmDialog(
            stringResource(R.string.sign_out_question), stringResource(R.string.sign_out_message), stringResource(R.string.sign_out),
            onDismiss = { confirmsSignOut = false },
        ) { app.signOut(context) }
    }
    if (confirmsDeletion) {
        val message = stringResource(R.string.delete_account_message)
        ConfirmDialog(
            stringResource(R.string.delete_account_question),
            // Google needs nothing revoked, but an iPhone keeps listing Barte under the Apple Account.
            if (app.usesApple) message + "\n\n" + stringResource(R.string.delete_account_apple) else message,
            stringResource(R.string.delete_account), onDismiss = { confirmsDeletion = false },
        ) { model.deleteAccount(context) }
    }
    ErrorDialog(model.deleteError, stringResource(R.string.account_not_deleted)) { model.deleteError = null }
}

@Composable
private fun paymentSummary(app: AppState): String {
    val payment = app.myPayment
    return listOfNotNull(payment?.paypal?.let { stringResource(R.string.paypal) }, payment?.iban?.let { stringResource(R.string.iban) })
        .joinToString(", ").ifEmpty { stringResource(R.string.none) }
}

@Composable
private fun NameSection(model: AboutViewModel) {
    val focus = LocalFocusManager.current
    var wasFocused by remember { mutableStateOf(false) }
    FormSection(stringResource(R.string.your_name), footer = stringResource(R.string.your_name_help), error = model.nameError) {
        OutlinedTextField(
            model.name, { model.name = it },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).onFocusChanged {
                if (wasFocused && !it.isFocused) model.saveName()
                wasFocused = it.isFocused
            },
            label = { Text(stringResource(R.string.name)) }, isError = model.nameError != null, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
    }
}

@Composable
private fun Explanation(number: Int, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
            Text("$number", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Easter egg: the halves snap together and apart; after a few taps the name explains itself. */
@Composable
private fun Logo() {
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion()
    val split = remember { Animatable(1f) }
    var taps by remember { mutableIntStateOf(0) }
    val name = stringResource(R.string.app_name)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BarteLogo(
            Modifier.clip(RoundedCornerShape(22.dp)).clickable {
                taps++
                if (!reduceMotion) scope.launch {
                    split.animateTo(0f, tween(180))
                    split.animateTo(if (taps % 7 == 0) 3f else 1f, spring(dampingRatio = 0.4f, stiffness = 300f))
                }
            }.semantics { contentDescription = name },
        )
        Text(name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            stringResource(if (taps >= 7) R.string.easter_egg else R.string.tagline), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}
