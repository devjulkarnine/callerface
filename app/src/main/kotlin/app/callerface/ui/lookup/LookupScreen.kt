package app.callerface.ui.lookup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.callerface.R
import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.NameSource
import app.callerface.core.model.SpamVerdict
import app.callerface.phone.ui.describeSource
import app.callerface.phone.ui.display
import app.callerface.ui.components.GeneratedAvatar
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/**
 * The number search screen.
 *
 * This is the screen the user opens most, so it is built around one action: type a
 * number, get an answer. The card shows the name, the photo, the verdict and the
 * provenance of every piece of information.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookupScreen(
    viewModel: LookupViewModel = hiltViewModel(),
    initialNumber: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(initialNumber) {
        if (!initialNumber.isNullOrBlank()) {
            viewModel.onQueryChange(initialNumber)
            viewModel.search(initialNumber)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.lookup_title)) },
            actions = {
                IconButton(onClick = { viewModel.search() }) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_refresh))
                }
            },
        )

        OutlinedTextField(
            value = query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            placeholder = { Text(stringResource(R.string.lookup_hint)) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.clear() }) {
                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Search,
            ),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    viewModel.search()
                },
            ),
            shape = MaterialTheme.shapes.large,
        )

        message?.let { text ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = viewModel::clearMessage) {
                    Text(stringResource(R.string.action_dismiss))
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        when (val current = state) {
            LookupUiState.Idle -> HintCard()
            LookupUiState.Empty -> HintCard()
            is LookupUiState.Loading -> LoadingCard(current.number)
            is LookupUiState.Failed -> ErrorCard(current.number, current.reason) {
                viewModel.search(current.number)
            }
            is LookupUiState.Result -> IdentityCard(
                identity = current.identity,
                isFromCache = current.isFromCache,
                error = current.error,
                onRefresh = { viewModel.search(current.number) },
                onBlock = viewModel::blockCurrent,
            )
        }
    }
}

@Composable
private fun HintCard() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(48.dp))
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.lookup_hint_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.lookup_hint_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LoadingCard(number: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        Text(number, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ErrorCard(number: String, reason: String, onRetry: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(number, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(reason, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}

@Composable
private fun IdentityCard(
    identity: CallerIdentity,
    isFromCache: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onBlock: () -> Unit,
) {
    val context = LocalContext.current
    val accent = verdictColor(identity.spamVerdict)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AvatarSlot(identity)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = identity.displayName?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.lookup_no_name),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = identity.number,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (identity.isVerified) {
                            Spacer(Modifier.height(4.dp))
                            AssistChip(
                                onClick = {},
                                enabled = false,
                                label = { Text(stringResource(R.string.card_verified)) },
                                colors = AssistChipDefaults.assistChipColors(
                                    disabledLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                VerdictBanner(identity.spamVerdict, accent)

                Spacer(Modifier.height(12.dp))

                DetailRow(stringResource(R.string.detail_verdict), identity.spamVerdict.display())
                DetailRow(stringResource(R.string.detail_source), identity.describeSource())
                identity.category?.let { DetailRow(stringResource(R.string.detail_category), it) }
                identity.carrier?.let { DetailRow(stringResource(R.string.detail_carrier), it) }
                identity.location?.let { DetailRow(stringResource(R.string.detail_location), it) }
                if (identity.reportCount > 0) {
                    DetailRow(
                        stringResource(R.string.detail_reports),
                        stringResource(R.string.reports_value, identity.reportCount),
                    )
                }
                DetailRow(
                    stringResource(R.string.detail_provider),
                    identity.source.name.lowercase().replace('_', ' '),
                )

                if (error != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.card_live_failed, error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (isFromCache) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.card_cached),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_refresh))
            }
            OutlinedButton(onClick = onBlock) {
                Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_block))
            }
        }
    }
}

/** Shows the real photo when one is known, otherwise the generated avatar. */
@Composable
private fun AvatarSlot(identity: CallerIdentity) {
    val context = LocalContext.current
    val photoUrl = identity.photoUrl

    if (photoUrl.isNullOrBlank() && identity.localPhotoPath.isNullOrBlank()) {
        GeneratedAvatar(
            seed = identity.number.hashCode(),
            label = identity.displayName,
            size = 72.dp,
        )
        return
    }

    val model = photoUrl?.takeIf { it.isNotBlank() }
        ?: identity.localPhotoPath?.let { java.io.File(it) }

    AsyncImage(
        model = ImageRequest.Builder(context)
            .data(model)
            .build(),
        contentDescription = identity.displayName,
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun VerdictBanner(verdict: SpamVerdict, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = verdict.display(),
            color = color,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.width(120.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun verdictColor(verdict: SpamVerdict): Color = when (verdict) {
    SpamVerdict.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    SpamVerdict.SAFE -> Color(0xFF30A46C)
    SpamVerdict.SUSPICIOUS -> Color(0xFFFFC53D)
    SpamVerdict.SPAM -> Color(0xFFF76B15)
    SpamVerdict.SCAM -> Color(0xFFE5484D)
    SpamVerdict.HARASSMENT -> Color(0xFFD6409F)
}
