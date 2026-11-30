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
package com.io.git.way.data.remote

import com.io.git.way.domain.model.AgentMessage
import com.io.git.way.domain.model.AgentRole
import com.io.git.way.domain.model.AgentToolCall
import com.io.git.way.domain.model.AiProviderConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One tool definition, OpenAI "function" shape: {type: "function", function: {name, description, parameters}}. */
data class AgentToolSpec(val name: String, val description: String, val parametersJson: String)

/** What the model returned for one turn. */
data class AiCompletionResult(
    val content: String,
    val toolCalls: List<AgentToolCall>
)

/**
 * Talks to whatever OpenAI-chat-completions-compatible endpoint the person configured —
 * their own provider, their own key. GitWay ships no default endpoint and no embedded key;
 * every request goes straight to [AiProviderConfig.baseUrl] with the person's own credentials.
 */
class AiProviderClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun chatCompletion(
        config: AiProviderConfig,
        messages: List<AgentMessage>,
        tools: List<AgentToolSpec>,
        temperature: Double = 0.2
    ): AiCompletionResult = withContext(Dispatchers.IO) {
        if (!config.isConfigured) throw IOException("AI provider isn't configured yet — set base URL, API key and model first.")

        val url = resolveChatCompletionsUrl(config.baseUrl)

        val body = JSONObject().apply {
            put("model", config.model)
            put("temperature", temperature)
            put("messages", messagesToJson(messages))
            if (tools.isNotEmpty()) {
                put("tools", JSONArray().apply {
                    tools.forEach { tool ->
                        put(JSONObject().apply {
                            put("type", "function")
                            put("function", JSONObject().apply {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", JSONObject(tool.parametersJson))
                            })
                        })
                    }
                })
                put("tool_choice", "auto")
            }
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))

        parseExtraHeaders(config.extraHeaders).forEach { (name, value) -> requestBuilder.addHeader(name, value) }

        val request = requestBuilder.build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("AI provider returned HTTP ${response.code}: ${extractErrorMessage(raw).ifBlank { raw.take(300) }}")
            }
            parseCompletion(raw)
        }
    }

    /** Lets Settings verify base URL/key/model work before the person starts relying on the agent. */
    suspend fun testConnection(config: AiProviderConfig): Result<String> = runCatching {
        val result = chatCompletion(
            config = config,
            messages = listOf(AgentMessage(AgentRole.USER, "Reply with exactly: OK")),
            tools = emptyList(),
            temperature = 0.0
        )
        result.content.ifBlank { "(empty reply, but the request succeeded)" }
    }

    private fun resolveChatCompletionsUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
    }

    private fun parseExtraHeaders(raw: String): List<Pair<String, String>> =
        raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains(":") }
            .map { line ->
                val idx = line.indexOf(':')
                line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }

    private fun messagesToJson(messages: List<AgentMessage>): JSONArray = JSONArray().apply {
        messages.forEach { msg ->
            put(JSONObject().apply {
                put("role", msg.role.toWireRole())
                when (msg.role) {
                    AgentRole.ASSISTANT -> {
                        put("content", if (msg.content.isBlank()) JSONObject.NULL else msg.content)
                        if (msg.toolCalls.isNotEmpty()) {
                            put("tool_calls", JSONArray().apply {
                                msg.toolCalls.forEach { call ->
                                    put(JSONObject().apply {
                                        put("id", call.id)
                                        put("type", "function")
                                        put("function", JSONObject().apply {
                                            put("name", call.name)
                                            put("arguments", call.argumentsJson)
                                        })
                                    })
                                }
                            })
                        }
                    }
                    AgentRole.TOOL -> {
                        put("tool_call_id", msg.toolCallId)
                        put("content", msg.content)
                    }
                    else -> put("content", msg.content)
                }
            })
        }
    }

    private fun AgentRole.toWireRole(): String = when (this) {
        AgentRole.USER -> "user"
        AgentRole.ASSISTANT -> "assistant"
        AgentRole.TOOL -> "tool"
        AgentRole.SYSTEM -> "system"
    }

    private fun extractErrorMessage(raw: String): String = runCatching {
        val json = JSONObject(raw)
        json.optJSONObject("error")?.optString("message")
            ?: json.optString("message")
            ?: ""
    }.getOrDefault("")

    private fun parseCompletion(raw: String): AiCompletionResult {
        val json = try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw IOException("AI provider returned a response that isn't valid JSON.", e)
        }
        val choices = json.optJSONArray("choices")
            ?: throw IOException("AI provider's response had no \"choices\" array.")
        if (choices.length() == 0) throw IOException("AI provider's response had an empty \"choices\" array.")
        val message = choices.getJSONObject(0).optJSONObject("message")
            ?: throw IOException("AI provider's response had no \"message\" object.")

        val content = when {
            message.isNull("content") -> ""
            else -> message.optString("content", "")
        }

        val toolCalls = mutableListOf<AgentToolCall>()
        message.optJSONArray("tool_calls")?.let { arr ->
            for (i in 0 until arr.length()) {
                val call = arr.getJSONObject(i)
                val function = call.optJSONObject("function") ?: continue
                toolCalls += AgentToolCall(
                    id = call.optString("id", "call_$i"),
                    name = function.optString("name", ""),
                    argumentsJson = function.optString("arguments", "{}")
                )
            }
        }

        return AiCompletionResult(content = content, toolCalls = toolCalls)
    }
}
