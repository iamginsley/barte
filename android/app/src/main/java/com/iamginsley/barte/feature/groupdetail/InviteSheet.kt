package com.iamginsley.barte.feature.groupdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.InviteLink
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.model.listed
import com.iamginsley.barte.design.Barte
import com.iamginsley.barte.design.Footnote
import com.iamginsley.barte.design.copy
import com.iamginsley.barte.design.share
import com.iamginsley.barte.feature.about.rememberNotificationRequest

/** Invite friends: a link to send and the code to read out loud. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteSheet(group: SplitGroup, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val askForNotifications = rememberNotificationRequest()
    var isCopied by remember { mutableStateOf(false) }
    val url = InviteLink.url(group.inviteCode)
    val unclaimed = group.members.filterNot { it.usesApp }.map { it.name }

    // Inviting is when news from the others starts to matter.
    LaunchedEffect(Unit) { askForNotifications() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.invite_friends), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.invite_code), color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer {
                    Text(
                        InviteLink.spaced(group.inviteCode),
                        // Read letter by letter.
                        Modifier.semantics { contentDescription = group.inviteCode.toList().joinToString(" ") },
                        style = MaterialTheme.typography.displaySmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Button(onClick = { context.share(InviteLink.message(group.name, group.inviteCode) + "\n" + url) }, Modifier.fillMaxWidth().heightIn(min = Barte.minTap)) {
                Icon(Icons.Filled.Share, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.send_link))
            }
            OutlinedButton(
                onClick = {
                    context.copy(url)
                    isCopied = true
                },
                Modifier.fillMaxWidth().heightIn(min = Barte.minTap),
            ) {
                Icon(if (isCopied) Icons.Filled.Check else Icons.Filled.ContentCopy, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                Text(stringResource(if (isCopied) R.string.copied else R.string.copy_link))
            }
            Footnote(
                if (unclaimed.isEmpty()) stringResource(R.string.invite_help)
                else stringResource(R.string.invite_help_names, unclaimed.listed(R.string.list_or)),
            )
        }
    }
}
