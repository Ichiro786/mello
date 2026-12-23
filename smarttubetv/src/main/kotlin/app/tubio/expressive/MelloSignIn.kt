package app.tubio.expressive

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liskovsoft.smartyoutubetv2.tv.ui.signin.TubioQrCode
import kotlinx.coroutines.delay

/** What the hosting Fragment lets the screen do. Each runs on the main thread. */
interface SignInActions {
    fun retry()
    fun cancel()
    fun openOnTv(url: String)
    fun expired()
    fun finished()
}

/** Owned by the Fragment; only the Compose tree reads [state]. */
class SignInModel {
    private val flow = SignInFlow()
    var state by mutableStateOf(flow.state)
        private set

    fun request() { state = flow.request() }
    fun code(code: String, url: String, qr: String?) { state = flow.code(code, url, qr, System.currentTimeMillis()) }
    fun failed(online: Boolean) { state = flow.failed(System.currentTimeMillis(), online) }
    fun completed() { state = flow.completed() }
    fun tick(now: Long): Boolean {
        val before = state
        state = flow.tick(now)
        return before is SignInState.Waiting && state == SignInState.Expired
    }
}

@Composable
fun MelloSignInScreen(activity: Activity, model: SignInModel, actions: SignInActions) {
    val youtube = remember { ExpressiveBranding.youtubeStyle(activity) }
    val state = model.state
    val primary = remember { FocusRequester() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val kind = state::class
    LaunchedEffect(kind) {
        withFrameNanos { }
        runCatching { primary.requestFocus() }
    }
    if (state is SignInState.Waiting) LaunchedEffect(state.expiresAt) {
        while (true) {
            now = System.currentTimeMillis()
            if (model.tick(now)) {
                actions.expired()
                break
            }
            delay(1000L - now % 1000L)
        }
    }
    if (state == SignInState.SignedIn) LaunchedEffect(Unit) {
        delay(if (MelloMotion.animate()) 1400L else 900L)
        actions.finished()
    }
    TvDesignViewport {
        Box(Modifier.fillMaxSize().background(TvColors.Background), contentAlignment = Alignment.Center) {
            Row(
                Modifier.padding(horizontal = 72.dp, vertical = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                QrPanel(state)
                Column(Modifier.widthIn(max = 460.dp)) {
                    BrandMark(youtube, showName = true)
                    Spacer(Modifier.height(18.dp))
                    SignInCopy(state, now)
                    Spacer(Modifier.height(24.dp))
                    Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (state) {
                            SignInState.Requesting -> SignInButton("Cancel", primary, actions::cancel)
                            is SignInState.Waiting -> {
                                SignInButton("Cancel", primary, actions::cancel)
                                SignInButton("New code", null, actions::retry)
                                SignInButton("Use TV browser", null) { actions.openOnTv(state.qrContent) }
                            }
                            SignInState.Expired -> {
                                SignInButton("Get a new code", primary, actions::retry)
                                SignInButton("Cancel", null, actions::cancel)
                            }
                            is SignInState.Failed -> {
                                SignInButton("Try again", primary, actions::retry)
                                SignInButton("Cancel", null, actions::cancel)
                            }
                            SignInState.SignedIn -> SignInButton("Continue", primary, actions::finished)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrPanel(state: SignInState) {
    Box(
        Modifier.size(300.dp).background(if (state is SignInState.Waiting) Color.White else TvColors.Surface2, RoundedCornerShape(28.dp)),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            is SignInState.Waiting -> {
                val bitmap = remember(state.qrContent) { TubioQrCode.encode(state.qrContent)?.asImageBitmap() }
                if (bitmap != null) Image(
                    bitmap, contentDescription = "QR code for signing in",
                    // One pixel per module: nearest-neighbour keeps every module square and scannable.
                    filterQuality = FilterQuality.None, contentScale = ContentScale.Fit,
                    modifier = Modifier.size(260.dp),
                ) else Text("Use the code →", color = TvColors.Background, fontSize = 18.sp)
            }
            SignInState.Requesting -> MelloLoader(56.dp)
            SignInState.SignedIn -> DoneMark()
            SignInState.Expired, is SignInState.Failed -> Text("!", color = TvColors.Muted, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DoneMark() {
    Canvas(Modifier.size(96.dp)) {
        drawCircle(TvColors.Apricot)
        val w = size.width
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * .30f, w * .52f); lineTo(w * .44f, w * .66f); lineTo(w * .72f, w * .36f)
        }
        drawPath(path, TvColors.Background, style = Stroke(w * .08f, cap = StrokeCap.Round))
    }
}

@Composable
private fun SignInCopy(state: SignInState, now: Long) {
    @Composable fun Title(text: String) = Text(text, color = TvColors.Text, fontSize = 30.sp, lineHeight = 36.sp,
        fontWeight = FontWeight.ExtraBold, modifier = Modifier.semantics { heading() })
    @Composable fun Body(text: String) = Text(text, color = TvColors.Secondary, fontSize = 17.sp, lineHeight = 24.sp)
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        when (state) {
            SignInState.Requesting -> {
                Title("Sign in with your phone")
                Spacer(Modifier.height(10.dp))
                MelloLoadingRow("Getting a code…", fontSize = 17.sp)
            }
            is SignInState.Waiting -> {
                Title("Sign in with your phone")
                Spacer(Modifier.height(10.dp))
                Body("1  Scan the QR code with your phone’s camera.")
                Spacer(Modifier.height(6.dp))
                Body("2  Or go to")
                Text(state.url, color = TvColors.Apricot, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 22.dp, top = 2.dp, bottom = 4.dp))
                Body("    and enter this code:")
                Spacer(Modifier.height(10.dp))
                Row(Modifier.padding(start = 18.dp).semantics(mergeDescendants = true) {
                    contentDescription = "Code " + state.groups.joinToString(" ") { it.toCharArray().joinToString(" ") }
                }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.groups.forEach { group ->
                        Text(group, color = TvColors.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace, letterSpacing = 4.sp,
                            modifier = Modifier.background(TvColors.Surface3, RoundedCornerShape(14.dp))
                                .padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MelloLoader(18.dp)
                    Text("Waiting for your phone · code expires in ${signInRemaining(state, now)}",
                        color = TvColors.Muted, fontSize = 14.sp)
                }
            }
            SignInState.Expired -> {
                Title("This code expired")
                Spacer(Modifier.height(10.dp))
                Body("Codes stay valid for 10 minutes. Get a new one to try again.")
            }
            is SignInState.Failed -> {
                Title(if (state.offline) "You’re offline" else "Couldn’t get a code")
                Spacer(Modifier.height(10.dp))
                Body(if (state.offline) "Check the TV’s internet connection, then try again."
                    else "Nothing was saved. Try again, or cancel to return to Profiles.")
            }
            SignInState.SignedIn -> {
                Title("You’re signed in")
                Spacer(Modifier.height(10.dp))
                Body("Returning to Profiles…")
            }
        }
    }
}

@Composable
private fun SignInButton(label: String, requester: FocusRequester?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        (if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .height(48.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                role = Role.Button, onClick = onClick)
            .drawBehind {
                val r = size.height / 2
                drawRoundRect(if (focused) TvColors.Ring else TvColors.Surface3, cornerRadius = CornerRadius(r))
                if (focused) {
                    val d = 3.dp.toPx()
                    drawRoundRect(TvColors.Ring, Offset(-d, -d), Size(size.width + 2 * d, size.height + 2 * d),
                        CornerRadius(r + d), style = Stroke(1.5.dp.toPx()))
                }
            }
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (focused) TvColors.Background else TvColors.Text, fontSize = 17.sp,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Java entry points for SignInFragment. */
object MelloSignInHost {
    @JvmStatic fun setContent(view: androidx.compose.ui.platform.ComposeView, activity: Activity, model: SignInModel, actions: SignInActions) {
        view.setContent {
            androidx.activity.compose.BackHandler { actions.cancel() }
            MelloSignInScreen(activity, model, actions)
        }
    }

    @JvmStatic fun online(context: android.content.Context?): Boolean = context == null || isOnline(context)
}
