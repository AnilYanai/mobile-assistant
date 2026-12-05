package com.lpecom.gemglasses.tools

import android.content.Context
import com.lpecom.gemglasses.gemini.protocol.FunctionDeclaration
import com.lpecom.gemglasses.shelf.PickFilesActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `shelf_open_file_picker` — opens Android's native document picker (which
 * includes Google Drive, Photos, and local storage) so the user can tap one or
 * multiple files to mount onto the floating Shelf.
 */
@Singleton
class ShelfPickerTool @Inject constructor(
    @ApplicationContext private val context: Context,
) : AgentTool {

    override val name = "shelf_open_file_picker"

    override val declaration = FunctionDeclaration(
        name = name,
        description = "Opens the device file and Google Drive picker so the user can choose one or multiple files to put onto the floating Shelf.",
        parameters = schema("""{ "type": "object", "properties": {} }"""),
    )

    override suspend fun execute(args: JsonObject): JsonObject {
        PickFilesActivity.launch(context)
        return buildJsonObject {
            put("status", "opened")
            put("message", "File and Drive picker opened.")
        }
    }
}
