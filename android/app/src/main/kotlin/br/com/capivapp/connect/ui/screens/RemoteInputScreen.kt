package br.com.capivapp.connect.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LockPerson
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.capivapp.connect.Elo
import br.com.capivapp.connect.R
import br.com.capivapp.connect.plugin.mousepad.KeyModifier
import br.com.capivapp.connect.plugin.mousepad.MouseClick
import br.com.capivapp.connect.plugin.mousepad.MousePadPlugin
import br.com.capivapp.connect.plugin.mousepad.SpecialKeys
import br.com.capivapp.connect.plugin.mousepad.TouchpadTuning
import br.com.capivapp.connect.ui.EloTopBar
import br.com.capivapp.connect.ui.Navigator

/**
 * Controle remoto do PC: touchpad em tela cheia, botões do mouse, teclado com modificadores e a
 * sensibilidade numa folha de baixo.
 */
@Composable
fun RemoteInputScreen(nav: Navigator, deviceId: String) {
    val plugin = Elo.plugins.get<MousePadPlugin>()
    val ready by plugin.keyboardReady.state.collectAsStateWithLifecycle()
    val refusals by plugin.refusals.state.collectAsStateWithLifecycle()
    var isKeyboardOpen by remember { mutableStateOf(false) }
    var isTuningOpen by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            EloTopBar(stringResource(R.string.remote_input_title), onBack = nav::back) {
                IconButton(onClick = { isTuningOpen = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.remote_input_tuning)) }
                FilledTonalIconToggleButton(checked = isKeyboardOpen, onCheckedChange = { isKeyboardOpen = it }) {
                    Icon(Icons.Rounded.Keyboard, stringResource(R.string.touchpad_keyboard))
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (ready[deviceId] == false) BlockedBanner(refusals[deviceId].orEmpty())
            TouchArea(Modifier.weight(1f), plugin, deviceId)
            MouseButtons(plugin, deviceId)
            AnimatedVisibility(isKeyboardOpen) { RemoteKeyboard(plugin, deviceId) }
        }
    }
    if (isTuningOpen) TuningSheet(plugin, onDismiss = { isTuningOpen = false })
}

/** Texto do aviso por motivo da recusa; sem motivo (versões antigas do PC), o do controle desligado. */
private val blockedTexts = mapOf(REFUSAL_LOCKED to R.string.remote_input_locked)

private const val REFUSAL_LOCKED = "locked"

/** O PC disse que não aceita a entrada deste celular. */
@Composable
internal fun BlockedBanner(reason: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.LockPerson, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(stringResource(blockedTexts[reason] ?: R.string.remote_input_blocked), color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Cada gesto vira um pacote; a sensibilidade escolhida vale na hora. */
internal class TouchpadSender(
    private val plugin: MousePadPlugin,
    private val deviceId: String,
    private val haptics: HapticFeedback,
    private val onHolding: (Boolean) -> Unit,
) : TouchpadListener {
    private val tuning: TouchpadTuning
        get() = plugin.settings.tuning.value

    override fun onMove(delta: Offset) {
        val gain = tuning.pointerGain(delta.getDistance())
        plugin.move(deviceId, delta.x * gain, delta.y * gain)
    }

    override fun onScroll(delta: Offset) {
        val factor = tuning.scrollSpeed * tuning.scrollSign
        plugin.scroll(deviceId, delta.x * factor, delta.y * factor)
    }

    override fun onTap(fingers: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        plugin.click(deviceId, tapClicks.getValue(fingers.coerceIn(1, 3)))
    }

    override fun onHoldStart() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onHolding(true)
        plugin.click(deviceId, MouseClick.HOLD)
    }

    override fun onHoldEnd() {
        onHolding(false)
        plugin.click(deviceId, MouseClick.RELEASE)
    }
}

private val tapClicks = mapOf(1 to MouseClick.SINGLE, 2 to MouseClick.RIGHT, 3 to MouseClick.MIDDLE)

@Composable
private fun TouchArea(modifier: Modifier, plugin: MousePadPlugin, deviceId: String) {
    val haptics = LocalHapticFeedback.current
    var isHolding by remember { mutableStateOf(false) }
    val sender = remember(deviceId) { TouchpadSender(plugin, deviceId, haptics) { isHolding = it } }
    val border by animateColorAsState(if (isHolding) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, label = "touchpad border")
    Surface(
        modifier.fillMaxWidth().border(BorderStroke(2.dp, border), MaterialTheme.shapes.extraLarge).touchpadGestures(deviceId, sender),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val icon = if (isHolding) Icons.Rounded.PanTool else Icons.Rounded.TouchApp
                val hint = if (isHolding) R.string.remote_input_dragging else R.string.remote_input_hint
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(48.dp))
                Text(stringResource(hint), color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MouseButtons(plugin: MousePadPlugin, deviceId: String) {
    val haptics = LocalHapticFeedback.current
    val buttons = listOf(R.string.mouse_left to MouseClick.SINGLE, R.string.mouse_middle to MouseClick.MIDDLE, R.string.mouse_right to MouseClick.RIGHT)
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.forEach { (label, click) ->
            FilledTonalButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    plugin.click(deviceId, click)
                },
                modifier = Modifier.weight(1f).fillMaxSize(),
                shape = MaterialTheme.shapes.large,
            ) { Text(stringResource(label)) }
        }
    }
}

/**
 * Teclado remoto: cada letra digitada vai na hora para o PC; apagar no celular apaga no PC.
 * O campo guarda um espaço sentinela para perceber o apagar mesmo vazio. Os modificadores valem
 * para a próxima tecla (Ctrl e depois C copia) e se soltam sozinhos.
 */
@Composable
internal fun RemoteKeyboard(plugin: MousePadPlugin, deviceId: String) {
    var field by remember { mutableStateOf(TextFieldValue(SENTINEL, TextRange(1))) }
    var modifiers by remember { mutableStateOf(emptySet<KeyModifier>()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val pressSpecial = { code: Int ->
        plugin.pressSpecial(deviceId, code, modifiers)
        modifiers = emptySet()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            modifierLabels.forEach { (modifier, label) ->
                FilterChip(
                    selected = modifier in modifiers,
                    onClick = { modifiers = modifiers.toggle(modifier) },
                    label = { Text(stringResource(label)) },
                )
            }
        }
        OutlinedTextField(
            value = field,
            onValueChange = { value ->
                sendDiff(plugin, deviceId, value.text, modifiers)
                modifiers = emptySet()
                field = TextFieldValue(SENTINEL, TextRange(1))
            },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            placeholder = { Text(stringResource(R.string.touchpad_type)) },
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { pressSpecial(SpecialKeys.ENTER) }),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            specialKeys.forEach { (label, code) ->
                FilledTonalButton(onClick = { pressSpecial(code) }) { Text(stringResource(label)) }
            }
        }
    }
}

private fun Set<KeyModifier>.toggle(modifier: KeyModifier): Set<KeyModifier> = if (modifier in this) this - modifier else this + modifier

/** O campo sempre volta a ter só o sentinela: o que sobra é o que foi digitado agora. */
private fun sendDiff(plugin: MousePadPlugin, deviceId: String, text: String, modifiers: Set<KeyModifier>) {
    if (!text.startsWith(SENTINEL)) {
        plugin.pressSpecial(deviceId, SpecialKeys.BACKSPACE, modifiers)
        return
    }
    val typed = text.removePrefix(SENTINEL)
    if (typed.isNotEmpty()) plugin.typeText(deviceId, typed, modifiers)
}

private const val SENTINEL = " "

private val modifierLabels = listOf(
    KeyModifier.CTRL to R.string.modifier_ctrl,
    KeyModifier.ALT to R.string.modifier_alt,
    KeyModifier.SHIFT to R.string.modifier_shift,
    KeyModifier.SUPER to R.string.modifier_super,
)

private val specialKeys = listOf(
    R.string.key_escape to SpecialKeys.ESCAPE,
    R.string.key_tab to SpecialKeys.TAB,
    R.string.key_enter to SpecialKeys.ENTER,
    R.string.key_backspace to SpecialKeys.BACKSPACE,
    R.string.key_delete to SpecialKeys.DELETE,
    R.string.key_left to SpecialKeys.LEFT,
    R.string.key_up to SpecialKeys.UP,
    R.string.key_down to SpecialKeys.DOWN,
    R.string.key_right to SpecialKeys.RIGHT,
    R.string.key_home to SpecialKeys.HOME,
    R.string.key_end to SpecialKeys.END,
    R.string.key_page_up to SpecialKeys.PAGE_UP,
    R.string.key_page_down to SpecialKeys.PAGE_DOWN,
)

/** Velocidade do ponteiro e da rolagem, aceleração e sentido da rolagem. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TuningSheet(plugin: MousePadPlugin, onDismiss: () -> Unit) {
    val settings = plugin.settings
    val tuning by settings.tuning.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.remote_input_tuning), style = MaterialTheme.typography.titleLarge)
            SliderRow(R.string.remote_input_pointer_speed, tuning.pointerSpeed, TouchpadTuning.POINTER_SPEEDS) { value -> settings.update { it.copy(pointerSpeed = value) } }
            SwitchRow(R.string.remote_input_acceleration, R.string.remote_input_acceleration_hint, tuning.isAccelerated) { isOn -> settings.update { it.copy(isAccelerated = isOn) } }
            SliderRow(R.string.remote_input_scroll_speed, tuning.scrollSpeed, TouchpadTuning.SCROLL_SPEEDS) { value -> settings.update { it.copy(scrollSpeed = value) } }
            SwitchRow(R.string.remote_input_reverse_scroll, R.string.remote_input_reverse_scroll_hint, tuning.isScrollReversed) { isOn -> settings.update { it.copy(isScrollReversed = isOn) } }
            TextButton(onClick = settings::reset, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.remote_input_reset)) }
        }
    }
}

@Composable
private fun SliderRow(label: Int, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun SwitchRow(label: Int, hint: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        supportingContent = { Text(stringResource(hint)) },
        trailingContent = { Switch(checked = isOn, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
}
