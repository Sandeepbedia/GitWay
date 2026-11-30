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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.io.git.way.data.local.AiAgentConfigManager
import com.io.git.way.data.remote.AiProviderClient
import com.io.git.way.domain.agent.CodeAgentEngine
import com.io.git.way.domain.model.AgentMessage
import com.io.git.way.domain.model.AiProviderConfig
import com.io.git.way.domain.model.GitRepository
import com.io.git.way.domain.model.PendingAgentAction
import com.io.git.way.domain.repository.GitHubRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AiAgentUiState(
    val messages: List<AgentMessage> = emptyList(),
    val isBusy: Boolean = false,
    val pendingAction: PendingAgentAction? = null,
    val error: String? = null,
    val config: AiProviderConfig = AiProviderConfig(),
    val branches: List<String> = emptyList(),
    val selectedBranch: String? = null,
    val showSettings: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionTestResult: String? = null
)

class AiAgentViewModel(
    private val gitHubRepository: GitHubRepository,
    private val configManager: AiAgentConfigManager,
    private val repo: GitRepository,
    initialBranch: String?
) : ViewModel() {

    private var selectedBranch: String? = initialBranch
    private var engine = CodeAgentEngine(gitHubRepository, repo, { selectedBranch }, { configManager.getConfig() })
    private val testClient = AiProviderClient()

    private val _extra = MutableStateFlow(
        AiAgentUiState(
            config = configManager.getConfig(),
            selectedBranch = initialBranch
        )
    )

    val state: StateFlow<AiAgentUiState> = combine(
        engine.messages, engine.isBusy, engine.pendingAction, engine.error, _extra
    ) { messages, isBusy, pendingAction, error, extra ->
        extra.copy(messages = messages, isBusy = isBusy, pendingAction = pendingAction, error = error ?: extra.error)
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, _extra.value)

    init {
        viewModelScope.launch {
            gitHubRepository.listBranches(repo).onSuccess { branches ->
                _extra.update { it.copy(branches = branches) }
            }
        }
    }

    fun send(text: String) {
        viewModelScope.launch { engine.send(text) }
    }

    fun approvePending() {
        viewModelScope.launch { engine.approvePending() }
    }

    fun rejectPending() {
        viewModelScope.launch { engine.rejectPending() }
    }

    fun clearError() {
        engine.clearError()
        _extra.update { it.copy(error = null) }
    }

    fun selectBranch(branch: String) {
        selectedBranch = branch
        _extra.update { it.copy(selectedBranch = branch) }
    }

    fun newConversation() {
        engine.reset(repo, { selectedBranch })
    }

    fun openSettings() {
        _extra.update { it.copy(showSettings = true, config = configManager.getConfig(), connectionTestResult = null) }
    }

    fun dismissSettings() {
        _extra.update { it.copy(showSettings = false) }
    }

    fun saveConfig(config: AiProviderConfig) {
        configManager.saveConfig(config)
        _extra.update { it.copy(config = config, showSettings = false, connectionTestResult = null) }
    }

    fun testConnection(config: AiProviderConfig) {
        _extra.update { it.copy(isTestingConnection = true, connectionTestResult = null) }
        viewModelScope.launch {
            testClient.testConnection(config)
                .onSuccess { reply -> _extra.update { it.copy(isTestingConnection = false, connectionTestResult = "✓ Connected — reply: ${reply.take(120)}") } }
                .onFailure { e -> _extra.update { it.copy(isTestingConnection = false, connectionTestResult = "✗ ${e.message}") } }
        }
    }

    private fun MutableStateFlow<AiAgentUiState>.update(block: (AiAgentUiState) -> AiAgentUiState) {
        value = block(value)
    }

    class Factory(
        private val gitHubRepository: GitHubRepository,
        private val configManager: AiAgentConfigManager,
        private val repo: GitRepository,
        private val initialBranch: String?
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AiAgentViewModel(gitHubRepository, configManager, repo, initialBranch) as T
    }
}
