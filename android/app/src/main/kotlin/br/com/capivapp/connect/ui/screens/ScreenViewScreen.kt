package br.com.capivapp.connect.ui.screens

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.capivapp.connect.Elo
import br.com.capivapp.connect.R
import br.com.capivapp.connect.plugin.mousepad.MousePadPlugin
import br.com.capivapp.connect.plugin.screenview.ScreenView
import br.com.capivapp.connect.plugin.screenview.ScreenViewerPlugin
import br.com.capivapp.connect.ui.EloTopBar
import br.com.capivapp.connect.ui.Navigator

/** Como os toques na imagem viram entrada no PC. */
private enum class ScreenMode { TOUCH, TOUCHPAD }

/**
 * A tela do PC no celular: a imagem ao vivo, toque direto (toque clica, toque longo é o botão
 * direito, arrastar arrasta, dois dedos rolam) ou o touchpad por cima, o teclado do controle remoto
 * e os botões Voltar, Início e Recentes. Sair da tela encerra a transmissão.
 */
@Composable
fun ScreenViewScreen(nav: Navigator, deviceId: String) {
    val plugin = Elo.plugins.get<ScreenViewerPlugin>()
    val views by plugin.views.state.collectAsStateWithLifecycle()
    val devices by Elo.registry.snapshots.collectAsStateWithLifecycle()
    val name = devices.firstOrNull { it.id == deviceId }?.name ?: stringResource(R.string.screen_view_title)
    var mode by remember { mutableStateOf(ScreenMode.TOUCH) }
    var isKeyboardOpen by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            EloTopBar(name, onBack = nav::back) {
                FilledTonalIconToggleButton(checked = mode == ScreenMode.TOUCHPAD, onCheckedChange = { mode = modeFor(it) }) {
                    Icon(modeIcons.getValue(mode), stringResource(R.string.screen_view_touchpad))
                }
                FilledTonalIconToggleButton(checked = isKeyboardOpen, onCheckedChange = { isKeyboardOpen = it }) {
                    Icon(Icons.Rounded.Keyboard, stringResource(R.string.touchpad_keyboard))
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
                key(attempt) { LiveScreen(plugin, deviceId, views[deviceId], mode) }
                ScreenStatus(views[deviceId], onRetry = { attempt++ })
            }
            SystemButtons(plugin, deviceId)
            AnimatedVisibility(isKeyboardOpen) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { RemoteKeyboard(Elo.plugins.get<MousePadPlugin>(), deviceId) }
            }
        }
    }
}

private val modeIcons = mapOf(ScreenMode.TOUCH to Icons.Rounded.TouchApp, ScreenMode.TOUCHPAD to Icons.Rounded.Mouse)

private fun modeFor(isTouchpad: Boolean): ScreenMode = mapOf(true to ScreenMode.TOUCHPAD, false to ScreenMode.TOUCH).getValue(isTouchpad)

/** A imagem: um `SurfaceView` que pede a tela ao ser criado e encerra ao sumir. */
@Composable
private fun LiveScreen(plugin: ScreenViewerPlugin, deviceId: String, view: ScreenView?, mode: ScreenMode) {
    val maxSize = requestedSize()
    val haptics = LocalHapticFeedback.current
    val showing = view as? ScreenView.Showing
    val shape = showing?.let { Modifier.aspectRatio(it.width.toFloat() / it.height) } ?: Modifier.fillMaxSize()
    val touches = remember(deviceId) { ScreenTouchSender(plugin, deviceId, haptics) }
    val touchpad = remember(deviceId) { TouchpadSender(Elo.plugins.get<MousePadPlugin>(), deviceId, haptics) {} }
    val gestures = mapOf(
        ScreenMode.TOUCH to Modifier.screenTouchGestures(deviceId, touches),
        ScreenMode.TOUCHPAD to Modifier.touchpadGestures(deviceId, touchpad),
    ).getValue(mode)
    AndroidView(
        factory = { context ->
            SurfaceView(context).apply {
                keepScreenOn = true
                holder.addCallback(SurfaceLink(plugin, deviceId, maxSize))
            }
        },
        modifier = shape.then(gestures),
    )
}

/** O lado maior do celular, entre 960 e 1920: o PC não manda mais pixels do que cabem aqui. */
@Composable
private fun requestedSize(): Int {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val longest = with(density) { maxOf(configuration.screenWidthDp, configuration.screenHeightDp).dp.toPx() }
    return longest.toInt().coerceIn(MIN_REQUESTED_SIZE, MAX_REQUESTED_SIZE)
}

private const val MIN_REQUESTED_SIZE = 960
private const val MAX_REQUESTED_SIZE = 1920

/** A superfície existe: pede a tela. Sumiu (saiu da tela, app foi para o fundo): encerra. */
private class SurfaceLink(private val plugin: ScreenViewerPlugin, private val deviceId: String, private val maxSize: Int) : SurfaceHolder.Callback {
    override fun surfaceCreated(holder: SurfaceHolder) = plugin.start(deviceId, holder.surface, maxSize)

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) = plugin.stop(deviceId)
}

/** Toques na imagem viram `screen.input`; a rolagem usa a sensibilidade do touchpad. */
private class ScreenTouchSender(
    private val plugin: ScreenViewerPlugin,
    private val deviceId: String,
    private val haptics: HapticFeedback,
) : ScreenTouchListener {
    override fun onTap(at: Offset) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        plugin.touch(deviceId, ScreenViewerPlugin.ACTION_DOWN, at.x, at.y)
        plugin.touch(deviceId, ScreenViewerPlugin.ACTION_UP, at.x, at.y)
    }

    override fun onLongPress(at: Offset) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        plugin.touch(deviceId, ScreenViewerPlugin.ACTION_RIGHT_CLICK, at.x, at.y)
    }

    override fun onDragStart(at: Offset) = plugin.touch(deviceId, ScreenViewerPlugin.ACTION_DOWN, at.x, at.y)

    override fun onDragMove(at: Offset) = plugin.touch(deviceId, ScreenViewerPlugin.ACTION_MOVE, at.x, at.y)

    override fun onDragEnd(at: Offset) = plugin.touch(deviceId, ScreenViewerPlugin.ACTION_UP, at.x, at.y)

    override fun onScroll(at: Offset, fingerDelta: Offset) {
        val tuning = Elo.plugins.get<MousePadPlugin>().settings.tuning.value
        val factor = tuning.scrollSpeed * tuning.scrollSign
        plugin.scroll(deviceId, at.x, at.y, fingerDelta.x * factor, fingerDelta.y * factor)
    }
}

/** Esperando o PC, ou o motivo de ter parado, com Tentar de novo. */
@Composable
private fun ScreenStatus(view: ScreenView?, onRetry: () -> Unit) {
    val ended = view as? ScreenView.Ended
    if (view is ScreenView.Showing) return
    Column(
        Modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (ended == null) CircularProgressIndicator()
        Text(
            stringResource(ended?.let { endedTexts[it.reason] ?: R.string.screen_view_stopped } ?: R.string.screen_view_waiting),
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        ended?.let { Button(onClick = onRetry) { Text(stringResource(R.string.screen_view_retry)) } }
    }
}

/** O motivo que o PC manda em `screen {streaming: false, reason}`. */
private val endedTexts = mapOf(
    "denied" to R.string.screen_view_denied,
    "locked" to R.string.screen_view_locked,
    "busy" to R.string.screen_view_busy,
    "not_allowed" to R.string.remote_input_blocked,
    ScreenViewerPlugin.REASON_STOPPED to R.string.screen_view_stopped,
)

/** Voltar, Início e Recentes do PC. */
@Composable
private fun SystemButtons(plugin: ScreenViewerPlugin, deviceId: String) {
    val buttons = listOf(
        Triple(Icons.AutoMirrored.Rounded.ArrowBack, R.string.screen_view_back, ScreenViewerPlugin.ACTION_BACK),
        Triple(Icons.Rounded.Home, R.string.screen_view_home, ScreenViewerPlugin.ACTION_HOME),
        Triple(Icons.Rounded.Apps, R.string.screen_view_recents, ScreenViewerPlugin.ACTION_RECENTS),
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        buttons.forEach { (icon, label, action) -> SystemButton(icon, label) { plugin.pressSystem(deviceId, action) } }
    }
}

@Composable
private fun SystemButton(icon: ImageVector, label: Int, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick) { Icon(icon, stringResource(label)) }
}
