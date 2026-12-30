package dev.macremote.ui

import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import dev.macremote.MacSession
import dev.macremote.SecretStore
import dev.macremote.rfb.Keys

@Composable
fun SessionScreen(session: MacSession, store: SecretStore, onUnlock: () -> Unit) {
    val viewport = remember { Viewport() }
    var showControls by remember { mutableStateOf(true) }
    var editApps by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(store.apps) }
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight
        LaunchedEffect(landscape) { showControls = !landscape } // sideways means: show me the Mac
        val bar = @Composable {
            ShortcutBar(session, apps, store.hasPassword, showControls, onUnlock, { showControls = !showControls }, { viewport.reset() }, { editApps = true })
        }
        Column(Modifier.fillMaxSize()) {
            MacDisplay(session, viewport, Modifier.weight(1f).fillMaxWidth())
            session.error?.let { Text(it, Modifier.padding(8.dp), color = MaterialTheme.colorScheme.error) }
            bar()
            if (showControls) {
                if (landscape) Row(Modifier.fillMaxWidth().height(168.dp)) {
                    MacKeyboard(session, Modifier.weight(1.6f).fillMaxHeight())
                    Trackpad(session, viewport, Modifier.weight(1f).fillMaxHeight())
                } else {
                    MacKeyboard(session, Modifier.fillMaxWidth().height(230.dp))
                    Trackpad(session, viewport, Modifier.fillMaxWidth().height(220.dp))
                }
            }
        }
    }

    if (editApps) {
        var text by remember { mutableStateOf(apps.joinToString(", ")) }
        AlertDialog({ editApps = false },
            confirmButton = { TextButton({ store.apps = text.split(","); apps = store.apps; editApps = false }) { Text("Save") } },
            dismissButton = { TextButton({ editApps = false }) { Text("Cancel") } },
            title = { Text("App buttons") },
            text = { OutlinedTextField(text, { text = it }, supportingText = { Text("Mac app names, separated by commas") }) })
    }
}

@Composable
private fun ShortcutBar(
    session: MacSession, apps: List<String>, canUnlock: Boolean, controls: Boolean,
    onUnlock: () -> Unit, onToggle: () -> Unit, onFit: () -> Unit, onEdit: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AssistChip(onToggle, { Text(if (controls) "Full screen" else "Keyboard") })
        if (canUnlock) AssistChip(onUnlock, { Text("Type password") })
        AssistChip(onFit, { Text("Fit") })
        apps.forEach { app -> AssistChip({ session.openApp(app) }, { Text(app) }) }
        AssistChip(onEdit, { Text("Edit apps") })
        AssistChip({ session.chord(' '.code, Keys.COMMAND) }, { Text("Spotlight") })
        AssistChip({ session.chord(Keys.UP, Keys.CONTROL) }, { Text("All windows") })
        AssistChip({ session.chord('c'.code, Keys.COMMAND) }, { Text("Copy") })
        AssistChip({ session.chord('v'.code, Keys.COMMAND) }, { Text("Paste") })
        AssistChip({ session.chord('q'.code, Keys.CONTROL, Keys.COMMAND) }, { Text("Lock Mac") })
        AssistChip(session::disconnect, { Text("Disconnect") })
    }
}

@Composable
private fun MacDisplay(session: MacSession, viewport: Viewport, modifier: Modifier) {
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val matrix = remember { Matrix() }
    Canvas(modifier.clipToBounds().pointerInput(session) {
        var lastTapAt = 0L
        var lastTap = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown()
            var travelled = Offset.Zero
            var moved = false
            var pinched = false
            var held = false
            while (true) {
                val wait = viewConfiguration.longPressTimeoutMillis
                val event = if (moved || pinched || held) awaitPointerEvent()
                    else withTimeoutOrNull(wait) { awaitPointerEvent() }
                if (event == null) { // long press: right click
                    held = true
                    val p = viewport.toMac(down.position)
                    session.pointTo(p.x, p.y); session.click(MacSession.RIGHT)
                    continue
                }
                if (event.changes.none { it.pressed }) break
                if (event.changes.count { it.pressed } > 1) {
                    pinched = true
                    viewport.zoomBy(event.calculateZoom(), event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: down.position, event.calculatePan())
                } else if (!pinched && !held) {
                    travelled += event.calculatePan()
                    if (travelled.getDistance() > viewConfiguration.touchSlop) moved = true
                    if (moved) viewport.panBy(event.calculatePan())
                }
                event.changes.forEach { it.consume() }
            }
            if (!moved && !pinched && !held) {
                // Snap the second tap to the first, so the Mac sees a real double click.
                val again = down.uptimeMillis - lastTapAt < 400 && (down.position - lastTap).getDistance() < 24.dp.toPx()
                val at = if (again) lastTap else down.position
                val p = viewport.toMac(at)
                session.pointTo(p.x, p.y); session.click()
                lastTapAt = down.uptimeMillis; lastTap = at
            }
        }
    }) {
        val bitmap = session.screen ?: return@Canvas
        session.frame // redraw whenever a new frame arrives
        viewport.view = size
        viewport.mac = Size(bitmap.width.toFloat(), bitmap.height.toFloat())
        val s = viewport.scale; val o = viewport.origin
        matrix.setScale(s, s); matrix.postTranslate(o.x, o.y)
        drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, matrix, paint) }
        val c = o + Offset(session.cursorX, session.cursorY) * s
        drawCircle(Color.Black, 7.dp.toPx(), c, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, 7.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun Trackpad(session: MacSession, viewport: Viewport, modifier: Modifier) {
    Column(modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF24272E)).pointerInput(session) {
                var lastTapAt = 0L
                val step = 14.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val dragging = down.uptimeMillis - lastTapAt < 250 // tap, then touch and move: drag
                    var pressed = false
                    var travelled = Offset.Zero
                    var scroll = Offset.Zero
                    var moved = false
                    var fingers = 1
                    var upAt = down.uptimeMillis
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            upAt = event.changes.first().uptimeMillis
                            val count = event.changes.count { it.pressed }
                            if (count == 0) break
                            fingers = maxOf(fingers, count)
                            val pan = event.calculatePan()
                            travelled += pan
                            if (!moved && travelled.getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                if (dragging && fingers == 1) { session.button(MacSession.LEFT, true); pressed = true }
                            }
                            if (moved && fingers == 1) {
                                // Relative to what is visible, and faster for faster swipes.
                                val speed = (1f + pan.getDistance() / 12.dp.toPx()).coerceAtMost(3f) / viewport.scale.coerceAtLeast(.05f)
                                session.movePointer(pan.x * speed * .8f, pan.y * speed * .8f)
                                viewport.follow(session.cursorX, session.cursorY)
                            } else if (moved) {
                                scroll += pan
                                val v = (scroll.y / step).toInt(); val h = (scroll.x / step).toInt()
                                if (v != 0) session.scroll(v, false)
                                if (h != 0) session.scroll(h, true)
                                scroll -= Offset(h * step, v * step)
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } finally { if (pressed) session.button(MacSession.LEFT, false) }
                    if (!moved && upAt - down.uptimeMillis < 300) {
                        session.click(if (fingers > 1) MacSession.RIGHT else MacSession.LEFT)
                        lastTapAt = if (fingers == 1) upAt else 0
                    } else lastTapAt = 0
                }
            },
            contentAlignment = Alignment.Center,
        ) { Text("Trackpad", color = Color(0xFF5B616D)) }
        Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MouseButton("Left (hold to drag)", session, MacSession.LEFT, Modifier.weight(1.5f))
            MouseButton("Right", session, MacSession.RIGHT, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MouseButton(label: String, session: MacSession, mask: Int, modifier: Modifier) {
    var down by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(if (down) Color(0xFF4A5160) else Color(0xFF30343D))
            .pointerInput(mask) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    down = true; session.button(mask, true)
                    try { waitForUpOrCancellation() } finally { down = false; session.button(mask, false) }
                }
            },
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelMedium) }
}
