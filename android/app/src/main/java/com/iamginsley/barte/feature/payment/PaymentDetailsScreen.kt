package com.iamginsley.barte.feature.payment

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iamginsley.barte.R
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.app.message
import com.iamginsley.barte.core.model.Iban
import com.iamginsley.barte.core.model.PayPalMe
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.tr
import com.iamginsley.barte.design.ErrorDialog
import com.iamginsley.barte.design.Footnote
import com.iamginsley.barte.design.FormRow
import com.iamginsley.barte.design.FormScreen
import com.iamginsley.barte.design.FormSection
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.SaveAction
import com.iamginsley.barte.design.openLink
import kotlinx.coroutines.launch

/** Form state for my PayPal.me name and bank account. */
class PaymentDetailsViewModel(private val app: AppState) : ViewModel() {
    private val original = app.myPayment ?: PaymentDetails()
    var paypalText by mutableStateOf(original.paypal.orEmpty())
    var ibanText by mutableStateOf(original.iban?.let(Iban::formatted).orEmpty())
    var holderText by mutableStateOf(original.accountHolder ?: if (original.iban == null) app.myName else "")
    var isSaving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    private val paypal: PayPalMe.Input get() = PayPalMe.parse(paypalText)
    private val iban: String? get() = Iban.compact(ibanText)

    val paypalError: String? get() = if (paypal == PayPalMe.Input.Invalid) tr(R.string.paypal_name_help) else null

    /** While someone is still typing a short IBAN, don't shout; only block saving. */
    val ibanError: String? get() = iban?.takeIf { it.length >= 15 && !Iban.isValid(it) }?.let { tr(R.string.iban_wrong) }

    /** What would be saved; null while something is wrong or incomplete. */
    val details: PaymentDetails?
        get() {
            val iban = iban
            if (paypal == PayPalMe.Input.Invalid || (iban != null && !Iban.isValid(iban))) return null
            return PaymentDetails((paypal as? PayPalMe.Input.Name)?.name, iban, holderText.trim().ifEmpty { null }.takeIf { iban != null })
        }

    val canSave: Boolean get() = details.let { it != null && it != original }

    /** So people can check the PayPal name before saving. */
    val previewUrl: String? get() = (paypal as? PayPalMe.Input.Name)?.let { "https://paypal.me/${it.name}" }

    fun save(onDone: () -> Unit) {
        val details = details ?: return
        if (isSaving) return
        viewModelScope.launch {
            isSaving = true
            error = app.run { it.savePaymentDetails(details) }.message
            isSaving = false
            if (error == null) onDone()
        }
    }
}

/** Where I want to get money: PayPal.me and/or IBAN. Shown to the others when they settle up with me. */
@Composable
fun PaymentDetailsScreen(app: AppState, onClose: () -> Unit) {
    val model = viewModel { PaymentDetailsViewModel(app) }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val field = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    FormScreen(
        stringResource(R.string.payment_details), Leave.Close, onClose,
        actions = {
            SaveAction(stringResource(R.string.save), model.canSave, model.isSaving) {
                focus.clearFocus()
                model.save(onClose)
            }
        },
    ) {
        FormSection(stringResource(R.string.paypal), footer = stringResource(R.string.paypal_help), error = model.paypalError) {
            OutlinedTextField(
                model.paypalText, { model.paypalText = it }, field, label = { Text(stringResource(R.string.paypal_name)) },
                placeholder = { Text(stringResource(R.string.paypal_hint)) }, prefix = { Text(stringResource(R.string.paypal_prefix)) },
                isError = model.paypalError != null, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            model.previewUrl?.let { url ->
                FormRow(
                    stringResource(R.string.check_link), icon = Icons.AutoMirrored.Filled.OpenInNew, color = MaterialTheme.colorScheme.primary,
                    onClick = { context.openLink(url) },
                )
            }
        }
        FormSection(stringResource(R.string.bank_transfer_title), footer = stringResource(R.string.holder_help), error = model.ibanError) {
            OutlinedTextField(
                model.ibanText, { model.ibanText = it }, field, label = { Text(stringResource(R.string.iban)) }, isError = model.ibanError != null,
                singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                model.holderText, { model.holderText = it }, field, label = { Text(stringResource(R.string.account_holder)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
        }
        Footnote(stringResource(R.string.payment_privacy), Modifier.padding(horizontal = 4.dp))
    }
    ErrorDialog(model.error, stringResource(R.string.not_saved)) { model.error = null }
}
