package com.athletebridge.android.ui.safety

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.athletebridge.android.data.model.ReportReason
import com.athletebridge.android.data.model.ReportTarget
import com.athletebridge.android.data.repository.SafetyRepository

/** A request to block someone, waiting for the user to confirm. */
data class BlockRequest(val userId: String, val name: String)

/** Which report or block dialog a screen has open. Render it with [SafetyDialogs]. */
@Stable
class SafetyDialogState {
    var reportTarget: ReportTarget? by mutableStateOf(null)
    var blockRequest: BlockRequest? by mutableStateOf(null)

    fun report(target: ReportTarget) {
        reportTarget = target
    }

    fun confirmBlock(userId: String, name: String) {
        blockRequest = BlockRequest(userId, name)
    }
}

@Composable
fun rememberSafetyDialogState(): SafetyDialogState = remember { SafetyDialogState() }

/**
 * Shows whichever report or block dialog [state] has open, hands the answer to [viewModel], and shows the
 * result as a toast. Every screen that offers [SafetyMenu] includes one.
 */
@Composable
fun SafetyDialogs(state: SafetyDialogState, viewModel: SafetyViewModel) {
    val appContext = LocalContext.current.applicationContext
    val blocked by viewModel.blockedUserIds.collectAsState()

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { Toast.makeText(appContext, it, Toast.LENGTH_SHORT).show() }
    }

    state.reportTarget?.let { target ->
        val reportedId = target.reportedUserId
        ReportDialog(
            target = target,
            offerBlock = reportedId.isNotBlank() && reportedId != viewModel.currentUserId && reportedId !in blocked,
            onDismiss = { state.reportTarget = null },
            onSubmit = { reason, details, alsoBlock ->
                viewModel.report(target, reason, details, alsoBlock)
                state.reportTarget = null
            }
        )
    }

    state.blockRequest?.let { request ->
        BlockUserDialog(
            name = request.name,
            onDismiss = { state.blockRequest = null },
            onConfirm = {
                viewModel.block(request.userId, request.name)
                state.blockRequest = null
            }
        )
    }
}

/**
 * The ⋮ menu on a person or something they posted: "[reportLabel]", and Block/Unblock [blockName] unless
 * [blockName] is null (your own content, or no known author).
 */
@Composable
fun SafetyMenu(
    reportLabel: String,
    onReport: () -> Unit,
    blockName: String?,
    isBlocked: Boolean,
    onBlock: () -> Unit,
    onUnblock: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "More options")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(reportLabel) },
                leadingIcon = { Icon(Icons.Outlined.Flag, contentDescription = null) },
                onClick = {
                    expanded = false
                    onReport()
                }
            )
            if (blockName != null) {
                DropdownMenuItem(
                    text = { Text(if (isBlocked) "Unblock $blockName" else "Block $blockName") },
                    leadingIcon = { Icon(Icons.Default.Block, contentDescription = null) },
                    onClick = {
                        expanded = false
                        if (isBlocked) onUnblock() else onBlock()
                    }
                )
            }
        }
    }
}

/** Asks why something is being reported, with optional details and an option to block the person too. */
@Composable
fun ReportDialog(
    target: ReportTarget,
    offerBlock: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (reason: ReportReason, details: String, alsoBlock: Boolean) -> Unit
) {
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    var alsoBlock by remember { mutableStateOf(false) }
    val name = target.reportedUserName.ifBlank { null }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report ${target.type.noun}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Why are you reporting this?", style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup()) {
                    ReportReason.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = reason == option,
                                    onClick = { reason = option },
                                    role = Role.RadioButton
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = reason == option, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(option.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                OutlinedTextField(
                    value = details,
                    onValueChange = { if (it.length <= SafetyRepository.MAX_DETAILS_CHARS) details = it },
                    label = { Text("Details (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                if (offerBlock) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = alsoBlock, onValueChange = { alsoBlock = it }, role = Role.Checkbox),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = alsoBlock, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Also block ${name ?: "this user"}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    "We'll review your report and may remove the content or suspend the account. " +
                        "${name ?: "They"} won't be told who reported them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { reason?.let { onSubmit(it, details, alsoBlock && offerBlock) } },
                enabled = reason != null
            ) { Text("Send Report") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Confirms blocking [name] and says what blocking does. */
@Composable
fun BlockUserDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Block, contentDescription = null) },
        title = { Text("Block $name?") },
        text = {
            Text(
                "You won't see their messages, profile, reviews, announcements or player listing, and you " +
                    "won't be able to message them. They won't be notified. You can unblock them anytime " +
                    "from Profile > Blocked Users."
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("Block") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        iconContentColor = MaterialTheme.colorScheme.error
    )
}

/** A banner in place of content or actions that blocking turned off, with an optional action (Unblock). */
@Composable
fun BlockedNotice(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Block,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}
