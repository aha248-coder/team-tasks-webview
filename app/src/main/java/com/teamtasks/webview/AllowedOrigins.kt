package com.teamtasks.webview

import android.net.Uri

/**
 * Strict allowlist for team-tasks WebView.
 * Blocks all external websites (including wa.me / WhatsApp) while keeping
 * only the domains required for operating the app itself.
 */
object AllowedOrigins {
    const val START_URL = "https://david30102-ux.github.io/team-tasks/"
    const val APP_HOST = "david30102-ux.github.io"
    const val APP_PATH_PREFIX = "/team-tasks"

    private val APP_SCRIPT_HOSTS = setOf(
        "script.google.com",
        "script.googleusercontent.com"
    )

    private val FIREBASE_API_HOSTS = setOf(
        "firebaseinstallations.googleapis.com",
        "fcmregistrations.googleapis.com",
        "fcm.googleapis.com",
        "team-tasks-6069.firebaseapp.com"
    )

    fun isLocalVirtualUri(uri: Uri?): Boolean {
        val scheme = uri?.scheme?.lowercase() ?: return false
        return scheme == "blob" || scheme == "data" || scheme == "about"
    }

    fun isTelUri(uri: Uri?): Boolean {
        return uri?.scheme?.lowercase() == "tel"
    }

    fun isAppPageUri(uri: Uri?): Boolean {
        if (uri == null) return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        if (host != APP_HOST) return false
        val path = uri.encodedPath ?: "/"
        return path == APP_PATH_PREFIX || path.startsWith("$APP_PATH_PREFIX/")
    }

    fun isAllowedTopLevelNavigation(uri: Uri?): Boolean {
        if (uri == null) return false
        if (isAppPageUri(uri)) return true
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == "blob" || scheme == "data") return true
        return uri.toString() == "about:blank"
    }

    fun isAllowedSubresource(uri: Uri?): Boolean {
        if (uri == null) return false
        if (isLocalVirtualUri(uri)) return true
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        val path = uri.encodedPath ?: "/"

        // Main app assets & service worker files
        if (host == APP_HOST) {
            return path == APP_PATH_PREFIX || path.startsWith("$APP_PATH_PREFIX/")
        }

        // Google Apps Script API backend + its redirect target
        if (host in APP_SCRIPT_HOSTS) {
            return true
        }

        // Firebase JS SDK loaded from gstatic
        if (host == "www.gstatic.com") {
            return path.startsWith("/firebasejs/")
        }

        // Firebase Cloud Messaging endpoints used by app config
        if (host in FIREBASE_API_HOSTS) {
            return true
        }

        return false
    }
}
