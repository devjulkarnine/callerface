package app.callerface.ui

import android.content.Intent
import android.provider.Settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.callerface.R

/**
 * The setup checklist.
 *
 * A caller ID app that has not been granted the screening role does nothing, and
 * the user has no way to know why. This screen makes each missing piece visible
 * and links straight to the system screen that grants it.
 */
@Composable
fun SetupScreen() {
    val context = LocalContext.current

    var hasRole by remember { mutableStateOf(false) }
    var hasNotifications by remember { mutableStateOf(false) }
    var hasContacts by remember { mutableStateOf(false) }

    // Re-check whenever the screen comes back to the foreground.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        hasRole = app.callerface.hasCallScreeningRole(context)
        hasNotifications = androidx.core.app.NotificationManagerCompat.from(context)
            .areNotificationsEnabled()
        hasContacts = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.setup_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = stringResource(R.string.setup_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SetupStep(
            icon = Icons.Default.Call,
            title = stringResource(R.string.setup_role_title),
            body = stringResource(R.string.setup_role_body),
            done = hasRole,
            actionLabel = stringResource(R.string.setup_role_action),
            onAction = {
                runCatching {
                    context.startActivity(
                        Intent(
                            "android.telecom.action.CHANGE_DEFAULT_DIALER",
                        ).setPackage(context.packageName),
                    )
                }
            },
        )

        SetupStep(
            icon = Icons.Default.Notifications,
            title = stringResource(R.string.setup_notifications_title),
            body = stringResource(R.string.setup_notifications_body),
            done = hasNotifications,
            actionLabel = stringResource(R.string.setup_notifications_action),
            onAction = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
            },
        )

        SetupStep(
            icon = Icons.Default.Contacts,
            title = stringResource(R.string.setup_contacts_title),
            body = stringResource(R.string.setup_contacts_body),
            done = hasContacts,
            actionLabel = stringResource(R.string.setup_contacts_action),
            onAction = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(android.net.Uri.fromParts("package", context.packageName, null)),
                    )
                }
            },
        )

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SetupStep(
    icon: ImageVector,
    title: String,
    body: String,
    done: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (done) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (done) Icons.Default.CheckCircle else icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = if (done) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!done) {
                OutlinedButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}
