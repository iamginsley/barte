package com.iamginsley.barte.design

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.iamginsley.barte.R

/** Tapping anything that isn't a control closes the keyboard. */
fun Modifier.dismissKeyboardOnTap(): Modifier = composed {
    val focus = LocalFocusManager.current
    pointerInput(focus) { detectTapGestures { focus.clearFocus() } }
}

enum class Leave { Back, Close }

/** Title bar with a way back, or an X for forms. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarteTopBar(title: String, leave: Leave, onLeave: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = {
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onLeave) {
                when (leave) {
                    Leave.Back -> Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    Leave.Close -> Icon(Icons.Filled.Close, stringResource(R.string.cancel))
                }
            }
        },
        actions = actions,
    )
}

/** "Sichern" in the title bar, or a spinner while it runs. */
@Composable
fun SaveAction(label: String, enabled: Boolean, isSaving: Boolean, onClick: () -> Unit) {
    if (isSaving) {
        Box(Modifier.size(Barte.minTap), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
    } else {
        TextButton(onClick = onClick, enabled = enabled) { Text(label) }
    }
}

/** A scrolling form under a title bar, no wider than comfortable. */
@Composable
fun FormScreen(
    title: String, leave: Leave, onLeave: () -> Unit, subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(topBar = { BarteTopBar(title, leave, onLeave, subtitle, actions) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding().dismissKeyboardOnTap(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = Barte.maxWidth).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp), content = content,
            )
        }
    }
}

/** Rows that belong together, with a heading above and an explanation (or an error) below. */
@Composable
fun FormSection(
    title: String? = null, footer: String? = null, error: String? = null, headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(title, Modifier.weight(1f))
                headerAction?.invoke()
            }
        }
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), content = content)
        }
        (error ?: footer)?.let { Footnote(it, Modifier.padding(horizontal = 4.dp), isError = error != null) }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
fun Footnote(text: String, modifier: Modifier = Modifier, isError: Boolean = false) {
    Text(
        text, modifier, style = MaterialTheme.typography.bodySmall,
        color = if (isError) Barte.colors.negative else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One line in a section: icon, text, something at the end; tappable when [onClick] is set. */
@Composable
fun FormRow(
    text: String, modifier: Modifier = Modifier, detail: String? = null, icon: ImageVector? = null,
    color: Color = Color.Unspecified, enabled: Boolean = true, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        (if (onClick != null) modifier.clickable(enabled, role = Role.Button, onClick = onClick) else modifier)
            .fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = if (color == Color.Unspecified) muted else color)
        Column(Modifier.weight(1f)) {
            Text(text, color = color, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, color = muted, style = MaterialTheme.typography.bodyMedium)
        }
        trailing?.invoke()
    }
}

/** A row that opens a menu to pick one of a few options. */
@Composable
fun <T> PickerRow(label: String, selected: T, options: List<T>, name: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FormRow(label, onClick = { open = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name(selected), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Filled.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Anchored at the end of the row, below the value it changes.
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp)) {
            DropdownMenu(open, onDismissRequest = { open = false }) {
                for (option in options) {
                    DropdownMenuItem(text = { Text(name(option)) }, onClick = {
                        open = false
                        onSelect(option)
                    })
                }
            }
        }
    }
}

/** A centered picture, headline and text for empty and failed screens. */
@Composable
fun EmptyState(icon: ImageVector, title: String, text: String?, modifier: Modifier = Modifier, tint: Color = Color.Unspecified, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else tint)
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (text != null) Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** Shows [message] until it's dismissed; nothing when null. */
@Composable
fun ErrorDialog(message: String?, title: String = stringResource(R.string.that_didnt_work), onDismiss: () -> Unit) {
    if (message == null) return
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String?, confirm: String, onDismiss: () -> Unit, isDestructive: Boolean = true, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = text?.let { { Text(it) } },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm, color = if (isDestructive) Barte.colors.negative else Color.Unspecified) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Lists: centered and no wider than comfortable, with room for a floating button. */
fun listPadding(scaffold: PaddingValues, bottom: Int = 24) =
    PaddingValues(top = scaffold.calculateTopPadding(), bottom = scaffold.calculateBottomPadding() + bottom.dp)

// Leaving the app

fun Context.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
        // No browser or mail app: nothing to open it with.
    }
}

/** Opens the share sheet, so any messenger works. */
fun Context.share(text: String) {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
}
