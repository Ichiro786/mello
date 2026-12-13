/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/** The hold-OK menu and the small dialogs. Focus stays inside until it closes. */
@Composable
fun OverlayHost(overlay: Overlay, onDismiss: () -> Unit) {
    val memory = remember(overlay) { FocusMemory() }
    CompositionLocalProvider(LocalFocusMemory provides memory) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xC7040508))
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(24.dp)
            Column(
                Modifier
                    .width(420.dp)
                    .clip(shape)
                    .background(Color(0xFA1E1F25))
                    .border(1.dp, Color(0x24FFFFFF), shape)
                    .padding(18.dp),
            ) {
                when (overlay) {
                    is Overlay.Menu -> MenuBody(overlay, onDismiss)
                    is Overlay.NamePlaylist -> NameBody(overlay, onDismiss)
                }
            }
        }
    }
}

@Composable
private fun DialogTitle(text: String) {
    TText(
        text,
        tubioText(15f, FontWeight.SemiBold),
        Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 10.dp),
        color = LocalTubioColors.current.textSecondary,
    )
}

@Composable
private fun MenuBody(menu: Overlay.Menu, onDismiss: () -> Unit) {
    DialogTitle(menu.title)
    LazyColumn(
        Modifier.heightIn(max = 520.dp),
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(menu.actions) { index, action ->
            MenuRow(action.label, action.icon, action.checked, key = "menu/$index", isDefault = index == 0) {
                onDismiss()
                action.run()
            }
        }
        item("cancel") { MenuRow("Cancel", null, false, key = "menu/cancel", isDefault = false, dim = true, onClick = onDismiss) }
    }
}

@Composable
private fun MenuRow(
    label: String,
    icon: TubioIcon?,
    checked: Boolean,
    key: String,
    isDefault: Boolean,
    dim: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalTubioColors.current
    var focused by remember { mutableStateOf(false) }
    val tint = when {
        focused -> colors.onWhite
        dim -> colors.textSecondary
        else -> colors.textPrimary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .tubioFocusable(
                radius = 14.dp,
                key = key,
                isDefault = isDefault,
                scale = 1f,
                ring = false,
                onFocus = { focused = it },
                onClick = onClick,
            )
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) TubioGlyph(icon, 17.dp, tint)
        TText(label, tubioText(17f, FontWeight.Medium), Modifier.weight(1f), color = tint)
        if (checked) TubioGlyph(TubioIcon.Check, 17.dp, tint)
    }
}

@Composable
private fun NameBody(overlay: Overlay.NamePlaylist, onDismiss: () -> Unit) {
    val colors = LocalTubioColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val field = remember { FocusRequester() }
    var name by remember { mutableStateOf("") }
    fun create() {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        keyboard?.hide()
        onDismiss()
        overlay.onName(trimmed)
    }
    DialogTitle("New playlist")
    Box(
        Modifier.fillMaxWidth().height(46.dp).glass(RoundedCornerShape(14.dp)).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (name.isEmpty()) TText("Playlist name…", tubioText(15f), color = colors.textMuted)
        BasicTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            textStyle = tubioText(15f).copy(color = colors.textPrimary),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { create() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(field)
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                        focusManager.moveFocus(FocusDirection.Down)
                        true
                    } else {
                        false
                    }
                },
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
    ) {
        TubioPill("Cancel", key = "name/cancel", onClick = onDismiss)
        TubioPill("Create", selected = true, key = "name/create") { create() }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { field.requestFocus() }
        keyboard?.show()
    }
}
