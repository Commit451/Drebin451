package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.commit451.drebin451.model.OrganizationMember
import com.commit451.drebin451.model.OrganizationRole

internal val OrganizationRole.title: String get() = when (this) {
    OrganizationRole.Member -> "Member"
    OrganizationRole.Owner -> "Owner"
}

/** Adding defaults to Member. Existing users must be edited by UID, never by display name. */
@Composable
internal fun OrganizationMemberDialog(
    organizationName: String,
    member: OrganizationMember?,
    editingSelf: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String, OrganizationRole) -> Unit,
) {
    var address by remember { mutableStateOf("") }
    var role by remember(member) { mutableStateOf(member?.role ?: OrganizationRole.Member) }
    val canSubmit = if (member == null) address.isNotBlank() else member.role != role
    DrebinAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (member == null) "Add to $organizationName" else "Edit role in $organizationName") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (member == null) {
                    OutlinedTextField(
                        value = address, onValueChange = { address = it }, singleLine = true,
                        label = { Text("Verified email or member ID") }, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text("They can copy their ID from Settings → Organizations.") },
                    )
                } else {
                    Column {
                        Text(member.displayName.ifBlank { member.uid }, style = MaterialTheme.typography.titleMedium)
                        if (member.displayName.isNotBlank()) Text(member.uid, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Column(Modifier.selectableGroup()) {
                    OrganizationRole.entries.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = option == role, role = Role.RadioButton, onClick = { role = option },
                            ).padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == role, onClick = null)
                            Column(Modifier.weight(1f)) {
                                Text(option.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    when (option) {
                                        OrganizationRole.Member -> "View the roster and download releases from all shared projects."
                                        OrganizationRole.Owner -> "Also manage members, roles and project sharing, or delete the organization."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
                if (role == OrganizationRole.Owner && member?.role != role) {
                    Text("An owner can change your role or remove you.", color = MaterialTheme.colorScheme.error)
                } else if (editingSelf && role == OrganizationRole.Member) {
                    Text("Only another owner can give you owner access again.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSubmit, onClick = { onSubmit(member?.uid ?: address.trim(), role) }) {
                Text(when {
                    member != null -> "Save role"
                    role == OrganizationRole.Owner -> "Add owner"
                    else -> "Add member"
                })
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
