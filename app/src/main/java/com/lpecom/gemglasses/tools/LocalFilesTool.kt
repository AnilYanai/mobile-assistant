package com.lpecom.gemglasses.tools

import com.lpecom.gemglasses.gemini.protocol.FunctionDeclaration
import com.lpecom.gemglasses.shelf.LocalFileIndexer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `list_local_files` — searches the user's device storage (Downloads,
 * Documents, Pictures, DCIM, Screenshots) for real files matching a query.
 */
@Singleton
class LocalFilesTool @Inject constructor(
    private val indexer: LocalFileIndexer,
) : AgentTool {

    override val name = "list_local_files"

    override val declaration = FunctionDeclaration(
        name = name,
        description = "Searches the user's phone storage (Downloads, Documents, Pictures, Screenshots) " +
            "for real documents, PDFs, or images matching a query.",
        parameters = schema(
            """
            {
              "type": "object",
              "properties": {
                "query": {
                  "type": "string",
                  "description": "Search keywords such as 'tax', 'pan', 'screenshot', 'pdf', or 'recent'."
                }
              },
              "required": ["query"]
            }
            """
        ),
    )

    override suspend fun execute(args: JsonObject): JsonObject {
        val query = args.optString("query", "recent")
        val matches = indexer.search(query, limit = 10)
        return buildJsonObject {
            put("count", matches.size)
            put("files", buildJsonArray { matches.forEach { add(JsonPrimitive(it.name)) } })
        }
    }
}
