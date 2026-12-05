package com.lpecom.gemglasses.gemini

import android.util.Log
import com.lpecom.gemglasses.gemini.protocol.FunctionCall
import com.lpecom.gemglasses.gemini.protocol.FunctionResponse
import com.lpecom.gemglasses.gemini.protocol.Tool
import com.lpecom.gemglasses.tools.AgentTool
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the app's [AgentTool]s, exposes their declarations for the Live setup
 * message, and dispatches incoming function calls to the right implementation.
 */
@Singleton
class ToolRegistry @Inject constructor(
    tools: Set<@JvmSuppressWildcards AgentTool>,
) {
    private val byName: Map<String, AgentTool> = tools.associateBy { it.name }

    /** The single `tools` entry sent in the Live setup message, filtered by enabled extensions. */
    fun asLiveTools(disabledNames: Set<String> = emptySet()): List<Tool> {
        val enabled = byName.values.filter { it.name !in disabledNames }.map { it.declaration }
        return if (enabled.isEmpty()) emptyList() else listOf(Tool(functionDeclarations = enabled))
    }

    /** Runs one function call and packages the response for the socket. */
    suspend fun dispatch(call: FunctionCall): FunctionResponse {
        val tool = byName[call.name]
        val response = if (tool == null) {
            Log.w(TAG, "Unknown tool requested: ${call.name}")
            buildJsonObject {
                put("status", "error")
                put("message", "Unknown tool: ${call.name}")
            }
        } else {
            runCatching { tool.execute(call.args) }.getOrElse { e ->
                Log.e(TAG, "Tool ${call.name} failed", e)
                buildJsonObject {
                    put("status", "error")
                    put("message", e.message ?: "Failed to execute tool")
                }
            }
        }
        return FunctionResponse(id = call.id, name = call.name, response = response)
    }

    private companion object {
        const val TAG = "ToolRegistry"
    }
}
