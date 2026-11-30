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
package com.io.git.way.domain.agent

import com.io.git.way.data.remote.AiProviderClient
import com.io.git.way.domain.model.AgentMessage
import com.io.git.way.domain.model.AgentRole
import com.io.git.way.domain.model.AgentToolCall
import com.io.git.way.domain.model.AiProviderConfig
import com.io.git.way.domain.model.GitRepository
import com.io.git.way.domain.model.PendingAgentAction
import com.io.git.way.domain.repository.GitHubRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Drives one "vibe coding" conversation against a single repository with full read/write access to it. */
class CodeAgentEngine(
    gitHubRepository: GitHubRepository,
    repo: GitRepository,
    branchProvider: () -> String?,
    private val configProvider: () -> AiProviderConfig
) {
    private val client = AiProviderClient()
    private val tools = AgentToolCatalog.all()
    private val executor = AgentToolExecutor(gitHubRepository, repo, branchProvider)

    private val _messages = MutableStateFlow<List<AgentMessage>>(listOf(systemMessage(repo, branchProvider)))
    val messages: StateFlow<List<AgentMessage>> = _messages

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy

    private val _pendingAction = MutableStateFlow<PendingAgentAction?>(null)
    val pendingAction: StateFlow<PendingAgentAction?> = _pendingAction

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /** Tool calls already approved this turn (by id) so the loop can resume past them after [approvePending]. */
    private var approvedCallIds = mutableSetOf<String>()
    private var lastAssistantToolCalls: List<AgentToolCall> = emptyList()

    fun clearError() {
        _error.value = null
    }

    fun reset(repo: GitRepository, branchProvider: () -> String?) {
        _messages.value = listOf(systemMessage(repo, branchProvider))
        _pendingAction.value = null
        _error.value = null
        approvedCallIds.clear()
    }

    suspend fun send(userText: String) {
        if (userText.isBlank() || _isBusy.value) return
        val config = configProvider()
        if (!config.isConfigured) {
            _error.value = "Set up your AI provider first (base URL, API key, model) in Agent settings."
            return
        }
        _messages.update { it + AgentMessage(AgentRole.USER, userText.trim()) }
        runLoop(config)
    }

    /** The person approved the pending sensitive action — run it and continue the loop. */
    suspend fun approvePending() {
        val pending = _pendingAction.value ?: return
        _pendingAction.value = null
        approvedCallIds += pending.toolCall.id
        runToolsAndContinue(lastAssistantToolCalls, configProvider())
    }

    /** The person rejected the pending action — tell the model so it can adapt instead of silently retrying forever. */
    suspend fun rejectPending() {
        val pending = _pendingAction.value ?: return
        _pendingAction.value = null
        _messages.update {
            it + AgentMessage(
                role = AgentRole.TOOL,
                content = "The user declined this action. Do not repeat it; ask the user what they'd like instead or proceed with the rest of the plan.",
                toolCallId = pending.toolCall.id,
                toolName = pending.toolCall.name
            )
        }
        runLoop(configProvider())
    }

    private suspend fun runLoop(config: AiProviderConfig, depth: Int = 0) {
        if (depth >= MAX_TURNS) {
            _messages.update { it + AgentMessage(AgentRole.ASSISTANT, "Stopping after $MAX_TURNS tool turns — ask me to continue if there's more to do.") }
            return
        }
        _isBusy.value = true
        _error.value = null
        try {
            val result = client.chatCompletion(config, _messages.value, tools)
            if (result.toolCalls.isEmpty()) {
                _messages.update { it + AgentMessage(AgentRole.ASSISTANT, result.content.ifBlank { "(no response)" }) }
                _isBusy.value = false
                return
            }
            _messages.update { it + AgentMessage(AgentRole.ASSISTANT, result.content, toolCalls = result.toolCalls) }
            lastAssistantToolCalls = result.toolCalls
            runToolsAndContinue(result.toolCalls, config, depth)
        } catch (e: Exception) {
            _isBusy.value = false
            _error.value = e.message ?: "The AI provider request failed."
        }
    }

    private suspend fun runToolsAndContinue(toolCalls: List<AgentToolCall>, config: AiProviderConfig, depth: Int = 0) {
        _isBusy.value = true
        for (call in toolCalls) {
            val args = parseToolArgs(call.argumentsJson)
            val alreadyApproved = call.id in approvedCallIds
            val autoApply = config.autoApply
            if (executor.isSensitive(call.name) && !alreadyApproved && !autoApply) {
                _pendingAction.value = executor.describeForApproval(call.name, args).copy(
                    toolCall = call
                )
                _isBusy.value = false
                return // wait for approvePending()/rejectPending()
            }
            val resultText = runCatching { executor.execute(call.name, args) }
                .getOrElse { "Error running ${call.name}: ${it.message}" }
            _messages.update {
                it + AgentMessage(
                    role = AgentRole.TOOL,
                    content = resultText,
                    toolCallId = call.id,
                    toolName = call.name,
                    isError = resultText.startsWith("Error")
                )
            }
        }
        approvedCallIds.removeAll(toolCalls.map { it.id }.toSet())
        _isBusy.value = false
        runLoop(config, depth + 1)
    }

    companion object {
        private const val MAX_TURNS = 10

        private fun systemMessage(repo: GitRepository, branchProvider: () -> String?): AgentMessage = AgentMessage(
            role = AgentRole.SYSTEM,
            content = """
                You are GitWay's coding agent, working directly against one GitHub repository through tools —
                there is no local checkout, every read and write happens straight against GitHub via the API.
                Repository: ${repo.fullName} (default branch: ${repo.defaultBranch}). Current branch: ${branchProvider() ?: repo.defaultBranch}.
                Rules:
                - Explore before you edit: list_repository_files and read_file the relevant files before writing.
                - write_file always takes the file's COMPLETE new contents, never a diff or a patch.
                - Keep changes scoped to what the user asked for. Explain what you changed and why, briefly.
                - Writes, deletes, branch creation, pull requests and issues require the user's approval unless
                  they've turned on auto-apply — treat a pending approval as normal, not an error.
                - If a task needs several files, do them one write_file call at a time so each commit stays reviewable.
            """.trimIndent()
        )
    }
}
