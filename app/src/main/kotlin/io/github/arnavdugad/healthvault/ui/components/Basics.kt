package io.github.arnavdugad.healthvault.ui.components

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.RangeStatus
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.ui.res
import io.github.arnavdugad.healthvault.ui.text
import io.github.arnavdugad.healthvault.ui.theme.Motion
import io.github.arnavdugad.healthvault.ui.theme.meaning

val cs: ColorScheme @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme
val ty: Typography @Composable @ReadOnlyComposable get() = MaterialTheme.typography
/** Digits of equal width, so numbers in a column line up and do not jump while they change. */
val TextStyle.digits get() = copy(fontFeatureSettings = "tnum")
/** Screen margin: 20 dp on phones, more on tablets so that lines stay readable. */
/** Size of the window the app is in, which may be only a part of the screen. */
val windowSize: DpSize @Composable get() = LocalWindowInfo.current.containerDpSize
val gutter: Dp @Composable get() { val w = windowSize.width; return if (w >= 1000.dp) ((w - 940.dp) / 2).coerceAtLeast(32.dp) else if (w >= 720.dp) 48.dp else 20.dp }

@Composable fun Icon(@DrawableRes id: Int, label: String? = null, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 24.dp) = androidx.compose.material3.Icon(painterResource(id), label, modifier.size(size), tint)

/** Gives a little under the finger. */
@Composable fun Modifier.press(source: MutableInteractionSource, by: Float = 0.975f): Modifier { val p by source.collectIsPressedAsState(); val s = animateFloatAsState(if (p) by else 1f, Motion.quick(), label = "press"); return graphicsLayer { scaleX = s.value; scaleY = s.value } }

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, color: Color = cs.surfaceContainer, padding: PaddingValues = PaddingValues(18.dp), content: @Composable ColumnScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }; val shape = RoundedCornerShape(20.dp); val m = if (onClick != null) modifier.press(src) else modifier
    Column(m.clip(shape).background(color).then(if (onClick != null) Modifier.combinedClickable(src, ripple(), role = Role.Button, onLongClick = onLongClick, onClick = onClick) else Modifier).padding(padding), content = content)
}

/** Words with something at their right. In very large print a wide [end] moves below the words, so that neither is squeezed. */
@Composable fun Beside(modifier: Modifier = Modifier, end: @Composable () -> Unit, words: @Composable () -> Unit) { val large = LocalDensity.current.fontScale > 1.3f
    Layout(listOf(words, { Row(verticalAlignment = Alignment.CenterVertically) { end() } }), modifier) { (w, e), c ->
        val loose = c.copy(minWidth = 0, minHeight = 0); val gap = 12.dp.roundToPx(); val right = e.single().measure(loose); val below = large && right.width > c.maxWidth * 0.36f
        val left = w.single().measure(loose.copy(maxWidth = if (below) c.maxWidth else (c.maxWidth - right.width - gap).coerceAtLeast(0)))
        val h = if (below) left.height + gap / 2 + right.height else maxOf(left.height, right.height)
        layout(c.maxWidth, h) { if (below) { left.placeRelative(0, 0); right.placeRelative(0, left.height + gap / 2) } else { left.placeRelative(0, (h - left.height) / 2); right.placeRelative(c.maxWidth - right.width, (h - right.height) / 2) } }
    }
}
/** Rows that belong together share one surface, with hairlines between them. */
@Composable fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainer), content = content)
@Composable fun Hairline(start: Dp = 18.dp) = HorizontalDivider(Modifier.padding(start = start), 1.dp, cs.outlineVariant)

@Composable
fun Item(title: String, modifier: Modifier = Modifier, sub: String? = null, @DrawableRes icon: Int? = null, tint: Color = cs.primary, onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, subColor: Color = cs.onSurfaceVariant, leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().then(if (onClick != null) Modifier.combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick) else Modifier).heightIn(min = 62.dp).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) } else if (icon != null) { Icon(icon, tint = tint); Spacer(Modifier.width(16.dp)) }
        val words = @Composable { Column { Text(title, style = ty.titleMedium, color = cs.onSurface); if (!sub.isNullOrBlank()) Text(sub, style = ty.bodySmall, color = subColor) } }
        if (trailing != null) Beside(Modifier.weight(1f), trailing, words) else Box(Modifier.weight(1f)) { words() }
        if (trailing == null && onClick != null) Icon(R.drawable.ic_chevron_right, tint = cs.outline, size = 20.dp)
    }
}

@Composable fun SwitchItem(title: String, sub: String? = null, @DrawableRes icon: Int? = null, on: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    val h = LocalHapticFeedback.current; fun go(v: Boolean) { h.performHapticFeedback(if (v) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); change(v) }
    Row(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = ::go).heightIn(min = 62.dp).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, tint = cs.primary); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) { Text(title, style = ty.titleMedium); if (sub != null) Text(sub, style = ty.bodySmall, color = cs.onSurfaceVariant) }
        Spacer(Modifier.width(12.dp)); Switch(on, null, enabled = enabled)
    }
}

@Composable fun SectionTitle(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) = Row(modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f).semantics { heading() }, style = ty.titleLarge)
    if (action != null) TextButton(onAction, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(action, style = ty.labelLarge) }
}

// ---- buttons ----------------------------------------------------------------------------------------------------------

@Composable fun PrimaryButton(label: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true, busy: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Button(onClick, modifier.heightIn(min = 54.dp).press(src), enabled && !busy, RoundedCornerShape(16.dp), interactionSource = src, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp), colors = if (danger) ButtonDefaults.buttonColors(cs.error, cs.onError) else ButtonDefaults.buttonColors()) {
        AnimatedContent(busy, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "busy") { b -> if (b) CircularProgressIndicator(Modifier.size(22.dp), cs.onSurface, 2.5.dp) else Row(verticalAlignment = Alignment.CenterVertically) { if (icon != null) { Icon(icon, size = 21.dp); Spacer(Modifier.width(9.dp)) }; Text(label, style = ty.labelLarge, textAlign = TextAlign.Center) } }
    }
}
@Composable fun SoftButton(label: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    FilledTonalButton(onClick, modifier.heightIn(min = 48.dp).press(src), enabled, RoundedCornerShape(14.dp), interactionSource = src, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp), colors = if (danger) ButtonDefaults.filledTonalButtonColors(cs.errorContainer, cs.onErrorContainer) else ButtonDefaults.filledTonalButtonColors(cs.secondaryContainer, cs.onSecondaryContainer)) { if (icon != null) { Icon(icon, size = 20.dp); Spacer(Modifier.width(8.dp)) }; Text(label, style = ty.labelLarge, textAlign = TextAlign.Center) }
}
@Composable fun RoundButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, filled: Boolean = false, tint: Color = Color.Unspecified, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, modifier.size(48.dp), enabled, colors = if (filled) IconButtonDefaults.iconButtonColors(cs.surfaceContainer, cs.onSurface) else IconButtonDefaults.iconButtonColors()) { Icon(icon, label, tint = if (tint == Color.Unspecified) LocalContentColor.current else tint) }

/** One of a few. The marker slides to the choice. */
@Composable fun <T> Segments(options: List<T>, selected: T, label: @Composable (T) -> String, modifier: Modifier = Modifier, choose: (T) -> Unit) {
    val h = LocalHapticFeedback.current; val i = options.indexOf(selected).coerceAtLeast(0); val at by animateFloatAsState(i.toFloat(), Motion.soft(), label = "segment"); val fill = cs.surfaceContainer
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHighest).padding(4.dp).drawBehind { val w = size.width / options.size; drawRoundRect(fill, Offset(w * at, 0f), androidx.compose.ui.geometry.Size(w, size.height), androidx.compose.ui.geometry.CornerRadius(11.dp.toPx())) }) {
        options.forEach { o -> Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(11.dp)).selectable(o == selected, role = Role.RadioButton) { if (o != selected) h.performHapticFeedback(HapticFeedbackType.SegmentTick); choose(o) }.padding(horizontal = 6.dp, vertical = 8.dp), Alignment.Center) { Text(label(o), style = ty.titleSmall, color = if (o == selected) cs.onSurface else cs.onSurfaceVariant, textAlign = TextAlign.Center) } }
    }
}

@Composable fun Choice(label: String, on: Boolean, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) cs.primary else cs.surfaceContainer, label = "chip"); val fg by animateColorAsState(if (on) cs.onPrimary else cs.onSurface, label = "chipText")
    Row(modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(12.dp)).background(bg).selectable(on, role = Role.Checkbox, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        AnimatedVisibility(on, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) { Icon(R.drawable.ic_check, tint = fg, size = 18.dp, modifier = Modifier.padding(end = 0.dp)) }
        if (on) Spacer(Modifier.width(6.dp)) else if (icon != null) { Icon(icon, tint = cs.primary, size = 18.dp); Spacer(Modifier.width(8.dp)) }
        Text(label, style = ty.titleSmall, color = fg)
    }
}
@Composable fun ChoiceRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = content)
@Composable fun ChoiceFlow(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) = FlowRow(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), content = content)

// ---- text input --------------------------------------------------------------------------------------------------------

@Composable
fun Field(value: String, change: (String) -> Unit, label: String, modifier: Modifier = Modifier, hint: String? = null, type: KeyboardType = KeyboardType.Text, lines: Int = 1, error: String? = null, suggested: Boolean = false, readOnly: Boolean = false, max: Int = 400, transform: VisualTransformation = VisualTransformation.None, keys: KeyboardActions = KeyboardActions.Default, options: KeyboardOptions? = null, below: String? = null, trailing: (@Composable () -> Unit)? = null) = Column(modifier.fillMaxWidth()) {
    OutlinedTextField(value, { if (it.length <= max) change(it) }, Modifier.fillMaxWidth(), label = { Text(label) }, placeholder = hint?.let { { Text(it, color = cs.outline) } }, isError = error != null, readOnly = readOnly, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 10, shape = RoundedCornerShape(14.dp), textStyle = ty.bodyLarge, visualTransformation = transform,
        keyboardOptions = options ?: KeyboardOptions(capitalization = if (type == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, keyboardType = type, autoCorrectEnabled = false), keyboardActions = keys,
        trailingIcon = trailing ?: if (suggested) { { Icon(R.drawable.ic_spark, stringResource(R.string.suggested_from_the_document), tint = cs.primary, size = 20.dp) } } else null,
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = cs.surfaceContainer, focusedContainerColor = cs.surfaceContainer, errorContainerColor = cs.surfaceContainer, unfocusedBorderColor = cs.outlineVariant))
    AnimatedVisibility(error != null) { Text(error.orEmpty(), Modifier.padding(start = 14.dp, top = 4.dp), cs.error, style = ty.bodySmall) }
    if (error == null && below != null) Text(below, Modifier.padding(start = 14.dp, top = 4.dp), cs.onSurfaceVariant, style = ty.bodySmall)
}
@Composable fun Label(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(top = 6.dp, bottom = 2.dp), style = ty.titleSmall, color = cs.onSurfaceVariant)

// ---- status ------------------------------------------------------------------------------------------------------------

@Composable fun RangeStatus.colors(): Pair<Color, Color> = when (this) { RangeStatus.WITHIN -> meaning.within to meaning.withinSoft; RangeStatus.ABOVE, RangeStatus.DIFFERS -> meaning.above to meaning.aboveSoft; RangeStatus.BELOW -> meaning.below to meaning.belowSoft; RangeStatus.UNKNOWN -> cs.onSurfaceVariant to cs.surfaceContainerHigh }
val RangeStatus.icon get() = when (this) { RangeStatus.WITHIN -> R.drawable.ic_check; RangeStatus.ABOVE -> R.drawable.ic_arrow_up; RangeStatus.BELOW -> R.drawable.ic_arrow_down; RangeStatus.DIFFERS -> R.drawable.ic_info; RangeStatus.UNKNOWN -> R.drawable.ic_minus }
@Composable fun StatusTag(s: RangeStatus, modifier: Modifier = Modifier) { val (fg, bg) = s.colors(); Tag(text(s.res), modifier, s.icon, fg, bg) }
@Composable fun Tag(label: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, fg: Color = cs.onSecondaryContainer, bg: Color = cs.secondaryContainer) = Row(modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { if (icon != null) Icon(icon, tint = fg, size = 14.dp); Text(label, style = ty.labelMedium, color = fg) }

/** A short remark that is not an error: what something means, or what it does not. */
@Composable fun Note(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int = R.drawable.ic_info, warm: Boolean = false) = Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (warm) cs.tertiaryContainer else cs.surfaceContainerHigh).padding(14.dp), Arrangement.spacedBy(12.dp)) { val c = if (warm) cs.onTertiaryContainer else cs.onSurfaceVariant; Icon(icon, tint = c, size = 20.dp); Text(text, style = ty.bodySmall, color = c) }

// ---- people ------------------------------------------------------------------------------------------------------------

val LocalPhotos = staticCompositionLocalOf<suspend (String, Int) -> ImageBitmap?> { { _, _ -> null } }
@Composable fun rememberPhoto(name: String?, width: Int): ImageBitmap? { val load = LocalPhotos.current; return produceState<ImageBitmap?>(null, name, width) { value = name?.let { load(it, width) } }.value }

@Composable fun Avatar(p: Profile, size: Dp = 44.dp, modifier: Modifier = Modifier) {
    val (bg, fg) = meaning.people[Math.floorMod(p.hue, 8)]; val img = rememberPhoto(p.photo, 320)
    Box(modifier.size(size).clip(CircleShape).background(bg).clearAndSetSemantics { }, Alignment.Center) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(initials(p.name), color = fg, style = ty.titleMedium.copy(fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.38f).toSp() }), maxLines = 1)
        if (p.locked && img == null) Box(Modifier.fillMaxSize().background(bg.copy(alpha = 0f)))
    }
}
private fun initials(n: String) = n.trim().split(' ').filter { it.isNotBlank() }.let { w -> if (w.isEmpty()) "?" else (w.first().take(1) + if (w.size > 1) w.last().take(1) else "").uppercase() }

/** The family at a glance. The chosen one opens up to show the name. */
@Composable fun PeopleStrip(people: List<Profile>, selected: Profile?, modifier: Modifier = Modifier, everyone: Boolean = true, choose: (Profile?) -> Unit) {
    if (people.size < 2 && everyone) return
    val h = LocalHapticFeedback.current; val g = gutter
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = g), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        @Composable fun Pill(on: Boolean, name: String, click: () -> Unit, face: @Composable () -> Unit) {
            val bg by animateColorAsState(if (on) cs.onSurface else cs.surfaceContainer, label = "pill"); val fg = if (on) cs.surface else cs.onSurface
            Row(Modifier.height(52.dp).clip(CircleShape).background(bg).selectable(on, role = Role.Tab) { h.performHapticFeedback(HapticFeedbackType.SegmentTick); click() }.padding(5.dp).semantics { if (!on) contentDescription = name }, verticalAlignment = Alignment.CenterVertically) {
                face(); AnimatedVisibility(on, enter = expandHorizontally(Motion.soft()) + fadeIn(), exit = shrinkHorizontally(Motion.soft()) + fadeOut()) { Text(name, Modifier.padding(start = 10.dp, end = 13.dp), fg, style = ty.titleSmall, maxLines = 1) }
            }
        }
        if (everyone) Pill(selected == null, stringResource(R.string.whole_family), { choose(null) }) { Box(Modifier.size(42.dp).clip(CircleShape).background(cs.primaryContainer), Alignment.Center) { Icon(R.drawable.ic_family, tint = cs.onPrimaryContainer, size = 22.dp) } }
        people.forEach { p -> key(p.id) { Pill(selected?.id == p.id, p.name, { choose(p) }) { Avatar(p, 42.dp) } } }
    }
}

// ---- page scaffolding --------------------------------------------------------------------------------------------------

/** One scrolling page. The large title scrolls away and the small one in the bar takes over. */
@Composable
fun Screen(title: String, back: (() -> Unit)? = null, modifier: Modifier = Modifier, sub: String? = null, state: LazyListState = rememberLazyListState(), actions: @Composable RowScope.() -> Unit = {}, bottom: (@Composable () -> Unit)? = null, spacing: Dp = 12.dp, big: Boolean = true, content: LazyListScope.() -> Unit) {
    val scrolled by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 90 } }; val g = gutter
    val shown by animateFloatAsState(if (scrolled || !big) 1f else 0f, tween(180), label = "title"); val nav = LocalBarPadding.current
    Column(modifier.fillMaxSize().background(cs.background)) {
        Column(Modifier.background(cs.background)) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (back != null) RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.back), onClick = back) else Spacer(Modifier.width(12.dp))
                Text(title, Modifier.weight(1f).padding(start = 4.dp).graphicsLayer { alpha = shown; translationY = (1 - shown) * 14.dp.toPx() }.then(if (big && !scrolled) Modifier.clearAndSetSemantics { } else Modifier.semantics { heading() }), style = ty.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                actions()
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = shown * if (scrolled) 1f else 0f))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().then(if (bottom != null) Modifier else Modifier.imePadding()), state, PaddingValues(start = g, end = g, bottom = if (bottom != null) 20.dp else nav + 28.dp), verticalArrangement = Arrangement.spacedBy(spacing)) {
            if (big) item("title") { Column(Modifier.padding(bottom = 6.dp)) { Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = ty.headlineLarge); if (sub != null) Text(sub, Modifier.padding(top = 4.dp), cs.onSurfaceVariant, style = ty.bodyMedium) } }
            content()
        }
        if (bottom != null) Column(Modifier.fillMaxWidth().background(cs.background).padding(horizontal = g).padding(top = 10.dp).navigationBarsPadding().imePadding().padding(bottom = 14.dp)) { bottom() }
    }
}
/** Room the bottom bar takes, so that lists can end above it. */
val LocalBarPadding = compositionLocalOf { 0.dp }

@Composable fun Empty(@DrawableRes icon: Int, title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) = Column(modifier.fillMaxWidth().padding(vertical = 34.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val t = rememberInfiniteTransition(label = "empty"); val b by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3600), RepeatMode.Reverse), label = "breath"); val c = cs.primary
    Box(Modifier.size(132.dp).drawBehind { for (i in 0..2) drawCircle(c.copy(alpha = 0.10f - i * 0.028f), size.minDimension * (0.27f + i * (0.075f + 0.02f * b))) }, Alignment.Center) { Icon(icon, tint = c, size = 38.dp) }
    Text(title, Modifier.padding(top = 10.dp).semantics { heading() }, style = ty.titleLarge, textAlign = TextAlign.Center)
    Text(text, Modifier.padding(top = 6.dp).widthIn(max = 360.dp), cs.onSurfaceVariant, style = ty.bodyMedium, textAlign = TextAlign.Center)
    if (action != null) SoftButton(action, Modifier.padding(top = 18.dp), onClick = onAction)
}

@Composable fun Skeleton(modifier: Modifier = Modifier, height: Dp = 84.dp) { val t = rememberInfiniteTransition(label = "skeleton"); val x by t.animateFloat(-0.6f, 1.6f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x"); val a = cs.surfaceContainerHighest; val b = cs.surfaceContainer
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(20.dp)).drawBehind { drawRect(Brush.linearGradient(listOf(b, a, b), Offset(size.width * (x - 0.35f), 0f), Offset(size.width * (x + 0.35f), 0f))) }) }

/** Drawn once, when something is safely done. */
@Composable fun DoneMark(size: Dp = 92.dp, color: Color = cs.primary) { val p = remember { Animatable(0f) }; val s = remember { Animatable(0.7f) }; val h = LocalHapticFeedback.current; val soft = cs.primaryContainer
    LaunchedEffect(Unit) { s.animateTo(1f, Motion.lively()) }; LaunchedEffect(Unit) { p.animateTo(1f, tween(420, 120)); h.performHapticFeedback(HapticFeedbackType.Confirm) }
    Canvas(Modifier.size(size).graphicsLayer { scaleX = s.value; scaleY = s.value }) { drawCircle(soft); val w = this.size.width; val full = Path().apply { moveTo(w * .30f, w * .52f); lineTo(w * .45f, w * .66f); lineTo(w * .71f, w * .37f) }; val part = Path(); PathMeasure().apply { setPath(full, false); getSegment(0f, length * p.value, part, true) }; drawPath(part, color, style = Stroke(w * .075f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

@Composable fun Ask(title: String, text: String, yes: String, danger: Boolean = false, dismiss: () -> Unit, confirm: () -> Unit) = AlertDialog(dismiss, { TextButton({ dismiss(); confirm() }) { Text(yes, color = if (danger) cs.error else cs.primary, style = ty.labelLarge) } }, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel), style = ty.labelLarge) } }, title = { Text(title, style = ty.headlineSmall) }, text = { Text(text, style = ty.bodyMedium) }, containerColor = cs.surfaceContainer)

@Composable fun Sheet(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) { val s = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(dismiss, sheetState = s, containerColor = cs.background) { Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp), Arrangement.spacedBy(12.dp)) { Text(title, Modifier.semantics { heading() }, style = ty.headlineSmall); content() } } }

/** Lets a row of cards run to the edges of the screen although the list around it has margins. */
fun Modifier.bleed(by: Dp) = layout { m, c -> val x = by.roundToPx(); val p = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + 2 * x)); layout(c.maxWidth, p.height) { p.place(-x, 0) } }
@Composable fun Modifier.pressable(onClick: () -> Unit): Modifier { val s = remember { MutableInteractionSource() }; return press(s, 0.96f).clickable(s, null, role = Role.Button, onClick = onClick) }
