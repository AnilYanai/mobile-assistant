package com.lpecom.gemglasses.shelf

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Translucent trampoline activity that launches Android's system file picker
 * (`ACTION_OPEN_DOCUMENT` with multi-select), giving instant access to Google
 * Drive, Photos, and Downloads with zero Google Cloud Console OAuth config.
 */
@AndroidEntryPoint
class PickFilesActivity : ComponentActivity() {

    @Inject lateinit var shelfOverlay: ShelfOverlayManager

    private val picker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) {
            finish()
        } else {
            lifecycleScope.launch {
                shelfOverlay.mountContentUris(uris)
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        picker.launch(arrayOf("*/*"))
    }

    companion object {
        fun launch(context: Context) {
            context.startActivity(
                Intent(context, PickFilesActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
    }
}
