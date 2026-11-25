package com.lpecom.gemglasses.tools

import com.lpecom.gemglasses.gemini.protocol.FunctionDeclaration
import com.lpecom.gemglasses.shelf.ShelfOverlayManager
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `shelf_fetch_document` — fetches one or multiple documents, PDFs, or images
 * from local device storage (or URL) and mounts them onto the sleek floating
 * Shelf tray so the user can tap to open or long-press to drag & drop.
 */
@Singleton
class ShelfDriveTool @Inject constructor(
    private val overlayManager: ShelfOverlayManager,
) : AgentTool {

    override val name = "shelf_fetch_document"

    override val declaration = FunctionDeclaration(
        name = name,
        description = "Fetches one or multiple requested files (PDFs, images, screenshots, documents) " +
            "from the phone's local storage or download URL and mounts them as sleek chips on the floating Shelf. " +
            "Use file_names to fetch multiple files at once.",
        parameters = schema(
            """
            {
              "type": "object",
              "properties": {
                "file_name": {
                  "type": "string",
                  "description": "Single file name or search query (e.g. 'PAN card.pdf', 'screenshot', 'Resume.pdf')."
                },
                "file_names": {
                  "type": "array",
                  "items": { "type": "string" },
                  "description": "Optional list of multiple file names/queries to mount together on the shelf."
                },
                "download_url": {
                  "type": "string",
                  "description": "Optional direct download URL if known."
                }
              }
            }
            """
        ),
    )

    override suspend fun execute(args: JsonObject): JsonObject {
        val requested = mutableListOf<String>()
        (args["file_names"] as? JsonArray)?.forEach { el ->
            el.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { requested.add(it) }
        }
        args.optString("file_name", "").trim().takeIf { it.isNotEmpty() }?.let {
            if (it !in requested) requested.add(it)
        }
        if (requested.isEmpty()) requested.add("Document.pdf")

        val downloadUrl = args.optString("download_url", "").takeIf { it.isNotEmpty() }
        val prepared = requested.map { query ->
            overlayManager.prepareFile(query, if (requested.size == 1) downloadUrl else null)
        }
        overlayManager.showFiles(prepared, append = true)

        return buildJsonObject {
            put("status", "success")
            put("count", prepared.size)
            put("files", buildJsonArray { prepared.forEach { add(JsonPrimitive(it.name)) } })
            put("message", "Mounted ${prepared.size} file(s) onto the floating Shelf.")
        }
    }
}
