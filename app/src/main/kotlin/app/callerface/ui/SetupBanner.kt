package app.callerface.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.callerface.R

/**
 * A banner that says what is still missing, without blocking the app.
 *
 * Looking a number up works without any of these, so the banner is a guide
 * rather than a gate. Only the call screening role actually stops the app from
 * working as a caller ID, and it says so.
 */
@Composable
fun SetupBanner(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(true) }

    var hasRole by remember { mutableStateOf(false) }
    var hasNotifications by remember { mutableStateOf(false) }
    var hasContacts by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        hasRole = app.callerface.hasCallScreeningRole(context)
        hasNotifications = NotificationManagerCompat.from(context).areNotificationsEnabled()
        hasContacts = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    if (hasRole && hasNotifications && hasContacts) return

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.setup_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_dismiss),
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column {
                    Text(
                        text = stringResource(R.string.setup_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))

                    if (!hasRole) {
                        SetupRow(
                            icon = Icons.Default.Call,
                            title = stringResource(R.string.setup_role_title),
                            body = stringResource(R.string.setup_role_body),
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
                    }
                    if (!hasNotifications) {
                        SetupRow(
                            icon = Icons.Default.Notifications,
                            title = stringResource(R.string.setup_notifications_title),
                            body = stringResource(R.string.setup_notifications_body),
                            onAction = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(
                                                Settings.EXTRA_APP_PACKAGE,
                                                context.packageName,
                                            ),
                                    )
                                }
                            },
                        )
                    }
                    if (!hasContacts) {
                        SetupRow(
                            icon = Icons.Default.Contacts,
                            title = stringResource(R.string.setup_contacts_title),
                            body = stringResource(R.string.setup_contacts_body),
                            onAction = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                            .setData(
                                                android.net.Uri.fromParts(
                                                    "package",
                                                    context.packageName,
                                                    null,
                                                ),
                                            ),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupRow(
    icon: ImageVector,
    title: String,
    body: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = onAction) {
            Text(stringResource(R.string.setup_role_action))
        }
    }
}
