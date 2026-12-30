package dev.macremote.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.macremote.MacSession
import dev.macremote.rfb.Keys

private class Key(val label: String, val weight: Float = 1f, val code: Int = 0, val char: Char? = null, val modifier: Boolean = false)

private fun chars(s: String) = s.map { Key(it.toString(), char = it) }

private val rows = listOf(
    chars("`1234567890-=") + Key("⌫", 1.4f, Keys.BACKSPACE),
    listOf(Key("tab", 1.4f, Keys.TAB)) + chars("qwertyuiop[]"),
    listOf(Key("esc", 1.4f, Keys.ESCAPE)) + chars("asdfghjkl;'") + Key("return", 1.8f, Keys.RETURN),
    listOf(Key("shift", 1.8f, Keys.SHIFT, modifier = true)) + chars("zxcvbnm,./\\"),
    listOf(
        Key("⌃", 1.2f, Keys.CONTROL, modifier = true), Key("⌥", 1.2f, Keys.OPTION, modifier = true),
        Key("⌘", 1.4f, Keys.COMMAND, modifier = true), Key("space", 4f, char = ' '),
        Key("←", 1.1f, Keys.LEFT), Key("↑", 1.1f, Keys.UP), Key("↓", 1.1f, Keys.DOWN), Key("→", 1.1f, Keys.RIGHT),
    ),
)

/** Mac layout. ⌃ ⌥ ⌘ and shift stay on after a tap and apply to the next key. */
@Composable
fun MacKeyboard(session: MacSession, modifier: Modifier) {
    Column(modifier.padding(horizontal = 2.dp)) {
        rows.forEach { row -> Row(Modifier.weight(1f).fillMaxWidth()) { row.forEach { KeyCap(it, session, Modifier.weight(it.weight)) } } }
    }
}

@Composable
private fun KeyCap(key: Key, session: MacSession, modifier: Modifier) {
    val view = LocalView.current
    var down by remember { mutableStateOf(false) }
    val shift = Keys.SHIFT in session.modifiers
    val latched = key.modifier && key.code in session.modifiers
    val fire = {
        when {
            key.modifier -> session.toggleModifier(key.code)
            key.char != null -> session.pressChar(key.char)
            else -> session.press(key.code)
        }
    }
    Box(
        // The gap between keys belongs to the touch target, so near misses still count.
        modifier.fillMaxHeight()
            .semantics { contentDescription = key.label; onClick { fire(); true } }
            .pointerInput(key) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    down = true
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    fire()
                    try { waitForUpOrCancellation() } finally { down = false }
                }
            }
            .padding(1.5.dp).clip(RoundedCornerShape(6.dp))
            .background(if (latched) Color(0xFF3D6FC4) else if (down) Color(0xFF5A6170) else Color(0xFF30343D)),
        contentAlignment = Alignment.Center,
    ) {
        val label = if (shift && key.char != null && key.char != ' ') Keys.shifted(key.char).toString() else key.label
        Text(label, color = Color(0xFFE8EAEE), fontSize = if (key.label.length > 1) 11.sp else 16.sp, maxLines = 1)
    }
}
