package com.tessellators.reader.ui.reader

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tessellators.reader.R
import com.tessellators.reader.ui.text.percent
import kotlin.math.roundToInt

private const val FADE_MS = 180
/** For what has to answer a touch or make way for the page. */
const val QUICK_FADE_MS = 120

val PageMode.label get() = when (this) {
    PageMode.Original -> R.string.mode_original
    PageMode.Paper -> R.string.mode_paper
    PageMode.Dark -> R.string.mode_dark
    PageMode.Calm -> R.string.mode_calm
}

/** The page mode as an effect on an already rendered layer; null leaves pages as authored. */
fun PageMode.renderEffect(): RenderEffect? = matrices.fold<FloatArray, RenderEffect?>(null) { inner, m ->
    val filter = ColorMatrixColorFilter(ColorMatrix(m))
    if (inner == null) RenderEffect.createColorFilterEffect(filter)
    else RenderEffect.createColorFilterEffect(filter, inner)
}

/** Opaque, so page text never shines through. A Surface keeps touches between two buttons from reaching the page. */
@Composable
private fun Bar(modifier: Modifier, sides: WindowInsetsSides, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + sides)),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
fun BoxScope.FadingBar(
    visible: Boolean, alignment: Alignment, sides: WindowInsetsSides, content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible, Modifier.align(alignment), enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS)),
    ) { Bar(Modifier, sides, content) }
}

@Composable
private fun BarButton(@DrawableRes icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(painterResource(icon), contentDescription = label) }
}

/** With [checked], the action switches something on and off. */
class MenuAction(val label: Int, @get:DrawableRes val icon: Int, val checked: Boolean? = null, val onClick: () -> Unit)

@Composable
fun TopBar(title: String, actions: List<MenuAction>, menuOpen: Boolean, onMenu: (Boolean) -> Unit, onBack: () -> Unit) {
    Row(Modifier.padding(horizontal = 4.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton(R.drawable.ic_back, stringResource(R.string.back), onClick = onBack)
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Box {
            BarButton(R.drawable.ic_more, stringResource(R.string.more)) { onMenu(true) }
            DropdownMenu(
                expanded = menuOpen, onDismissRequest = { onMenu(false) }, shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                actions.forEach { action ->
                    DropdownMenuItem(
                        text = { Text(stringResource(action.label), style = MaterialTheme.typography.bodyLarge) },
                        leadingIcon = { Icon(painterResource(action.icon), null) },
                        trailingIcon = action.checked?.let { on -> { Checkbox(checked = on, onCheckedChange = null) } },
                        onClick = { onMenu(false); action.onClick() },
                        modifier = Modifier.widthIn(min = 200.dp).semantics {
                            action.checked?.let { toggleableState = ToggleableState(it); role = Role.Checkbox }
                        },
                    )
                }
            }
        }
    }
}

/** Everything used while reading, within reach of the thumb: a floating card like the Player's. */
@Composable
fun BoxScope.BottomCard(visible: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible, Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(tween(FADE_MS)) + slideInVertically(tween(FADE_MS)) { it / 6 },
        exit = fadeOut(tween(FADE_MS)) + slideOutVertically(tween(FADE_MS)) { it / 6 },
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(28.dp),
            shadowElevation = 6.dp,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .then(modifier)
                .widthIn(max = 640.dp)
                .fillMaxWidth(),
        ) { Column(Modifier.padding(bottom = 8.dp)) { content() } }
    }
}

/** Icon and word, because an icon alone has to be learned first. */
@Composable
fun ActionRow(actions: List<MenuAction>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        actions.forEach { action ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, onClick = action.onClick)
                    .heightIn(min = 56.dp)
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Icon(painterResource(action.icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(action.label),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Slider and "12 / 240". While dragging, [onScrub] reports every page the thumb passes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Scrubber(
    page: Int,
    pageCount: Int,
    scrubbing: Int?,
    onScrub: (Int) -> Unit,
    onScrubEnd: () -> Unit,
    onGoTo: () -> Unit,
) {
    val shown = scrubbing ?: page
    Row(
        Modifier
            .widthIn(max = 840.dp)
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp)
            .heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pageCount > 1) {
            val label = stringResource(R.string.page_slider)
            val state = stringResource(R.string.page_x_of_y, shown + 1, pageCount)
            val slider = remember(pageCount) {
                SliderState(shown.toFloat(), trackRange = 0f..(pageCount - 1).toFloat())
            }
            LaunchedEffect(slider, page, scrubbing) { if (scrubbing == null) slider.value = page.toFloat() }
            Slider(
                state = slider,
                onValueChange = {
                    slider.value = it
                    onScrub(it.roundToInt().coerceIn(0, pageCount - 1))
                },
                onValueChangeFinished = onScrubEnd,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = label; stateDescription = state },
            )
        } else {
            Box(Modifier.weight(1f))
        }
        TextButton(onClick = onGoTo, enabled = pageCount > 1, modifier = Modifier.padding(start = 8.dp)) {
            Text(
                stringResource(R.string.page_counter, shown + 1, pageCount),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Slider and "42 %", for texts without pages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScrubber(progress: Float, onScrub: (Float) -> Unit, onScrubEnd: () -> Unit) {
    val label = stringResource(R.string.position_slider)
    val state = stringResource(R.string.share_of_text, percent(progress))
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp).heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val slider = remember { SliderState(progress, trackRange = 0f..1f) }
        LaunchedEffect(slider, progress) { slider.value = progress }
        Slider(
            state = slider,
            onValueChange = { slider.value = it; onScrub(it) },
            onValueChangeFinished = onScrubEnd,
            modifier = Modifier.weight(1f).semantics { contentDescription = label; stateDescription = state },
        )
        Text(
            state,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.End,
            modifier = Modifier.padding(start = 8.dp).widthIn(min = 52.dp).clearAndSetSemantics {},
        )
    }
}

@Composable
fun SearchBar(
    state: SearchState,
    onQuery: (String) -> Unit,
    onStep: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    // Local text keeps typing smooth; the search itself is debounced in the view model.
    var text by remember { mutableStateOf(state.query) }
    LaunchedEffect(Unit) { if (state.query.isEmpty()) focus.requestFocus() }
    Column(Modifier.padding(horizontal = 4.dp)) {
        Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            BarButton(R.drawable.ic_close, stringResource(R.string.close), onClick = onClose)
            TextField(
                value = text,
                onValueChange = { text = it; onQuery(it) },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
        }
        if (state.query.isNotBlank()) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        state.failed -> stringResource(R.string.search_failed)
                        state.matches.isNotEmpty() ->
                            stringResource(R.string.search_count, state.current + 1, state.matches.size)
                        state.running -> stringResource(R.string.search_running)
                        else -> stringResource(R.string.search_none)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                val any = state.matches.isNotEmpty()
                BarButton(R.drawable.ic_up, stringResource(R.string.search_previous), any) {
                    keyboard?.hide(); onStep(false)
                }
                BarButton(R.drawable.ic_down, stringResource(R.string.search_next), any) {
                    keyboard?.hide(); onStep(true)
                }
            }
        }
    }
}

/** Small label on the page: the page number while scrubbing, the name of a new page mode. */
@Composable
fun BoxScope.Pill(text: String?, modifier: Modifier = Modifier) {
    // Keeps the last text while fading out.
    var last by remember { mutableStateOf("") }
    if (text != null && text != last) last = text
    AnimatedVisibility(
        text != null, modifier.align(Alignment.Center), enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS)),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Text(
                last,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
fun BoxScope.ReturnButton(text: String?, modifier: Modifier, onClick: () -> Unit) {
    var last by remember { mutableStateOf("") }
    if (text != null && text != last) last = text
    AnimatedVisibility(
        text != null, modifier.align(Alignment.BottomCenter),
        enter = fadeIn(tween(FADE_MS)), exit = fadeOut(tween(FADE_MS)),
    ) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(last, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Thin vertical level shown while dimming. [level] is read only when drawing. */
@Composable
fun BoxScope.DimIndicator(visible: Boolean, level: () -> Float) {
    AnimatedVisibility(
        visible, Modifier.align(Alignment.CenterStart), enter = fadeIn(tween(QUICK_FADE_MS)), exit = fadeOut(tween(FADE_MS)),
    ) {
        Box(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(start = 24.dp)
                .fillMaxHeight(0.4f)
                .width(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.outlineVariant)
                .drawLevel(MaterialTheme.colorScheme.primary, level),
        )
    }
}
