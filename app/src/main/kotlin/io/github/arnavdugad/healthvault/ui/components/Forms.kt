package io.github.arnavdugad.healthvault.ui.components

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.core.util.Money
import io.github.arnavdugad.healthvault.data.db.Check
import io.github.arnavdugad.healthvault.data.db.Document
import io.github.arnavdugad.healthvault.data.db.Profile
import io.github.arnavdugad.healthvault.ui.Format
import io.github.arnavdugad.healthvault.ui.icon
import io.github.arnavdugad.healthvault.ui.res
import io.github.arnavdugad.healthvault.ui.text
import java.time.LocalDate

/** Shows typed digits as 05/09/1984. */
private object Slashes : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text; val out = buildString { s.forEachIndexed { i, c -> append(c); if (i == 1 || i == 3) append('/') } }
        return TransformedText(AnnotatedString(out), object : OffsetMapping { override fun originalToTransformed(offset: Int) = (offset + if (offset >= 4) 2 else if (offset >= 2) 1 else 0).coerceAtMost(out.length); override fun transformedToOriginal(offset: Int) = (offset - if (offset > 5) 2 else if (offset > 2) 1 else 0).coerceIn(0, s.length) })
    }
}
private fun digits(day: Long?) = day?.let { LocalDate.ofEpochDay(it).let { d -> "%02d%02d%04d".format(java.util.Locale.ROOT, d.dayOfMonth, d.monthValue, d.year) } }.orEmpty()
private fun parse(s: String): LocalDate? = if (s.length != 8) null else runCatching { LocalDate.of(s.drop(4).toInt(), s.substring(2, 4).toInt(), s.take(2).toInt()) }.getOrNull()?.takeIf { it.year in 1890..2150 }

/** A date can be typed, which is quicker for a birthday, or picked from a calendar. */
@Composable
fun DateField(label: String, day: Long?, change: (Long?) -> Unit, modifier: Modifier = Modifier, optional: Boolean = true, future: Boolean = true, suggested: Boolean = false) {
    var typed by remember { mutableStateOf(digits(day)) }; var open by remember { mutableStateOf(false) }
    LaunchedEffect(day) { if (parse(typed)?.toEpochDay() != day && (day != null || typed.length == 8)) typed = digits(day) }
    val d = parse(typed); val wrong = typed.length == 8 && (d == null || !future && d > LocalDate.now())
    Field(typed, { v -> val n = v.filter(Char::isDigit).take(8); typed = n; val p = parse(n); if (n.isEmpty() && optional) change(null) else if (p != null && (future || p <= LocalDate.now())) change(p.toEpochDay()) }, label, modifier, hint = stringResource(R.string.dd_mm_yyyy), type = KeyboardType.Number, transform = Slashes,
        error = if (wrong) (if (d == null) stringResource(R.string.this_date_does_not_exist) else stringResource(R.string.this_date_is_in_the_future)) else null, suggested = suggested, trailing = { RoundButton(R.drawable.ic_calendar, stringResource(R.string.choose_from_the_calendar)) { open = true } })
    if (open) DateDialog(day, future, { open = false }) { typed = digits(it); change(it) }
}
@Composable fun DateDialog(day: Long?, future: Boolean = true, dismiss: () -> Unit, pick: (Long) -> Unit) {
    val today = LocalDate.now(); val s = rememberDatePickerState((day ?: today.toEpochDay()) * 86_400_000L, yearRange = 1900..today.year + if (future) 30 else 0, selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = future || utcTimeMillis / 86_400_000L <= today.toEpochDay() })
    DatePickerDialog(dismiss, { TextButton({ s.selectedDateMillis?.let { pick(Math.floorDiv(it, 86_400_000L)) }; dismiss() }) { Text(stringResource(R.string.choose)) } }, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } }) { DatePicker(s, title = null) }
}
@Composable fun TimeDialog(minute: Int, dismiss: () -> Unit, pick: (Int) -> Unit) {
    val s = rememberTimePickerState(minute / 60, minute % 60, android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(dismiss, { TextButton({ pick(s.hour * 60 + s.minute); dismiss() }) { Text(stringResource(R.string.choose)) } }, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } }, text = { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { TimePicker(s) } }, containerColor = cs.surfaceContainer)
}
@Composable fun TimeField(label: String, minute: Int, modifier: Modifier = Modifier, change: (Int) -> Unit) { var open by remember { mutableStateOf(false) }; Tappable(label, Format.time(LocalContext.current, minute), R.drawable.ic_clock, modifier) { open = true }; if (open) TimeDialog(minute, { open = false }, change) }

/** Looks like a field, opens something. */
@Composable fun Tappable(label: String, value: String, icon: Int = R.drawable.ic_chevron_down, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier.fillMaxWidth()) {
    OutlinedTextField(value, {}, Modifier.fillMaxWidth().clearAndSetSemantics { }, readOnly = true, enabled = false, label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(14.dp), textStyle = ty.bodyLarge, trailingIcon = { Icon(icon, size = 22.dp) },
        colors = OutlinedTextFieldDefaults.colors(disabledContainerColor = cs.surfaceContainer, disabledTextColor = cs.onSurface, disabledLabelColor = cs.onSurfaceVariant, disabledBorderColor = cs.outlineVariant, disabledTrailingIconColor = cs.onSurfaceVariant))
    Box(Modifier.matchParentSize().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.DropdownList, onClick = onClick).semantics { contentDescription = if (value.isEmpty()) label else "$label, $value" })
}
@Composable fun <T> Picker(label: String, options: List<T>, value: T?, name: @Composable (T) -> String, modifier: Modifier = Modifier, none: String? = null, choose: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Tappable(label, value?.let { name(it) } ?: none.orEmpty(), modifier = modifier) { open = true }
    if (open) Sheet(label, { open = false }) { Group { if (none != null) { Option(none, value == null) { choose(null); open = false }; Hairline() }; options.forEachIndexed { i, o -> if (i > 0) Hairline(); Option(name(o), o == value) { choose(o); open = false } } } }
}
@Composable fun Option(label: String, on: Boolean, sub: String? = null, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { leading?.invoke(); Column(Modifier.weight(1f)) { Text(label, style = ty.bodyLarge); if (sub != null) Text(sub, style = ty.bodySmall, color = cs.onSurfaceVariant) }; if (on) Icon(R.drawable.ic_check, tint = cs.primary) }

/** Always asks, never guesses silently: the person a record belongs to. */
@Composable fun WhoPicker(people: List<Profile>, value: String?, modifier: Modifier = Modifier, label: String = stringResource(R.string.whose_is_it), choose: (String) -> Unit) = Column(modifier, Arrangement.spacedBy(8.dp)) {
    if (people.size > 1 || value == null) { Label(label); ChoiceFlow { people.forEach { p -> val on = p.id == value
        Row(Modifier.height(50.dp).clip(CircleShape).background(if (on) cs.primary else cs.surfaceContainer).selectable(on, role = Role.RadioButton) { choose(p.id) }.padding(start = 5.dp, end = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Avatar(p, 40.dp); Text(p.name, color = if (on) cs.onPrimary else cs.onSurface, style = ty.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } } } }
}

@Composable fun MoneyField(label: String, minor: Long, currency: String, modifier: Modifier = Modifier, suggested: Boolean = false, change: (Long) -> Unit) {
    var t by remember { mutableStateOf(if (minor == 0L) "" else Money.plain(minor, currency).removeSuffix(".00")) }; LaunchedEffect(minor) { if ((Money.parse(t, currency) ?: 0) != minor) t = if (minor == 0L) "" else Money.plain(minor, currency).removeSuffix(".00") }
    Field(t, { v -> if (v.all { it.isDigit() || it == '.' || it == ',' } && v.length < 13) { t = v; change(Money.parse(v, currency) ?: 0) } }, "$label (${Money.symbol(currency).trim()})", modifier, type = KeyboardType.Decimal, suggested = suggested)
}
@Composable fun NumberField(label: String, value: Double?, modifier: Modifier = Modifier, unit: String = "", error: String? = null, change: (Double?) -> Unit) {
    var t by remember { mutableStateOf(value?.let { Format.number(it) }.orEmpty()) }; LaunchedEffect(value) { if (t.replace(',', '.').toDoubleOrNull() != value) t = value?.let { Format.number(it) }.orEmpty() }
    Field(t, { v -> if (v.length < 10 && v.all { it.isDigit() || it == '.' || it == ',' }) { t = v; change(v.replace(',', '.').toDoubleOrNull()) } }, if (unit.isBlank()) label else "$label ($unit)", modifier, type = KeyboardType.Decimal, error = error)
}

/** A list to tick off and add to: questions for a doctor, papers for a claim. */
@Composable fun CheckList(items: List<Check>, add: String, modifier: Modifier = Modifier, change: (List<Check>) -> Unit) = Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainer)) {
    items.forEachIndexed { i, c -> Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { change(items.toMutableList().also { it[i] = c.copy(done = !c.done) }) }.heightIn(min = 54.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (c.done) R.drawable.ic_circle_check else R.drawable.ic_circle_dashed, if (c.done) stringResource(R.string.done) else stringResource(R.string.open), tint = if (c.done) cs.primary else cs.outline); Text(c.text, Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp), if (c.done) cs.onSurfaceVariant else cs.onSurface, style = ty.bodyLarge.copy(textDecoration = if (c.done) TextDecoration.LineThrough else null))
        RoundButton(R.drawable.ic_x, stringResource(R.string.remove), tint = cs.outline) { change(items - c) } }; Hairline(54.dp) }
    var t by remember { mutableStateOf("") }; fun put() { if (t.isNotBlank()) { change(items + Check(t.trim())); t = "" } }
    TextField(t, { if (it.length < 200) t = it }, Modifier.fillMaxWidth(), placeholder = { Text(add, color = cs.onSurfaceVariant) }, leadingIcon = { Icon(R.drawable.ic_plus, tint = cs.primary) }, trailingIcon = if (t.isNotBlank()) ({ RoundButton(R.drawable.ic_check, stringResource(R.string.add), tint = cs.primary) { put() } }) else null, singleLine = true, textStyle = ty.bodyLarge,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences), keyboardActions = KeyboardActions { put() }, colors = TextFieldDefaults.colors(focusedContainerColor = cs.surfaceContainer, unfocusedContainerColor = cs.surfaceContainer, focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
}

/** Links a record to the paper it comes from. */
@Composable fun DocumentPicker(label: String, documents: List<Document>, value: String?, modifier: Modifier = Modifier, choose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }; val c = LocalContext.current
    Tappable(label, documents.firstOrNull { it.id == value }?.title ?: stringResource(R.string.none), R.drawable.ic_link, modifier) { open = true }
    if (open) Sheet(label, { open = false }) { Group { Option(stringResource(R.string.none), value == null) { choose(null); open = false }; documents.take(60).forEach { d -> Hairline(); Option(d.title.ifBlank { text(d.category.res) }, d.id == value, Format.long(c, d.day), { Icon(d.category.icon, tint = cs.primary) }) { choose(d.id); open = false } } } }
}
