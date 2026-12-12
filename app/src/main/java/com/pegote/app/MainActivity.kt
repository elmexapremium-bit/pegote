package com.pegote.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import com.pegote.app.data.Backup
import com.pegote.app.media.Compose512
import com.pegote.app.ui.AnimEditorScreen
import com.pegote.app.ui.ClipScreen
import com.pegote.app.ui.HomeScreen
import com.pegote.app.ui.PackScreen
import com.pegote.app.ui.PegoteTheme
import com.pegote.app.ui.Pop
import com.pegote.app.ui.SettingsScreen
import com.pegote.app.ui.SoundMakerScreen
import com.pegote.app.ui.SoundSource
import com.pegote.app.ui.SpeechBubble
import com.pegote.app.ui.StaticEditorScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data class PackDetail(val packId: String) : Screen
    data class StaticEditor(val packId: String, val uri: Uri?, val animate: Boolean, val replace: String? = null) : Screen
    data class AnimEditor(val packId: String, val uri: Uri, val gif: Boolean) : Screen
    data class SoundMaker(val source: SoundSource) : Screen
    data class Clip(val clipId: String) : Screen
    data object Settings : Screen
    data class SignalPack(val id: String, val key: String, val title: String, val author: String) : Screen
}

/** Navegación mínima y avisos en globo compartidos por todas las pantallas. */
class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val toast = mutableStateOf<String?>(null)
    val shared = mutableStateOf<Pair<Uri, String>?>(null)
    val current get() = stack.last()
    fun go(s: Screen) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replace(s: Screen) { stack[stack.lastIndex] = s }
    fun say(msg: String) { toast.value = msg }
}

class MainActivity : ComponentActivity() {
    private val nav = Nav()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // La app siempre es clara (fondo amarillo): iconos de barra oscuros también en modo oscuro.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        com.pegote.app.media.Ai.init(this)
        Compose512.setFont(androidx.core.content.res.ResourcesCompat.getFont(this, R.font.bangers))
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            PegoteTheme {
                LaunchedEffect(Unit) {
                    val done = withContext(Dispatchers.IO) { Backup.autoIfDue(applicationContext) }
                    if (done) nav.say("Copia automática guardada ✓")
                }
                App(nav)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return
        val type = intent.type ?: contentResolver.getType(uri) ?: return
        nav.stack.clear(); nav.stack.add(Screen.Home)
        nav.shared.value = uri to type
    }
}

@Composable
fun App(nav: Nav) {
    BackHandler(enabled = nav.stack.size > 1) { nav.back() }
    // Cada pantalla de la pila guarda su estado (pestaña, búsqueda, scroll) al volver a ella.
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val keys = nav.stack.mapIndexed { i, s -> "$i:$s" }
    val known = androidx.compose.runtime.remember { mutableSetOf<String>() }
    androidx.compose.runtime.LaunchedEffect(keys) {
        (known - keys.toSet()).forEach { holder.removeState(it) }
        known.clear(); known.addAll(keys)
    }
    Box(Modifier.fillMaxSize()) {
        holder.SaveableStateProvider(keys.last()) { Screens(nav) }
        val msg = nav.toast.value
        LaunchedEffect(msg) {
            if (msg != null) { delay(2600); nav.toast.value = null }
        }
        AnimatedVisibility(
            visible = msg != null,
            enter = slideInVertically { it },
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp, 0.dp, 16.dp, 90.dp),
        ) {
            SpeechBubble(color = Pop.Paper) {
                Text(msg ?: "", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Pop.Ink)
            }
        }
    }
}

@Composable
private fun Screens(nav: Nav) {
    when (val s = nav.current) {
        Screen.Home -> HomeScreen(nav)
        is Screen.PackDetail -> PackScreen(nav, s.packId)
        is Screen.StaticEditor -> StaticEditorScreen(nav, s.packId, s.uri, s.animate, s.replace)
        is Screen.AnimEditor -> AnimEditorScreen(nav, s.packId, s.uri, s.gif)
        is Screen.SoundMaker -> SoundMakerScreen(nav, s.source)
        is Screen.Clip -> ClipScreen(nav, s.clipId)
        Screen.Settings -> SettingsScreen(nav)
        is Screen.SignalPack -> com.pegote.app.ui.SignalPackScreen(nav, s.id, s.key, s.title, s.author)
    }
}
