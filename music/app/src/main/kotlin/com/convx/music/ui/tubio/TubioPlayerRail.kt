/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import android.animation.ValueAnimator
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.convx.music.R
import com.convx.music.ui.tv.TubioBridge

/** A rail overlay, not a resizing content column. Right/Back return to the originating transport. */
@Composable
internal fun PlayerRail(model: TubioViewModel, rail: FocusRequester, play: FocusRequester) {
    val context = LocalContext.current
    val actions = LocalTubioActions.current
    val memory = LocalFocusMemory.current
    val hostNavigation = TubioBridge.isEmbedded && TubioBridge.hasTvDestinations
    val hideLogo = remember { TubioBridge.embeddedCallbacks?.hideLogo(context) == true }
    val brand = remember(context) { musicBrand(context) }
    var expanded by remember { mutableStateOf(false) }
    // Change the overlay's bounds once: animating width remeasured every label on every frame.
    val width = if (expanded) 248.dp else 96.dp
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        if (!expanded) reveal.snapTo(0f)
        else if (ValueAnimator.areAnimatorsEnabled()) reveal.animateTo(1f, tween(300))
        else reveal.snapTo(1f)
    }

    fun close() {
        val target = memory.pageKey
        if (target == null) play.requestFocus() else memory.restore(target)
    }

    BackHandler(enabled = expanded && actions.overlay == null) { close() }
    if (expanded) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .67f)))
    Column(
        Modifier.width(width).fillMaxHeight()
            .drawWithContent {
                if (!expanded) drawContent()
                else {
                    val edge = 96.dp.toPx()
                    clipRect(right = edge + (size.width - edge) * reveal.value) {
                        this@drawWithContent.drawContent()
                    }
                }
            }
            .onFocusChanged { expanded = it.hasFocus }
            .onPreviewKeyEvent {
                if (it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) {
                    close()
                    true
                } else false
            }
            .focusGroup()
            .background(if (expanded) Color(0xFF151311) else PlayerInk.canvas,
                RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp))
            .padding(start = if (expanded) 21.dp else 27.dp, end = 11.dp, top = 33.dp, bottom = 44.dp),
    ) {
        Row(Modifier.height(42.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!hideLogo) MusicPlayerMark(brand, Modifier.padding(horizontal = 5.dp).size(32.dp))
            if (expanded) TText(brand, tubioText(22f, FontWeight.Bold), Modifier.padding(start = 8.dp))
        }
        Spacer(Modifier.height(43.dp))
        RailItem(TubioIcon.Home, "Home", expanded) { TubioBridge.returnToTv(context, "HOME") }
        RailItem(TubioIcon.Search, "Search", expanded) {
            if (hostNavigation) TubioBridge.returnToTv(context, "SEARCH") else {
                model.showHub()
                model.editSearch = true
            }
        }
        if (hostNavigation) {
            RailItem(TubioIcon.Video, "Subscriptions", expanded) { TubioBridge.returnToTv(context, "SUBSCRIPTIONS") }
        } else {
            RailItem(TubioIcon.History, "History", expanded) { model.selectTab(HubTab.STATS) }
        }
        RailItem(TubioIcon.Library, "Library", expanded) {
            if (hostNavigation) TubioBridge.returnToTv(context, "LIBRARY") else model.selectTab(HubTab.LIBRARY)
        }
        RailItem(TubioIcon.Music, "Music", expanded, rail) { model.selectTab(HubTab.HOME) }
        RailItem(if (hostNavigation) TubioIcon.More else TubioIcon.Compass, if (hostNavigation) "More" else "Explore", expanded) {
            if (hostNavigation) TubioBridge.returnToTv(context, "MORE") else model.selectTab(HubTab.EXPLORE)
        }
        Spacer(Modifier.weight(1f))
        if (hostNavigation) {
            RailItem(TubioIcon.Settings, "Settings", expanded) { TubioBridge.returnToTv(context, "SETTINGS") }
        } else {
            TubioBridge.embeddedCallbacks?.let { bridge ->
                RailItem(TubioIcon.Cast, "Link phone", expanded) { bridge.linkPhone(context) }
            }
        }
        actions.repository.profile?.let {
            RailItem(TubioIcon.Artist, "Profile", expanded) { actions.signIn() }
        }
    }
}

@Composable
private fun RailItem(
    icon: TubioIcon,
    label: String,
    expanded: Boolean,
    selected: FocusRequester? = null,
    click: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val tint = when {
        focused -> PlayerInk.canvas
        selected != null -> PlayerInk.apricot
        else -> Color(0xFF9C9187)
    }
    val plate = when {
        focused -> PlayerInk.focus
        selected != null -> Color(0xFF3A322A)
        else -> Color.Transparent
    }
    Row(
        Modifier.padding(vertical = 7.dp).height(42.dp)
            .then(if (expanded) Modifier.fillMaxWidth() else Modifier.width(42.dp))
            .semantics { contentDescription = label }
            .tubioFocusable(radius = 21.dp, key = "rail/$label", requester = selected,
                scale = 1f, ring = false, onFocus = { focused = it }, onClick = click)
            .clip(if (focused) RoundedCornerShape(13.dp) else CircleShape).background(plate)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TubioGlyph(icon, 24.dp, tint)
        if (expanded) TText(label, tubioText(16f, FontWeight.Medium), color = tint)
    }
}

internal fun musicBrand(context: Context): String {
    val appearance = context.getSharedPreferences("selka_appearance", Context.MODE_PRIVATE)
    return when {
        !appearance.getBoolean("expressive_enabled", false) -> "Tubio"
        appearance.getBoolean("youtube_style", false) -> "YouTube"
        else -> "Mello"
    }
}

/** Use the same mark as the host without creating a dependency from the library back to the app. */
@Composable
internal fun MusicPlayerMark(brand: String, modifier: Modifier) {
    val context = LocalContext.current
    if (brand == "Tubio") {
        val icon = remember(context) { context.applicationInfo.loadIcon(context.packageManager) }
        val loader = LocalTubioActions.current.repository.artwork(context) ?: return
        AsyncImage(model = icon, contentDescription = null, imageLoader = loader, modifier = modifier.clip(CircleShape))
        return
    }
    if (brand == "Mello") {
        Image(painterResource(R.drawable.mello_music_mark), null, modifier)
        return
    }
    Canvas(modifier) {
        val width = size.width
        val height = size.height
        if (brand == "YouTube") {
            drawRoundRect(Color(0xFFFF0033), topLeft = Offset(0f, height * .15f),
                size = androidx.compose.ui.geometry.Size(width, height * .7f),
                cornerRadius = CornerRadius(height * .15f))
            drawPath(Path().apply {
                moveTo(width * .42f, height * .31f)
                lineTo(width * .42f, height * .69f)
                lineTo(width * .69f, height * .5f)
                close()
            }, Color.White)
        } else {
            drawPath(Path().apply {
                moveTo(center.x, 0f)
                quadraticTo(center.x * 1.15f, center.y * .85f, width, center.y)
                quadraticTo(center.x * 1.15f, center.y * 1.15f, center.x, height)
                quadraticTo(center.x * .85f, center.y * 1.15f, 0f, center.y)
                quadraticTo(center.x * .85f, center.y * .85f, center.x, 0f)
                close()
            }, PlayerInk.apricot)
        }
    }
}
