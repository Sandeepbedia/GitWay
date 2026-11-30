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
package com.io.git.way.domain.model

/** A user-supplied, OpenAI-chat-completions-compatible AI provider. GitWay never ships its own key or endpoint. */
data class AiProviderConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    /** Extra header lines in "Name: Value" form, one per line — for gateways that need more than Bearer auth. */
    val extraHeaders: String = "",
    /** When true, the agent commits/branches/opens PRs without asking first. Off by default. */
    val autoApply: Boolean = false
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()
}

enum class AgentRole { USER, ASSISTANT, TOOL, SYSTEM }

/** One requested function call inside an assistant turn, OpenAI tool-calling shape. */
data class AgentToolCall(
    val id: String,
    val name: String,
    /** Raw JSON object string, exactly as the model produced it. */
    val argumentsJson: String
)

/** One turn in the agent conversation, rendered as a chat bubble (TOOL turns render as a collapsed trace line). */
data class AgentMessage(
    val role: AgentRole,
    val content: String,
    val toolCalls: List<AgentToolCall> = emptyList(),
    /** Set on a TOOL-role message: which call this is the result of. */
    val toolCallId: String? = null,
    val toolName: String? = null,
    val isError: Boolean = false
)

/** A sensitive tool call (writes/deletes/branches/PRs/issues) waiting for the user's go-ahead. */
data class PendingAgentAction(
    val toolCall: AgentToolCall,
    /** Short, human-readable summary shown on the approval card, e.g. "Create app/src/.../Foo.kt (42 lines)". */
    val summary: String,
    /** Optional longer preview — new file content, a diff-ish snippet, commit message, etc. */
    val detail: String? = null
)

/** GitHub token scopes GitWay's AI agent can exercise, each tied to the PAT the person already connected. */
enum class AgentTokenScope(val scopeId: String, val label: String) {
    REPO("repo", "Full control of private repositories (read + write code, branches, commits)"),
    WORKFLOW("workflow", "Update GitHub Actions workflow files (.github/workflows/**)"),
    DELETE_REPO("delete_repo", "Delete repositories"),
    GIST("gist", "Create gists"),
    NOTIFICATIONS("notifications", "Read/manage notifications"),
    READ_ORG("read:org", "Read org membership/teams (orgs' repos)"),
    ADMIN_REPO_HOOK("admin:repo_hook", "Manage webhooks")
}
