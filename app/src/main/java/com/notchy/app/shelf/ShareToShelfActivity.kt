package com.notchy.app.shelf

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import com.notchy.app.R
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore

/**
 * "Notchy shelf" in the share sheet. Copies whatever was shared (text, images, files) onto the
 * shelf and confirms on the island, without showing any UI of its own.
 */
class ShareToShelfActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shelf.load(this)
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) {
            Shelf.addUris(this, uris, intent.type) { added -> confirm(added) }
        } else {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            Shelf.addText(this, text)
            confirm(if (text.isNotBlank()) 1 else 0)
        }
        // The copy finishes in the background; the share grant lasts until then because the
        // shelf holds the application context, not this activity.
        finish()
    }

    private fun confirm(added: Int) {
        val kind = if (added > 0) IslandContent.Status.Kind.SHELF else IslandContent.Status.Kind.SHELF_FAILED
        val text = if (added > 0) getString(R.string.shelf_added) else getString(R.string.shelf_failed)
        IslandStore.showStatus(IslandContent.Status(kind, text))
    }
}
