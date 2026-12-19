package app.callerface.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.callerface.R
import app.callerface.core.model.LookupSourceId

/**
 * Settings.
 *
 * The source health section is the important one: it shows which lookup backends
 * are alive right now, because a free service dying silently is the single most
 * common way this kind of app starts lying to its user.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val meActivation by viewModel.meActivation.collectAsStateWithLifecycle()
    val device by viewModel.device.collectAsStateWithLifecycle()

    var mePhone by remember(settings.mePhoneNumber) { mutableStateOf(settings.mePhoneNumber.orEmpty()) }
    var meCode by remember { mutableStateOf("") }
    var eyeconCid by remember(settings.eyeconClientId) { mutableStateOf(settings.eyeconClientId.orEmpty()) }
    var truecallerToken by remember(settings.truecallerToken) {
        mutableStateOf(settings.truecallerToken.orEmpty())
    }
    var rapidKey by remember(settings.rapidApiKey) { mutableStateOf(settings.rapidApiKey.orEmpty()) }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            message?.let {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::clearMessage) {
                            Text(stringResource(R.string.action_dismiss))
                        }
                    }
                }
            }

            SectionCard(title = stringResource(R.string.settings_protection)) {
                SwitchRow(
                    title = stringResource(R.string.settings_protection_enabled),
                    subtitle = stringResource(R.string.settings_protection_enabled_sub),
                    checked = settings.protectionEnabled,
                    onChange = viewModel::setProtection,
                )
                HorizontalDivider()
                SwitchRow(
                    title = stringResource(R.string.settings_block_unknown),
                    subtitle = stringResource(R.string.settings_block_unknown_sub),
                    checked = settings.blockUnknown,
                    onChange = viewModel::setBlockUnknown,
                )
                HorizontalDivider()
                SwitchRow(
                    title = stringResource(R.string.settings_block_hidden),
                    subtitle = stringResource(R.string.settings_block_hidden_sub),
                    checked = settings.blockHidden,
                    onChange = viewModel::setBlockHidden,
                )
                HorizontalDivider()
                SwitchRow(
                    title = stringResource(R.string.settings_block_foreign),
                    subtitle = stringResource(R.string.settings_block_foreign_sub),
                    checked = settings.blockForeign,
                    onChange = viewModel::setBlockForeign,
                )
            }

            SectionCard(title = stringResource(R.string.settings_caller_card)) {
                SwitchRow(
                    title = stringResource(R.string.settings_show_card),
                    subtitle = stringResource(R.string.settings_show_card_sub),
                    checked = settings.showCallerCard,
                    onChange = viewModel::setShowCard,
                )
                HorizontalDivider()
                SwitchRow(
                    title = stringResource(R.string.settings_show_photo),
                    subtitle = stringResource(R.string.settings_show_photo_sub),
                    checked = settings.showPhotoInCard,
                    onChange = viewModel::setShowPhoto,
                )
            }

            SectionCard(title = stringResource(R.string.settings_lookup_keys)) {
                Text(
                    text = stringResource(R.string.settings_me_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = mePhone,
                    onValueChange = { mePhone = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.settings_me_phone)) },
                    supportingText = { Text(stringResource(R.string.settings_me_phone_sub)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone,
                    ),
                )
                TextButton(onClick = { viewModel.startMeActivation(mePhone) }) {
                    Text(stringResource(R.string.action_link_me))
                }

                meActivation?.let { activation ->
                    when (activation) {
                        is MeActivationState.AwaitingCode -> {
                            Text(
                                text = activation.instructions,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = meCode,
                                onValueChange = { meCode = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.settings_me_code)) },
                                singleLine = true,
                            )
                            TextButton(
                                onClick = { viewModel.submitMeActivationCode(meCode) },
                                enabled = meCode.length == 6,
                            ) {
                                Text(stringResource(R.string.action_verify))
                            }
                        }
                        MeActivationState.Verifying -> {
                            Text(stringResource(R.string.settings_me_verifying))
                        }
                        MeActivationState.Linked -> {
                            Text(
                                text = stringResource(R.string.settings_me_linked),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        is MeActivationState.Failed -> {
                            Text(
                                text = activation.reason,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = eyeconCid,
                    onValueChange = { eyeconCid = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.settings_eyecon_cid)) },
                    supportingText = { Text(stringResource(R.string.settings_eyecon_cid_sub)) },
                    singleLine = true,
                )
                TextButton(onClick = { viewModel.setEyeconClientId(eyeconCid) }) {
                    Text(stringResource(R.string.action_save))
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = truecallerToken,
                    onValueChange = { truecallerToken = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.settings_truecaller_token)) },
                    supportingText = { Text(stringResource(R.string.settings_truecaller_token_sub)) },
                    singleLine = true,
                )
                TextButton(onClick = { viewModel.setTruecallerToken(truecallerToken) }) {
                    Text(stringResource(R.string.action_save))
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = rapidKey,
                    onValueChange = { rapidKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.settings_rapid_key)) },
                    supportingText = { Text(stringResource(R.string.settings_rapid_key_sub)) },
                    singleLine = true,
                )
                TextButton(onClick = { viewModel.setRapidApiKey(rapidKey) }) {
                    Text(stringResource(R.string.action_save))
                }
            }

            SectionCard(title = stringResource(R.string.settings_device)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_root_title),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = when {
                                !device.rootChecked -> stringResource(R.string.settings_root_checking)
                                device.rootAvailable -> stringResource(R.string.settings_root_available)
                                else -> stringResource(R.string.settings_root_missing)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (device.rootAvailable) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    TextButton(onClick = viewModel::refreshDeviceStatus) {
                        Text(stringResource(R.string.action_retry))
                    }
                }
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.settings_photo_cache, device.photoCacheBytes / 1024),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = viewModel::clearPhotoCache) {
                    Text(stringResource(R.string.action_clear_photos))
                }
            }

            SectionCard(title = stringResource(R.string.settings_sources)) {
                health.entries.sortedBy { it.key.name }.forEach { (id, snapshot) ->
                    SourceRow(
                        id = id,
                        snapshot = snapshot,
                        onReset = { viewModel.resetSource(id) },
                    )
                    HorizontalDivider()
                }
                if (health.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_sources_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                TextButton(onClick = viewModel::pruneCache) {
                    Text(stringResource(R.string.action_prune_cache))
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SourceRow(
    id: LookupSourceId,
    snapshot: app.callerface.core.lookup.HealthSnapshot,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = id.name.lowercase().replace('_', ' '),
                style = MaterialTheme.typography.bodyLarge,
            )
            val detail = when {
                snapshot.isOpen -> stringResource(R.string.source_circuit_open)
                snapshot.consecutiveFailures > 0 -> stringResource(
                    R.string.source_failures,
                    snapshot.consecutiveFailures,
                )
                else -> stringResource(R.string.source_healthy)
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (snapshot.isOpen) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        TextButton(onClick = onReset) {
            Text(stringResource(R.string.action_reset))
        }
    }
}
