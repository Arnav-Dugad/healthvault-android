package io.github.arnavdugad.healthvault.ui.components

import io.github.arnavdugad.healthvault.core.lab.Units
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.lab.TrendPoint
import io.github.arnavdugad.healthvault.data.db.Document
import io.github.arnavdugad.healthvault.data.db.LabResult
import io.github.arnavdugad.healthvault.data.db.OcrState
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.data.repo.*
import io.github.arnavdugad.healthvault.ui.Format
import io.github.arnavdugad.healthvault.ui.icon
import io.github.arnavdugad.healthvault.ui.res
import io.github.arnavdugad.healthvault.ui.shared
import io.github.arnavdugad.healthvault.ui.text

/** The first page in small. It grows into the page itself when the document is opened. */
@Composable fun Thumb(d: Document, modifier: Modifier = Modifier, width: Int = 360, radius: Dp = 10.dp) {
    val img = rememberPhoto(d.thumb, width); val shape = RoundedCornerShape(radius)
    Box(modifier.shared("page-${d.id}").clip(shape).background(androidx.compose.ui.graphics.Color.White).border(1.dp, cs.outlineVariant, shape), Alignment.Center) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop) else Box(Modifier.fillMaxSize().background(cs.surfaceContainerHigh), Alignment.Center) { if (d.ocr == OcrState.PENDING || d.ocr == OcrState.RUNNING) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp) else Icon(d.category.icon, tint = cs.outline, size = 26.dp) }
    }
}
@Composable fun Document.name() = title.ifBlank { text(category.res) }

@Composable fun DocRow(d: Document, who: Profile?, modifier: Modifier = Modifier, selected: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = LocalContext.current
    Item(d.name(), modifier.then(if (selected) Modifier.background(cs.primaryContainer) else Modifier), sub = listOfNotNull(who?.name, Format.long(c, d.day), d.hospital.ifBlank { null }).joinToString(" · "), onClick = onClick, onLongClick = onLongClick, leading = { Thumb(d, Modifier.size(46.dp, 60.dp), 200, 7.dp) },
        trailing = { if (selected) Icon(R.drawable.ic_circle_check, stringResource(R.string.selected_9a97), tint = cs.primary) else if (d.starred) Icon(R.drawable.ic_star_f, stringResource(R.string.starred), tint = cs.tertiary, size = 18.dp) else Icon(R.drawable.ic_chevron_right, tint = cs.outline, size = 20.dp) })
}

/** One result: name, value, where it sits on the lab's own range, and what that means in words. */
@Composable fun ResultRow(l: LabResult, modifier: Modifier = Modifier, before: Double? = null, sub: String? = null, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val s = l.rangeStatus
    Column(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickableRow(onClick) else Modifier).padding(horizontal = 18.dp, vertical = 13.dp)) {
        Beside(Modifier.fillMaxWidth(), { Value(l.valueText, l.unit); trailing?.invoke() }) { Column { Text(l.name, style = ty.titleMedium); if (sub != null) Text(sub, style = ty.bodySmall, color = cs.onSurfaceVariant) } }
        RangeRail(l.value, l.range, s, Modifier.padding(top = 7.dp), before)
        Row(Modifier.padding(top = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { StatusTag(s); if (l.rangeText != null) Text(stringResource(R.string.lab_range, l.rangeText), Modifier.weight(1f), cs.onSurfaceVariant, style = ty.bodySmall.digits, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}
private fun Modifier.clickableRow(f: () -> Unit) = clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = f)
@Composable fun Value(value: String, unit: String?, modifier: Modifier = Modifier, big: Boolean = false) = Row(modifier, Arrangement.spacedBy(4.dp)) { Text(value, Modifier.alignByBaseline(), style = (if (big) ty.displayMedium else ty.headlineSmall).digits, maxLines = 1); if (!unit.isNullOrBlank()) Text(Units.shown(unit), Modifier.alignByBaseline(), cs.onSurfaceVariant, style = if (big) ty.titleMedium else ty.bodySmall, maxLines = 1) }

/** The points of one test, ready for a chart. */
fun List<TrendPoint>.dots(code: String?): Pair<List<Dot>, io.github.arnavdugad.healthvault.core.lab.Series> { val s = io.github.arnavdugad.healthvault.core.lab.Trends.series(this, code); return s.points.map { p -> Dot(p.point.date.toEpochDay(), p.value, p.low, p.high, p.point.range?.status(p.point.value, p.point.comparator) ?: io.github.arnavdugad.healthvault.core.lab.RangeStatus.UNKNOWN) } to s }
