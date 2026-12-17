package dev.telecord.app.ui

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.telecord.app.data.Accounts
import dev.telecord.app.data.Prefs
import dev.telecord.app.data.Store

/** Which account is active; also handles switching and logging out. */
object Session {
    var token by mutableStateOf("")

    fun switchTo(t: String) {
        Store.clearAll()
        Prefs.token = t
        token = t
        Nav.home()
    }

    fun clearWebLogin() {
        try { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); WebStorage.getInstance().deleteAllData() } catch (e: Exception) { }
    }

    /** remove the current account; fall back to another saved one if there is any */
    fun logout() {
        // by token too: when auth fails before READY, Store.me is still null
        Accounts.list().filter { it.id == Store.me?.id || it.token == Prefs.token }.forEach { Accounts.remove(it.id) }
        val next = Accounts.list().firstOrNull()
        clearWebLogin()
        if (next != null) switchTo(next.token) else { Store.clearAll(); Prefs.token = ""; token = ""; dev.telecord.app.Notifier.stopService(AppCtx.app); Nav.home() }
    }
}
