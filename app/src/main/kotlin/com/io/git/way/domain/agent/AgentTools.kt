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

import com.io.git.way.data.remote.AgentToolSpec
import com.io.git.way.domain.model.AgentToolCall
import com.io.git.way.domain.model.ChangeType
import com.io.git.way.domain.model.FileChange
import com.io.git.way.domain.model.GitRepository
import com.io.git.way.domain.model.PendingAgentAction
import com.io.git.way.domain.repository.GitHubRepository
import org.json.JSONObject

/** Every tool name the agent is allowed to call, and whether calling it needs the person's go-ahead first. */
object AgentToolNames {
    const val LIST_FILES = "list_repository_files"
    const val READ_FILE = "read_file"
    const val SEARCH_CODE = "search_code"
    const val WRITE_FILE = "write_file"
    const val DELETE_FILE = "delete_file"
    const val LIST_BRANCHES = "list_branches"
    const val CREATE_BRANCH = "create_branch"
    const val GET_COMMIT_HISTORY = "get_commit_history"
    const val CREATE_PULL_REQUEST = "create_pull_request"
    const val CREATE_ISSUE = "create_issue"

    /** Writes, deletes, branches, PRs and issues change the repo or open something public — always confirmed
     *  unless the person has turned on auto-apply. Reads never need confirmation. */
    val SENSITIVE = setOf(WRITE_FILE, DELETE_FILE, CREATE_BRANCH, CREATE_PULL_REQUEST, CREATE_ISSUE)
}

/** Builds the OpenAI-style tool specs sent to the model on every turn. */
object AgentToolCatalog {

    fun all(): List<AgentToolSpec> = listOf(
        AgentToolSpec(
            name = AgentToolNames.LIST_FILES,
            description = "List every file path in the repository's current branch, optionally filtered by a path prefix (a folder). Use this first to see the project layout.",
            parametersJson = """{"type":"object","properties":{"path_prefix":{"type":"string","description":"Only list paths under this folder, e.g. \"app/src/main/kotlin\". Empty or omitted lists the whole repo."}},"required":[]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.READ_FILE,
            description = "Read a text file's full contents from the repository at its current branch head.",
            parametersJson = """{"type":"object","properties":{"path":{"type":"string","description":"Repo-relative file path, e.g. app/src/main/kotlin/com/example/Foo.kt"}},"required":["path"]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.SEARCH_CODE,
            description = "Search the repository's code on GitHub for a string or identifier (GitHub code search syntax).",
            parametersJson = """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.WRITE_FILE,
            description = "Create or fully overwrite one text file and commit it directly to the current branch. Always pass the file's COMPLETE new contents, not a diff/patch.",
            parametersJson = """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string","description":"Full file contents (UTF-8 text)."},"commit_message":{"type":"string"}},"required":["path","content","commit_message"]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.DELETE_FILE,
            description = "Delete one file and commit the removal to the current branch.",
            parametersJson = """{"type":"object","properties":{"path":{"type":"string"},"commit_message":{"type":"string"}},"required":["path","commit_message"]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.LIST_BRANCHES,
            description = "List every branch in the repository.",
            parametersJson = """{"type":"object","properties":{},"required":[]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.CREATE_BRANCH,
            description = "Create a new branch from an existing one (defaults to the current branch).",
            parametersJson = """{"type":"object","properties":{"new_branch":{"type":"string"},"from_branch":{"type":"string"}},"required":["new_branch"]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.GET_COMMIT_HISTORY,
            description = "List recent commits on the current branch (message, author, sha, date).",
            parametersJson = """{"type":"object","properties":{"limit":{"type":"integer","description":"Max commits to return, default 15."}},"required":[]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.CREATE_PULL_REQUEST,
            description = "Open a pull request from one branch into another.",
            parametersJson = """{"type":"object","properties":{"title":{"type":"string"},"head_branch":{"type":"string"},"base_branch":{"type":"string"},"body":{"type":"string"}},"required":["title","head_branch","base_branch"]}"""
        ),
        AgentToolSpec(
            name = AgentToolNames.CREATE_ISSUE,
            description = "Open a new GitHub issue on this repository.",
            parametersJson = """{"type":"object","properties":{"title":{"type":"string"},"body":{"type":"string"}},"required":["title"]}"""
        )
    )
}

/** Executes one model-requested tool call against the real repository via the existing [GitHubRepository]. */
class AgentToolExecutor(
    private val gitHubRepository: GitHubRepository,
    private val repo: GitRepository,
    private val branchProvider: () -> String?
) {

    private val branch: String get() = branchProvider() ?: repo.defaultBranch

    /** True when this call needs the person's approval before [execute] should run it. */
    fun isSensitive(toolName: String): Boolean = toolName in AgentToolNames.SENSITIVE

    /** Builds the approval-card summary for a sensitive call — never executes anything. */
    fun describeForApproval(name: String, args: JSONObject): PendingAgentAction {
        val summary = when (name) {
            AgentToolNames.WRITE_FILE -> {
                val path = args.optString("path")
                val lines = args.optString("content").lines().size
                "Write \"$path\" ($lines line(s)) to branch \"$branch\""
            }
            AgentToolNames.DELETE_FILE -> "Delete \"${args.optString("path")}\" from branch \"$branch\""
            AgentToolNames.CREATE_BRANCH -> "Create branch \"${args.optString("new_branch")}\" from \"${args.optString("from_branch", branch)}\""
            AgentToolNames.CREATE_PULL_REQUEST -> "Open PR \"${args.optString("title")}\": ${args.optString("head_branch")} → ${args.optString("base_branch")}"
            AgentToolNames.CREATE_ISSUE -> "Open issue \"${args.optString("title")}\""
            else -> "$name(${args})"
        }
        val detail = when (name) {
            AgentToolNames.WRITE_FILE -> args.optString("content")
            AgentToolNames.CREATE_PULL_REQUEST -> args.optString("body").ifBlank { null }
            AgentToolNames.CREATE_ISSUE -> args.optString("body").ifBlank { null }
            else -> null
        }
        return PendingAgentAction(
            toolCall = AgentToolCall(id = "", name = name, argumentsJson = args.toString()),
            summary = summary,
            detail = detail
        )
    }

    /** Runs the tool call and returns the text to feed back to the model as the tool-role result. */
    suspend fun execute(name: String, args: JSONObject): String = when (name) {
        AgentToolNames.LIST_FILES -> listFiles(args.optString("path_prefix", ""))
        AgentToolNames.READ_FILE -> readFile(args.optString("path"))
        AgentToolNames.SEARCH_CODE -> searchCode(args.optString("query"))
        AgentToolNames.WRITE_FILE -> writeFile(args.optString("path"), args.optString("content"), args.optString("commit_message", "Agent: update ${args.optString("path")}"))
        AgentToolNames.DELETE_FILE -> deleteFile(args.optString("path"), args.optString("commit_message", "Agent: delete ${args.optString("path")}"))
        AgentToolNames.LIST_BRANCHES -> listBranches()
        AgentToolNames.CREATE_BRANCH -> createBranch(args.optString("new_branch"), args.optString("from_branch", branch))
        AgentToolNames.GET_COMMIT_HISTORY -> commitHistory(args.optInt("limit", 15))
        AgentToolNames.CREATE_PULL_REQUEST -> createPullRequest(
            title = args.optString("title"),
            head = args.optString("head_branch"),
            base = args.optString("base_branch"),
            body = args.optString("body", "")
        )
        AgentToolNames.CREATE_ISSUE -> createIssue(args.optString("title"), args.optString("body", ""))
        else -> "Error: unknown tool \"$name\"."
    }

    private suspend fun listFiles(prefix: String): String {
        val result = gitHubRepository.getRepositoryTreeDetailed(repo, branch)
        return result.fold(
            onSuccess = { tree ->
                val filtered = tree.keys.filter { prefix.isBlank() || it.startsWith(prefix) }.sorted()
                if (filtered.isEmpty()) "No files found under \"$prefix\"." else filtered.joinToString("\n")
            },
            onFailure = { "Error listing files: ${it.message}" }
        )
    }

    private suspend fun readFile(path: String): String {
        if (path.isBlank()) return "Error: \"path\" is required."
        val tree = gitHubRepository.getRepositoryTreeDetailed(repo, branch).getOrElse { return "Error reading tree: ${it.message}" }
        val entry = tree[path] ?: return "Error: \"$path\" doesn't exist on branch \"$branch\"."
        val bytes = gitHubRepository.getFileContent(repo, entry.sha).getOrElse { return "Error reading \"$path\": ${it.message}" }
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
            ?: return "\"$path\" looks like a binary file (${bytes.size} bytes) — can't read it as text."
        return if (text.length > MAX_READ_CHARS) {
            text.take(MAX_READ_CHARS) + "\n\n…(truncated — file has ${text.length} characters total)"
        } else text
    }

    private suspend fun searchCode(query: String): String {
        if (query.isBlank()) return "Error: \"query\" is required."
        return gitHubRepository.searchCode(query, repo.owner, repo.name).fold(
            onSuccess = { results ->
                if (results.isEmpty()) "No matches." else results.joinToString("\n") { "${it.path}" }
            },
            onFailure = { "Error searching code: ${it.message}" }
        )
    }

    private suspend fun writeFile(path: String, content: String, message: String): String {
        if (path.isBlank()) return "Error: \"path\" is required."
        val tree = gitHubRepository.getRepositoryTreeDetailed(repo, branch).getOrNull().orEmpty()
        val changeType = if (tree.containsKey(path)) ChangeType.MODIFIED else ChangeType.ADDED
        val bytes = content.toByteArray(Charsets.UTF_8)
        return gitHubRepository.syncChanges(
            repo = repo,
            changes = listOf(FileChange(fileName = path.substringAfterLast('/'), filePath = path, type = changeType)),
            commitMessage = message,
            targetBranch = branch,
            readFileBytes = { bytes },
            onProgress = { _, _, _, _ -> }
        ).fold(
            onSuccess = { sha -> "Committed \"$path\" to \"$branch\" (commit $sha)." },
            onFailure = { "Error writing \"$path\": ${it.message}" }
        )
    }

    private suspend fun deleteFile(path: String, message: String): String {
        if (path.isBlank()) return "Error: \"path\" is required."
        return gitHubRepository.syncChanges(
            repo = repo,
            changes = listOf(FileChange(fileName = path.substringAfterLast('/'), filePath = path, type = ChangeType.REMOVED)),
            commitMessage = message,
            targetBranch = branch,
            readFileBytes = { ByteArray(0) },
            onProgress = { _, _, _, _ -> }
        ).fold(
            onSuccess = { sha -> "Deleted \"$path\" from \"$branch\" (commit $sha)." },
            onFailure = { "Error deleting \"$path\": ${it.message}" }
        )
    }

    private suspend fun listBranches(): String =
        gitHubRepository.listBranches(repo).fold(
            onSuccess = { it.joinToString("\n") },
            onFailure = { "Error listing branches: ${it.message}" }
        )

    private suspend fun createBranch(newBranch: String, fromBranch: String): String {
        if (newBranch.isBlank()) return "Error: \"new_branch\" is required."
        return gitHubRepository.createBranch(repo, newBranch, fromBranch).fold(
            onSuccess = { "Created branch \"$newBranch\" from \"$fromBranch\"." },
            onFailure = { "Error creating branch: ${it.message}" }
        )
    }

    private suspend fun commitHistory(limit: Int): String =
        gitHubRepository.getCommitHistory(repo, branch).fold(
            onSuccess = { commits -> commits.take(limit.coerceIn(1, 50)).joinToString("\n") { "${it.sha.take(7)}  ${it.message.lineSequence().first()}" } },
            onFailure = { "Error loading commit history: ${it.message}" }
        )

    private suspend fun createPullRequest(title: String, head: String, base: String, body: String): String {
        if (title.isBlank() || head.isBlank() || base.isBlank()) return "Error: title, head_branch and base_branch are required."
        return gitHubRepository.createPullRequest(repo, title, head, base, body.ifBlank { null }).fold(
            onSuccess = { pr -> "Opened PR #${pr.number}: ${pr.htmlUrl}" },
            onFailure = { "Error creating PR: ${it.message}" }
        )
    }

    private suspend fun createIssue(title: String, body: String): String {
        if (title.isBlank()) return "Error: \"title\" is required."
        return gitHubRepository.createIssue(repo, title, body.ifBlank { null }).fold(
            onSuccess = { issue -> "Opened issue #${issue.number}: ${issue.htmlUrl}" },
            onFailure = { "Error creating issue: ${it.message}" }
        )
    }

    private companion object {
        const val MAX_READ_CHARS = 60_000
    }
}

/** Parses a tool call's raw JSON arguments, tolerating an empty/blank string. */
fun parseToolArgs(raw: String): JSONObject = runCatching {
    if (raw.isBlank()) JSONObject() else JSONObject(raw)
}.getOrDefault(JSONObject())
