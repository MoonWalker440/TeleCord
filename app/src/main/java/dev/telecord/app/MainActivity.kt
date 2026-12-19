package dev.telecord.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import coil.Coil
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import dev.telecord.app.data.Prefs
import dev.telecord.app.data.Store
import dev.telecord.app.ui.*

class MainActivity : ComponentActivity() {
    private val permLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        Notifier.startService(applicationContext)
    }

    private fun handleIntent(i: android.content.Intent?) {
        val cid = i?.getStringExtra("cid") ?: return
        i.removeExtra("cid")
        if (Prefs.token.isEmpty()) return
        Nav.push(Route.Chat(cid, i.getStringExtra("title") ?: "Chat", i.getStringExtra("gid")))
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() { super.onStart(); Notifier.visible = true }
    override fun onStop() { Notifier.visible = false; super.onStop() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppCtx.app = applicationContext
        Prefs.init(applicationContext)
        Coil.setImageLoader(ImageLoader.Builder(applicationContext).components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }.crossfade(true).build())
        Haptics.view = window.decorView
        enableEdgeToEdge()
        Notifier.ensureChannels(this)
        Scheduler.init(); Scheduler.arm(); Scheduler.startLoop()
        if (Prefs.notifOn && Prefs.token.isNotEmpty()) {
            if (Build.VERSION.SDK_INT >= 33 && !Notifier.permitted(this)) permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else Notifier.startService(applicationContext)
        }
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            if (Session.token.isEmpty() && Prefs.token.isNotEmpty()) Session.token = Prefs.token
            val token = Session.token
            Store.onAuthFailed = { Session.logout() }
            LaunchedEffect(token) { if (token.isNotEmpty()) Store.connect(token) }
            TelecordTheme {
                val tc = LocalTC.current
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !tc.dark; isAppearanceLightNavigationBars = !tc.dark
                    }
                }
                Box(Modifier.fillMaxSize().background(tc.bg)) {
                    if (token.isNotEmpty()) { CaptchaHost(); InviteJoinHost() }
                    if (token.isEmpty()) LoginScreen(false) { t -> Prefs.token = t; Session.token = t }
                    else {
                        BackHandler(enabled = Nav.stack.size > 1) { Nav.pop() }
                        AnimatedContent(targetState = Nav.top, transitionSpec = {
                            if (Prefs.animSpeed <= 0f) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                            else if (Nav.forward) (slideInHorizontally(tween(animMs(180))) { it / 5 } + fadeIn(tween(animMs(180)))) togetherWith fadeOut(tween(animMs(120)))
                            else fadeIn(tween(animMs(150))) togetherWith (slideOutHorizontally(tween(animMs(180))) { it / 5 } + fadeOut(tween(animMs(150))))
                        }, label = "nav") { r ->
                            Box(Modifier.fillMaxSize().background(tc.bg)) {
                                when (r) {
                                    is Route.Home -> HomeScreen()
                                    is Route.Profile -> ProfileScreen()
                                    is Route.Marked -> MarkedScreen()
                                    is Route.Saved -> SavedScreen()
                                    is Route.User -> UserScreen(r.uid, r.gid)
                                    is Route.AddAccount -> LoginScreen(true) { t -> Session.switchTo(t) }
                                    is Route.Contacts -> ContactsScreen(r.group)
                                    is Route.Downloads -> DownloadsScreen()
                                    is Route.Archive -> ArchiveScreen()
                                    is Route.Topics -> TopicsScreen(r.gid)
                                    is Route.Chat -> ChatScreen(r.cid, r.title, r.gid)
                                    is Route.Forum -> ForumScreen(r.cid, r.title, r.gid)
                                    is Route.Scheduled -> ScheduledScreen(r.cid, r.title)
                                    is Route.Post -> PostScreen(r.cid, r.title, r.gid)
                                    is Route.GuildInfo -> GuildInfoScreen(r.gid)
                                    is Route.ChannelInfo -> ChannelInfoScreen(r.cid, r.gid)
                                    is Route.Search -> SearchScreen(r)
                                    is Route.Viewer -> ViewerScreen(r.urls, r.index)
                                    is Route.Settings -> SettingsScreen(r.page) { Session.logout() }
                                    is Route.Browser -> BrowserScreen(r.url)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
