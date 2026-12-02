package com.example.esphomecontroller

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * Window insets: one set of rules for the whole app, so content never hides behind the phone's own status bar,
 * navigation bar (3 buttons, gesture handle or none, any height), display cutout or keyboard. All sizes are read from
 * the system at runtime; nothing is tuned for one phone.
 *
 * - The activity is edge to edge (MainActivity.enableEdgeToEdge, adjustResize). [AppScreen] applies insets once: the
 *   status bar on top, imePadding so the keyboard shrinks the page area, and the app's bottom bar pads itself for the
 *   system navigation bar and hides while typing. Wide windows (landscape, or at least 600 dp) use a navigation rail
 *   on the left instead, padded for the left inset; pages stay inside the horizontal safe-drawing insets
 *   ([LocalPageSideInsets]) while backgrounds such as the header tint still reach the screen edges.
 * - Pages reach the bottom of the screen; their scrolling lists run behind the system buttons and only the end of the
 *   content is kept clear, through [LocalPageBottomInset] ([pageContentPadding], [pageBottomPadding]). A page never pads
 *   its container for the navigation bar (that leaves an empty band).
 * - Full-screen dialogs and bottom sheets are layers in the activity's own window ([OverlayHost]), not separate
 *   windows: Android keeps dialog and sheet windows between the system bars on some phones (checked on a Samsung with
 *   `dumpsys window`), while Compose sizes their content to the whole display, so the bottom ran under the buttons and
 *   a sheet could not reach the screen edge. Layers get the same insets as pages.
 * - AlertDialogs and DropdownMenus are small floating windows that Android places inside the bars; they need nothing.
 */

/**
 * How much a page's scrolling content must leave free below its last item: zero while the app's bottom navigation
 * bar is shown (the bar already sits above the system buttons), otherwise the system navigation bar's height as
 * reported by the phone. The keyboard is handled by the page area shrinking above it, so this never includes it.
 */
val LocalPageBottomInset = compositionLocalOf { 0.dp }

/**
 * The horizontal insets [AppScreen] keeps a page's content inside (system buttons or camera cutout at the sides in
 * landscape; zero where the navigation rail already covers that side). Content is laid out within them; only
 * backgrounds that must reach the screen edge, like the [ScreenHeader] tint, extend past them.
 */
@Immutable
data class PageSideInsets(val start: Dp = 0.dp, val end: Dp = 0.dp)

val LocalPageSideInsets = compositionLocalOf { PageSideInsets() }

/** Content padding for a page's lazy list: [bottom] of breathing room after the last item plus [LocalPageBottomInset]. */
@Composable
fun pageContentPadding(top: Dp = 0.dp, bottom: Dp = PageFade) = PaddingValues(top = top, bottom = maxOf(bottom, PageFade) + LocalPageBottomInset.current)

/** The same for a `verticalScroll` column: apply after `verticalScroll` so the space is inside the scrolled content. */
@Composable
fun Modifier.pageBottomPadding(extra: Dp = PageFade) = padding(bottom = extra + LocalPageBottomInset.current)

/**
 * Height of the fade at the bottom of every page: content fades out over this height and is fully gone where the
 * bottom bar or the system buttons start, so a list that continues below reads as "more below" instead of being
 * cut off. Page lists end with at least this much space ([pageContentPadding]), so their last item is never faded.
 */
val PageFade = 32.dp

/**
 * Fades this page's content out over [PageFade] above [LocalPageBottomInset] and hides it below (behind the system
 * buttons). Applied once, by AppScreen to the page area and by [FullScreenDialog]; backgrounds behind the page are not
 * affected.
 */
@Composable
fun Modifier.pageBottomFade(): Modifier {
    val inset = LocalPageBottomInset.current
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val end = size.height - inset.toPx()
        val start = end - PageFade.toPx()
        drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, // raw colour: alpha mask for the fade, not a visible colour
            startY = start, endY = end), topLeft = Offset(0f, start), size = Size(size.width, size.height - start), blendMode = BlendMode.DstIn)
    }
}

/** The system navigation bar's height that is not covered by the keyboard (zero while the keyboard is open). */
@Composable
fun navigationBarBelowKeyboard(): Dp = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()

/** Full-screen layers shown above the app's pages, drawn last in [AppScreen]'s root. */
@Stable
class OverlayHost {
    internal class Layer { var content: (@Composable () -> Unit)? by mutableStateOf(null) }
    internal val layers = mutableStateListOf<Layer>()

    @Composable
    fun Render() { layers.forEach { layer -> key(layer) { layer.content?.invoke() } } }
}

val LocalOverlayHost = staticCompositionLocalOf<OverlayHost> { error("No OverlayHost provided") }

/** Shows [content] as a layer over the whole app while this composable is in the composition; system back calls [onBack]. */
@Composable
private fun OverlayLayer(onBack: () -> Unit, content: @Composable () -> Unit) {
    val host = LocalOverlayHost.current
    val layer = remember { OverlayHost.Layer() }
    BackHandler(onBack = onBack)
    SideEffect { layer.content = content }
    DisposableEffect(host, layer) {
        host.layers += layer
        onDispose { host.layers -= layer }
    }
}

/**
 * A full-screen page over the whole app, closed by system back via [onDismiss]. Top and sides stay inside the status
 * bar and cutout, the area shrinks above the keyboard, and the bottom runs behind the system buttons with
 * [LocalPageBottomInset] set, so its list uses [pageContentPadding]. Underlying pages do not receive touches.
 */
@Composable
fun FullScreenDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) = OverlayLayer(onDismiss) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        CompositionLocalProvider(LocalPageBottomInset provides navigationBarBelowKeyboard()) {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding().pageBottomFade().then(modifier),
                verticalArrangement = verticalArrangement,
                content = content,
            )
        }
    }
}

/**
 * A modal bottom sheet drawn as a layer of the app window: it slides up fully open, its background reaches the bottom
 * screen edge behind the system buttons, and its scrolling content ends above them (and above the keyboard). Close it
 * by tapping the scrim, system back, or dragging it down (on the handle, or from the top of its content). [onDismiss]
 * runs after the closing animation; the caller then removes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    // Offset of the sheet below its open position, in px; starts off screen and slides in once its height is known.
    val offset = remember { Animatable(Float.MAX_VALUE) }
    var height by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    fun close() {
        if (closing) return
        closing = true
        scope.launch { offset.animateTo(height, tween(200)); dismiss() }
    }
    fun settle(velocity: Float) {
        if (offset.value > height * 0.35f || velocity > 1500f) close() else scope.launch { offset.animateTo(0f, tween(200)) }
    }
    LaunchedEffect(height > 0f) { if (height > 0f && !closing) { offset.snapTo(height); offset.animateTo(0f, tween(250)) } }
    // Dragging down at the top of the content moves the sheet; dragging up first moves an offset sheet back up.
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0 && offset.value > 0f && source == NestedScrollSource.UserInput) {
                    val used = maxOf(available.y, -offset.value)
                    scope.launch { offset.snapTo(offset.value + used) }
                    return Offset(0f, used)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0 && source == NestedScrollSource.UserInput) {
                    scope.launch { offset.snapTo(offset.value + available.y) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset.value > 0f) { settle(available.y); return available }
                return Velocity.Zero
            }
        }
    }
    val dragState = rememberDraggableState { delta -> scope.launch { offset.snapTo(maxOf(0f, offset.value + delta)) } }

    val palette = LocalAppColors.current
    OverlayLayer(onBack = ::close) {
        val visible = if (height > 0f) (1f - offset.value / height).coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxSize()) {
            // The scrim and the sheet are siblings, so touches on the sheet never reach the scrim.
            Box(Modifier.fillMaxSize().background(palette.scrim.copy(alpha = palette.scrim.alpha * visible)).pointerInput(Unit) { detectTapGestures { close() } })
            Surface(
                Modifier.align(Alignment.BottomCenter).statusBarsPadding().padding(top = 24.dp).imePadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = 640.dp).fillMaxWidth()
                    .onSizeChanged { height = it.height.toFloat() }
                    .offset { IntOffset(0, offset.value.coerceAtMost(if (height > 0f) height else 100_000f).roundToInt()) }
                    .pointerInput(Unit) { detectTapGestures { } }, // touches between controls do not fall through
                shape = BottomSheetDefaults.ExpandedShape,
                color = palette.sheet,
            ) {
                Column {
                    Box(
                        Modifier.fillMaxWidth().draggable(dragState, Orientation.Vertical, onDragStopped = { settle(it) }),
                        contentAlignment = Alignment.Center,
                    ) { BottomSheetDefaults.DragHandle() }
                    CompositionLocalProvider(LocalPageBottomInset provides navigationBarBelowKeyboard()) {
                        Column(
                            Modifier.fillMaxWidth().nestedScroll(nested).verticalScroll(rememberScrollState()).then(modifier).pageBottomPadding(0.dp),
                            verticalArrangement = verticalArrangement,
                            content = content,
                        )
                    }
                }
            }
        }
    }
}
