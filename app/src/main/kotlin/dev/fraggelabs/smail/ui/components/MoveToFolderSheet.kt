package dev.fraggelabs.smail.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.fraggelabs.smail.domain.model.MailFolder
import dev.fraggelabs.smail.domain.model.MailFolderRole

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveToFolderSheet(
    folders: List<MailFolder>,
    excludeFolderId: String?,
    onSelectFolder: (MailFolder) -> Unit,
    onDismiss: () -> Unit,
) {
    val (customFolders, systemFolders) = remember(folders, excludeFolderId) {
        val eligible = folders.filter { it.id != excludeFolderId }
        val custom = eligible
            .filter { it.role == MailFolderRole.CUSTOM }
            .sortedBy { it.displayName.lowercase() }
        val system = eligible.filter { it.role != MailFolderRole.CUSTOM }
        custom to system
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = "Move to folder",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (customFolders.isEmpty() && systemFolders.isEmpty()) {
                Text(
                    text = "No other folders available yet. Create one from the folder menu.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            } else {
                customFolders.forEach { folder ->
                    MoveDestinationRow(folder = folder, onClick = { onSelectFolder(folder) })
                }
                if (customFolders.isNotEmpty() && systemFolders.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp))
                }
                systemFolders.forEach { folder ->
                    MoveDestinationRow(folder = folder, onClick = { onSelectFolder(folder) })
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MoveDestinationRow(
    folder: MailFolder,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        Icon(
            imageVector = folderIconForRole(folder.role),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = folder.displayName,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

fun folderIconForRole(role: MailFolderRole): ImageVector = when (role) {
    MailFolderRole.INBOX -> Icons.Outlined.Inbox
    MailFolderRole.SENT -> Icons.AutoMirrored.Outlined.Send
    MailFolderRole.DRAFTS -> Icons.Outlined.Drafts
    MailFolderRole.ARCHIVE -> Icons.Outlined.Archive
    MailFolderRole.TRASH -> Icons.Outlined.Delete
    MailFolderRole.JUNK -> Icons.Outlined.Report
    MailFolderRole.CUSTOM -> Icons.Outlined.Folder
}
