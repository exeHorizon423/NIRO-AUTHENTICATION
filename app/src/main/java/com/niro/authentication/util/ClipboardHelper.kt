package com.niro.authentication.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast

/** Copies a code and wipes it from the clipboard again after 30 seconds. */
object ClipboardHelper {
    const val CLEAR_AFTER_MS = 30_000L

    private val handler = Handler(Looper.getMainLooper())
    private var pendingClear: Runnable? = null
    private var copiedText: String? = null
    private var copiedAt = 0L

    fun copyCode(context: Context, code: String) {
        val app = context.applicationContext
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Niro code", code)
        // Ask Android not to show the code in clipboard previews (Android 13+).
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)

        pendingClear?.let { handler.removeCallbacks(it) }
        copiedText = code
        copiedAt = System.currentTimeMillis()
        val task = Runnable { clearNow(app) }
        pendingClear = task
        handler.postDelayed(task, CLEAR_AFTER_MS)

        Toast.makeText(app, "Code copied. Clears in 30 s", Toast.LENGTH_SHORT).show()
    }

    /** Called when the app comes back to the front: clears a code whose timer could not run in the background. */
    fun clearIfExpired(context: Context) {
        val text = copiedText ?: return
        if (System.currentTimeMillis() - copiedAt >= CLEAR_AFTER_MS) clearNow(context.applicationContext)
        else if (text.isEmpty()) copiedText = null
    }

    private fun clearNow(context: Context) {
        val text = copiedText ?: return
        copiedText = null
        pendingClear = null
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        // Only wipe the clipboard if it still holds our code (or cannot be read in the background).
        val current = try {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        } catch (e: Exception) {
            null
        }
        if (current != null && current != text) return

        try {
            if (Build.VERSION.SDK_INT >= 28) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (e: Exception) {
            // Nothing more can be done if the system refuses.
        }
    }
}
