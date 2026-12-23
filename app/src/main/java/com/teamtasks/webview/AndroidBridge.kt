package com.teamtasks.webview

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

/**
 * Minimal JS bridge for features Android WebView cannot perform natively:
 * saving blob:/data: downloads (PDF/Word/Excel/HTML) and invoking system print.
 */
class AndroidBridge(
    private val context: Context,
    private val onPrintRequested: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun saveBase64File(rawFilename: String?, rawMimeType: String?, base64Data: String?) {
        if (base64Data.isNullOrBlank()) {
            showToast(context.getString(R.string.download_failed))
            return
        }
        try {
            val cleanBase64 = if (base64Data.contains(",")) {
                base64Data.substringAfter(",")
            } else {
                base64Data
            }
            val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)
            val mimeType = if (!rawMimeType.isNullOrBlank()) {
                rawMimeType.substringBefore(";").trim()
            } else {
                "application/octet-stream"
            }
            val filename = sanitizeFilename(rawFilename, mimeType)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore insert returned null")
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                } ?: throw IllegalStateException("Unable to open output stream")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, filename)
                FileOutputStream(file).use { out ->
                    out.write(bytes)
                }
            }
            showToast(context.getString(R.string.download_saved, filename))
        } catch (_: Exception) {
            showToast(context.getString(R.string.download_failed))
        }
    }

    @JavascriptInterface
    fun printPage() {
        mainHandler.post { onPrintRequested() }
    }

    private fun sanitizeFilename(raw: String?, mimeType: String): String {
        val cleaned = (raw ?: "")
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
            .trim()
        if (cleaned.isNotEmpty()) return cleaned
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
        return "team-tasks-${System.currentTimeMillis()}.$ext"
    }

    private fun showToast(text: String) {
        mainHandler.post {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val JS_OBJECT_NAME = "AndroidBridge"

        /**
         * Intercepts <a download> clicks on blob:/data: links and routes window.print()
         * to Android's native PrintManager.
         */
        val HELPER_JS = """
            (function() {
              if (window.__ttBridgeInstalled) return;
              window.__ttBridgeInstalled = true;

              window.print = function() {
                if (window.AndroidBridge && window.AndroidBridge.printPage) {
                  window.AndroidBridge.printPage();
                }
              };

              document.addEventListener('click', function(ev) {
                var el = ev.target;
                while (el && el.tagName !== 'A') el = el.parentElement;
                if (!el || !el.hasAttribute('download')) return;
                var href = el.getAttribute('href') || '';
                var name = el.getAttribute('download') || 'file';
                if (href.indexOf('blob:') === 0) {
                  ev.preventDefault();
                  ev.stopPropagation();
                  fetch(href).then(function(r) { return r.blob(); }).then(function(blob) {
                    var reader = new FileReader();
                    reader.onloadend = function() {
                      if (window.AndroidBridge && window.AndroidBridge.saveBase64File) {
                        window.AndroidBridge.saveBase64File(name, blob.type || 'application/octet-stream', String(reader.result || ''));
                      }
                    };
                    reader.readAsDataURL(blob);
                  }).catch(function() {});
                } else if (href.indexOf('data:') === 0) {
                  ev.preventDefault();
                  ev.stopPropagation();
                  var mimeMatch = href.match(/^data:([^;,]+)/);
                  var mime = mimeMatch ? mimeMatch[1] : 'application/octet-stream';
                  if (window.AndroidBridge && window.AndroidBridge.saveBase64File) {
                    window.AndroidBridge.saveBase64File(name, mime, href);
                  }
                }
              }, true);
            })();
        """.trimIndent()
    }
}
