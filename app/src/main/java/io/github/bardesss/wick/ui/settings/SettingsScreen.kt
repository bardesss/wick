package io.github.bardesss.wick.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bardesss.wick.BuildConfig
import io.github.bardesss.wick.R
import io.github.bardesss.wick.data.LinkTarget
import io.github.bardesss.wick.data.SettingsStore
import io.github.bardesss.wick.ui.HeaderIcon
import io.github.bardesss.wick.ui.Wordmark
import io.github.bardesss.wick.ui.openLink
import io.github.bardesss.wick.ui.picker.ARM_TIMEOUT_MS
import io.github.bardesss.wick.ui.picker.MarkAllArm
import io.github.bardesss.wick.ui.theme.InstrumentSans
import io.github.bardesss.wick.ui.theme.TapTarget
import io.github.bardesss.wick.ui.theme.WickColors
import io.github.bardesss.wick.ui.theme.WickText
import kotlinx.coroutines.delay

private val LabelStyle = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, letterSpacing = 0.4.sp)
private val RowStyle = TextStyle(fontFamily = InstrumentSans, fontSize = 16.sp)
private val SegmentStyle = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Medium, fontSize = 13.5.sp)
private val SegmentPadding = PaddingValues(horizontal = 12.dp)

// every setting row has the same height, whatever control it holds
private val RowHeight = 60.dp
private const val PROJECT_URL = "https://github.com/bardesss/wick"

/** Null for a setting that has not been read yet; its control shows no choice and waits until it is. */
@Composable
fun SettingsScreen(
    oldestFirst: Boolean?,
    hideEmpty: Boolean?,
    leadImages: Boolean?,
    haptics: Boolean?,
    linkTarget: LinkTarget?,
    server: String,
    onOldestFirst: (Boolean) -> Unit,
    onHideEmpty: (Boolean) -> Unit,
    onLeadImages: (Boolean) -> Unit,
    onHaptics: (Boolean) -> Unit,
    onLinkTarget: (LinkTarget) -> Unit,
    onSignOut: () -> Unit,
    onClose: () -> Unit,
    syncMinutes: Int? = SettingsStore.SYNC_DEFAULT,
    recentCount: Int? = SettingsStore.RECENT_DEFAULT,
    onSyncMinutes: (Int) -> Unit = {},
    onRecentCount: (Int) -> Unit = {},
    thumbnails: Boolean? = false,
    pageImages: Boolean? = false,
    onThumbnails: (Boolean) -> Unit = {},
    onPageImages: (Boolean) -> Unit = {},
    /** Only the snapshot tests set it, so the picture does not change with every release. */
    version: String = BuildConfig.VERSION_NAME,
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .background(WickColors.Night)
            // this page sits over the list, so it keeps touches from reaching it
            .pointerInput(Unit) { detectTapGestures() }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.settings),
                    style = WickText.Header,
                    color = WickColors.Paper,
                    // same box as the list header, so the title lands where the list's does
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = TapTarget)
                        .wrapContentHeight(Alignment.CenterVertically),
                )
                HeaderIcon(R.drawable.ic_close, stringResource(R.string.settings_close), onClose)
            }

            TwoChoiceRow(
                label = stringResource(R.string.settings_sort),
                first = stringResource(R.string.settings_newest),
                second = stringResource(R.string.settings_oldest),
                // true picks the second choice, oldest first
                value = oldestFirst,
                onChange = onOldestFirst,
            )
            SwitchRow(stringResource(R.string.settings_hide_empty), hideEmpty, onHideEmpty)
            SwitchRow(stringResource(R.string.settings_images), leadImages, onLeadImages)
            SwitchRow(stringResource(R.string.settings_thumbnails), thumbnails, onThumbnails)
            SwitchRow(
                stringResource(R.string.settings_page_images),
                pageImages,
                onPageImages,
                note = stringResource(R.string.settings_page_images_note),
                // with neither kind of image on, there is nothing to look up
                enabled = leadImages == true || thumbnails == true,
            )
            SwitchRow(stringResource(R.string.settings_haptics), haptics, onHaptics)
            TwoChoiceRow(
                label = stringResource(R.string.settings_links),
                first = stringResource(R.string.settings_links_in_app),
                second = stringResource(R.string.settings_links_default),
                value = linkTarget?.let { it == LinkTarget.DefaultApp },
                onChange = { onLinkTarget(if (it) LinkTarget.DefaultApp else LinkTarget.InApp) },
            )
            ChoiceRow(
                label = stringResource(R.string.settings_sync),
                choices = SettingsStore.SYNC_CHOICES.map { syncLabel(it) to it },
                value = syncMinutes,
                onChange = onSyncMinutes,
            )
            ChoiceRow(
                label = stringResource(R.string.settings_recent),
                choices = SettingsStore.RECENT_CHOICES.map { it.toString() to it },
                value = recentCount,
                onChange = onRecentCount,
            )

            Section(stringResource(R.string.settings_account)) {
                Text(server, style = WickText.Note, color = WickColors.Meta, modifier = Modifier.padding(vertical = 8.dp))
                val arm = remember { MarkAllArm() }
                // an armed sign out is dropped after a pause
                LaunchedEffect(arm.armed) {
                    if (arm.armed) {
                        delay(ARM_TIMEOUT_MS)
                        arm.disarm()
                    }
                }
                Text(
                    stringResource(if (arm.armed) R.string.settings_sign_out_armed else R.string.settings_sign_out),
                    style = RowStyle,
                    color = WickColors.Amber,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = TapTarget)
                        .clickable(role = Role.Button) { if (arm.tap(canMark = true)) onSignOut() }
                        .padding(vertical = 12.dp),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Wordmark(size = 28.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.settings_source),
                    style = WickText.Note,
                    color = WickColors.Meta,
                    modifier = Modifier
                        .heightIn(min = TapTarget)
                        .clickable(role = Role.Button) { openLink(context, PROJECT_URL, linkTarget ?: LinkTarget.InApp) }
                        .padding(horizontal = 12.dp)
                        .wrapContentHeight(Alignment.CenterVertically),
                )
                Text(version, style = WickText.Note, color = WickColors.Meta)
            }
        }
    }
}

@Composable
private fun Section(label: String, content: @Composable () -> Unit) {
    Text(
        label,
        style = LabelStyle,
        color = WickColors.Meta,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp).semantics { heading() },
    )
    content()
}

/** An on/off setting: the whole row toggles, and the switch only shows the state. A [note] sits under the label. */
@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean?,
    onChange: (Boolean) -> Unit,
    note: String? = null,
    enabled: Boolean = true,
) {
    val usable = enabled && checked != null
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .toggleable(value = checked == true, enabled = usable, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = if (note == null) 0.dp else 8.dp)) {
            Text(label, style = RowStyle, color = if (enabled) WickColors.Paper else WickColors.Faded)
            if (note != null) {
                Text(note, style = WickText.Note, color = if (enabled) WickColors.Meta else WickColors.MetaDim)
            }
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked == true,
            onCheckedChange = null,
            enabled = usable,
            colors = SwitchDefaults.colors(
                checkedThumbColor = WickColors.Night,
                checkedTrackColor = WickColors.Amber,
                checkedBorderColor = WickColors.Amber,
                uncheckedThumbColor = WickColors.Meta,
                uncheckedTrackColor = WickColors.Night,
                uncheckedBorderColor = WickColors.Handle,
                disabledCheckedThumbColor = WickColors.Night,
                disabledCheckedTrackColor = WickColors.Handle,
                disabledCheckedBorderColor = WickColors.Handle,
                disabledUncheckedThumbColor = WickColors.Handle,
                disabledUncheckedTrackColor = WickColors.Night,
                disabledUncheckedBorderColor = WickColors.Line,
            ),
        )
    }
}

/** A setting with two choices, [first] for false and [second] for true, as a pair of segments. */
@Composable
private fun TwoChoiceRow(label: String, first: String, second: String, value: Boolean?, onChange: (Boolean) -> Unit) =
    ChoiceRow(label, listOf(first to false, second to true), value, onChange)

/** How a sync interval reads on its segment, in the short form the list uses for ages. */
@Composable
private fun syncLabel(minutes: Int): String = when {
    minutes == 0 -> stringResource(R.string.settings_sync_off)
    minutes % 60 == 0 -> stringResource(R.string.age_hours, minutes / 60)
    else -> stringResource(R.string.age_minutes, minutes)
}

/** A setting with a few [choices], each a label and its value, as a row of segments. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceRow(label: String, choices: List<Pair<String, T>>, value: T?, onChange: (T) -> Unit) {
    // the segments sit beside the label, or below it when both do not fit on one line
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Text(label, style = RowStyle, color = WickColors.Paper)
            SingleChoiceSegmentedButtonRow {
                choices.forEachIndexed { index, (text, choice) ->
                    SegmentedButton(
                        selected = value == choice,
                        onClick = { onChange(choice) },
                        enabled = value != null,
                        shape = SegmentedButtonDefaults.itemShape(index, count = choices.size),
                        colors = SegmentColors,
                        contentPadding = SegmentPadding,
                        // the colour says which is chosen; a check mark would only make it wider
                        icon = {},
                    ) {
                        Text(text, style = SegmentStyle, maxLines = 1)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val gap = 12.dp.roundToPx()
        val rowHeight = RowHeight.roundToPx()
        val width = constraints.maxWidth
        val segments = measurables[1].measure(Constraints(maxWidth = width))
        val sideBySide = measurables[0].maxIntrinsicWidth(Constraints.Infinity) + gap + segments.width <= width
        if (sideBySide) {
            val text = measurables[0].measure(Constraints(maxWidth = width - gap - segments.width))
            val height = maxOf(rowHeight, text.height, segments.height)
            layout(width, height) {
                text.placeRelative(0, (height - text.height) / 2)
                segments.placeRelative(width - segments.width, (height - segments.height) / 2)
            }
        } else {
            val text = measurables[0].measure(Constraints(maxWidth = width))
            val pad = 8.dp.roundToPx()
            val height = maxOf(rowHeight, pad + text.height + pad / 2 + segments.height + pad)
            layout(width, height) {
                text.placeRelative(0, pad)
                segments.placeRelative(width - segments.width, height - pad - segments.height)
            }
        }
    }
}

private val SegmentColors
    @Composable get() = SegmentedButtonDefaults.colors(
        activeContainerColor = WickColors.Amber,
        activeContentColor = WickColors.Night,
        activeBorderColor = WickColors.Amber,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = WickColors.Muted,
        inactiveBorderColor = WickColors.Handle,
        disabledInactiveContainerColor = Color.Transparent,
        disabledInactiveContentColor = WickColors.Faded,
        disabledInactiveBorderColor = WickColors.Line,
    )
