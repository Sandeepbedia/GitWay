/*
 * GitWay — an Android client for GitHub.
 *
 * This file is part of GitWay. GitWay is free software: you can redistribute it
 * and/or modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the License,
 * or (at your option) any later version.
 *
 * GitWay is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 *
 * You should have received a copy of the GNU General Public License along with
 * GitWay. If not, see <https://www.gnu.org/licenses/>.
 */
package com.io.git.way.ui.screens.agent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.io.git.way.domain.model.AgentRole
import com.io.git.way.domain.model.AiProviderConfig
import com.io.git.way.domain.model.GitRepository
import com.io.git.way.domain.repository.GitHubRepository
import com.io.git.way.data.local.AiAgentConfigManager
import com.io.git.way.ui.theme.GlassCard
import com.io.git.way.ui.theme.GlassPrimaryButton
import com.io.git.way.ui.theme.GlassScaffold
import com.io.git.way.ui.theme.GlassSecondaryButton
import com.io.git.way.ui.theme.RepoDanger
import com.io.git.way.ui.theme.RepoPurple
import com.io.git.way.ui.theme.RepoSuccess

@Composable
fun AiAgentScreen(
    gitHubRepository: GitHubRepository,
    configManager: AiAgentConfigManager,
    repo: GitRepository,
    initialBranch: String?,
    onBack: () -> Unit
) {
    val viewModel: AiAgentViewModel = viewModel(
        factory = AiAgentViewModel.Factory(gitHubRepository, configManager, repo, initialBranch)
    )
    val state by viewModel.state.collectAsState()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }

    GlassScaffold(
        title = "AI Agent",
        subtitle = "${repo.fullName} · ${state.selectedBranch ?: repo.defaultBranch}",
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
        actions = {
            if (state.branches.size > 1) {
                var showBranchMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showBranchMenu = true }) {
                        Icon(Icons.Filled.AccountTree, contentDescription = "Branch: ${state.selectedBranch ?: repo.defaultBranch}")
                    }
                    DropdownMenu(expanded = showBranchMenu, onDismissRequest = { showBranchMenu = false }) {
                        state.branches.forEach { branch ->
                            DropdownMenuItem(
                                text = { Text(branch) },
                                onClick = {
                                    showBranchMenu = false
                                    viewModel.selectBranch(branch)
                                    viewModel.newConversation()
                                }
                            )
                        }
                    }
                }
            }
            IconButton(onClick = { viewModel.newConversation() }) {
                Icon(Icons.Filled.RestartAlt, contentDescription = "New conversation")
            }
            IconButton(onClick = { viewModel.openSettings() }) {
                Icon(Icons.Filled.Settings, contentDescription = "Agent settings")
            }
        },
        bottomBar = {
            Column(Modifier.imePadding().navigationBarsPadding()) {
                state.pendingAction?.let { pending ->
                    ApprovalCard(
                        summary = pending.summary,
                        detail = pending.detail,
                        onApprove = { viewModel.approvePending() },
                        onReject = { viewModel.rejectPending() }
                    )
                }
                state.error?.let { error ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = RepoDanger, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(error, color = RepoDanger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.clearError() }) { Text("Dismiss") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Tell the agent what to build or fix…") },
                        enabled = !state.isBusy && state.pendingAction == null,
                        maxLines = 5
                    )
                    val canSend = input.isNotBlank() && !state.isBusy && state.pendingAction == null
                    IconButton(
                        onClick = {
                            viewModel.send(input)
                            input = ""
                        },
                        enabled = canSend
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = if (canSend) RepoPurple else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f))
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (!state.config.isConfigured) {
            NotConfiguredBody(modifier = Modifier.padding(padding), onOpenSettings = { viewModel.openSettings() })
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.messages.filter { it.role != AgentRole.SYSTEM }) { message ->
                    AgentMessageBubble(role = message.role, content = message.content, toolName = message.toolName, isError = message.isError, hasToolCalls = message.toolCalls.isNotEmpty())
                }
                if (state.isBusy) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Working…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    if (state.showSettings) {
        AgentSettingsDialog(
            initial = state.config,
            isTesting = state.isTestingConnection,
            testResult = state.connectionTestResult,
            onTest = { viewModel.testConnection(it) },
            onSave = { viewModel.saveConfig(it) },
            onDismiss = { viewModel.dismissSettings() }
        )
    }
}

@Composable
private fun NotConfiguredBody(modifier: Modifier = Modifier, onOpenSettings: () -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = RepoPurple, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text("Connect your own AI provider", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "GitWay doesn't ship a built-in AI key. Add your own OpenAI-compatible endpoint, API key and model — the agent will use your GitHub token to read and write this repository directly.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
        )
        Spacer(Modifier.height(16.dp))
        GlassPrimaryButton(text = "Set up AI provider", onClick = onOpenSettings, modifier = Modifier.width(220.dp))
    }
}

@Composable
private fun AgentMessageBubble(
    role: AgentRole,
    content: String,
    toolName: String?,
    isError: Boolean,
    hasToolCalls: Boolean
) {
    when (role) {
        AgentRole.TOOL -> {
            GlassCard(padding = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        Icons.Filled.Build,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = if (isError) RepoDanger else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                    Text(
                        toolName ?: "tool",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isError) RepoDanger else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    content.take(600),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                )
            }
        }
        AgentRole.USER -> {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .padding(2.dp)
                ) {
                    GlassCard(padding = 12.dp) {
                        Text(content, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        else -> {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                Box(modifier = Modifier.fillMaxWidth(0.9f)) {
                    GlassCard(padding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp), tint = RepoPurple)
                            Text("Agent", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = RepoPurple)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            content.ifBlank { if (hasToolCalls) "Working on it…" else "(no response)" },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalCard(summary: String, detail: String?, onApprove: () -> Unit, onReject: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), padding = 14.dp) {
        Text("Approval needed", fontWeight = FontWeight.SemiBold, color = RepoPurple, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        Text(summary, style = MaterialTheme.typography.bodyMedium)
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                detail.take(1200),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                maxLines = 10
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassSecondaryButton(text = "Reject", onClick = onReject, modifier = Modifier.weight(1f), leadingIcon = { Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp)) })
            GlassPrimaryButton(text = "Approve & run", onClick = onApprove, modifier = Modifier.weight(1f), leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp)) })
        }
    }
}

@Composable
private fun AgentSettingsDialog(
    initial: AiProviderConfig,
    isTesting: Boolean,
    testResult: String?,
    onTest: (AiProviderConfig) -> Unit,
    onSave: (AiProviderConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var model by remember { mutableStateOf(initial.model) }
    var extraHeaders by remember { mutableStateOf(initial.extraHeaders) }
    var autoApply by remember { mutableStateOf(initial.autoApply) }
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI provider") },
        text = {
            Column {
                Text(
                    "Bring your own OpenAI-chat-completions-compatible provider (OpenAI, Azure OpenAI, OpenRouter, a local gateway, etc). Nothing is stored or sent anywhere except directly to this endpoint.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    placeholder = { Text("https://api.openai.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model") },
                    placeholder = { Text("gpt-4.1, claude-sonnet-4-6, …") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = extraHeaders,
                    onValueChange = { extraHeaders = it },
                    label = { Text("Extra headers (optional)") },
                    placeholder = { Text("Name: Value, one per line") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto-apply changes", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Let the agent write, delete, branch, open PRs/issues without asking each time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                        )
                    }
                    Switch(checked = autoApply, onCheckedChange = { autoApply = it })
                }
                testResult?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("✓")) RepoSuccess else RepoDanger)
                }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { onTest(AiProviderConfig(baseUrl, apiKey, model, extraHeaders, autoApply)) },
                    enabled = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank() && !isTesting
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Test connection")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(AiProviderConfig(baseUrl, apiKey, model, extraHeaders, autoApply)) },
                enabled = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
