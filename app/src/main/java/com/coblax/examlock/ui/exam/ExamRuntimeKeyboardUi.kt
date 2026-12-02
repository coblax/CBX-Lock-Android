package com.coblax.examlock.ui.exam

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.ui.theme.AppColors
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val KeyHeight = 38.dp
private val KeyGap = 4.dp
private val KeyRadius = 8.dp
private const val DoubleTapShiftMillis = 350L
private const val BackspaceRepeatDelayMillis = 400L
private const val BackspaceRepeatIntervalMillis = 60L

/**
 * The fallback keyboard when the student's own one is rejected: letters with the digits
 * under the first row (long press), a symbols page with the comma, question mark and
 * signs of a calculation, and a second symbols page. Shift types one capital; a quick
 * second tap locks capitals until shift is tapped again.
 */
@Composable
internal fun ExamBuiltInKeyboardPanel(
    isShiftEnabled: Boolean,
    onTextKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
    onSpace: () -> Unit,
    onShiftToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {}
) {
    var layer by remember { mutableStateOf(ExamKeyboardLayer.Letters) }
    var capsLock by remember { mutableStateOf(false) }
    var lastShiftTapAt by remember { mutableLongStateOf(0L) }
    val upper = isShiftEnabled || capsLock

    fun typed(key: String): String = if (capsLock) key.uppercase(Locale.US) else key
    fun label(key: String): String = if (upper) key.uppercase(Locale.US) else key

    fun onShiftTap() {
        val now = SystemClock.uptimeMillis()
        when {
            capsLock -> capsLock = false
            now - lastShiftTapAt <= DoubleTapShiftMillis -> {
                capsLock = true
                // The first tap of the pair armed a single capital; capitals are locked now.
                if (isShiftEnabled) onShiftToggle()
            }
            else -> onShiftToggle()
        }
        lastShiftTapAt = now
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
            .background(AppColors.current.surfaceSoft)
            .border(
                1.dp,
                AppColors.current.outline.copy(alpha = 0.70f),
                RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(KeyGap)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = tr("Internal Keyboard", "Keyboard Internal"),
                    color = AppColors.current.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                // Without it the keyboard could only leave by the page dropping focus.
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(48.dp)
                        .height(28.dp)
                        .clip(RoundedCornerShape(KeyRadius))
                        .testTag(ExamRuntimeUiTestTags.KeyboardClose)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = tr("Hide keyboard", "Tutup keyboard"),
                        tint = AppColors.current.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            val rows = ExamKeyboardLayouts.rows(layer)
            when (layer) {
                ExamKeyboardLayer.Letters -> {
                    KeyRow {
                        rows[0].forEach { letter ->
                            val key = letter.toString()
                            val hint = ExamKeyboardLayouts.hintFor(letter)?.toString()
                            ExamBuiltInKeyboardKey(
                                label = label(key),
                                tag = key,
                                hint = hint,
                                onClick = { onTextKey(typed(key)) },
                                onLongClick = hint?.let { digit -> { onTextKey(digit) } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    KeyRow {
                        rows[1].forEach { letter ->
                            val key = letter.toString()
                            ExamBuiltInKeyboardKey(
                                label = label(key),
                                tag = key,
                                onClick = { onTextKey(typed(key)) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    KeyRow {
                        ExamBuiltInKeyboardKey(
                            label = "",
                            tag = "shift",
                            icon = if (capsLock) Icons.Rounded.KeyboardCapslock else Icons.Rounded.ArrowUpward,
                            description = tr("Shift", "Shift"),
                            style = if (upper) ExamKeyStyle.Active else ExamKeyStyle.Secondary,
                            onClick = ::onShiftTap,
                            modifier = Modifier.weight(1.4f)
                        )
                        rows[2].forEach { letter ->
                            val key = letter.toString()
                            ExamBuiltInKeyboardKey(
                                label = label(key),
                                tag = key,
                                onClick = { onTextKey(typed(key)) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        BackspaceKey(onBackspace, Modifier.weight(1.4f))
                    }
                }

                ExamKeyboardLayer.Symbols -> {
                    KeyRow {
                        rows[0].forEach { symbol ->
                            ExamBuiltInKeyboardKey(
                                label = symbol.toString(),
                                tag = symbol.toString(),
                                style = ExamKeyStyle.Secondary,
                                onClick = { onTextKey(symbol.toString()) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    KeyRow {
                        rows[1].forEach { symbol ->
                            ExamBuiltInKeyboardKey(
                                label = symbol.toString(),
                                tag = symbol.toString(),
                                onClick = { onTextKey(symbol.toString()) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    KeyRow {
                        ExamBuiltInKeyboardKey(
                            label = "=\\<",
                            tag = "layer_more",
                            style = ExamKeyStyle.Secondary,
                            onClick = { layer = ExamKeyboardLayer.MoreSymbols },
                            modifier = Modifier.weight(1.4f)
                        )
                        rows[2].forEach { symbol ->
                            ExamBuiltInKeyboardKey(
                                label = symbol.toString(),
                                tag = symbol.toString(),
                                onClick = { onTextKey(symbol.toString()) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        BackspaceKey(onBackspace, Modifier.weight(1.4f))
                    }
                }

                ExamKeyboardLayer.MoreSymbols -> {
                    KeyRow {
                        rows[0].forEach { symbol ->
                            ExamBuiltInKeyboardKey(
                                label = symbol.toString(),
                                tag = symbol.toString(),
                                onClick = { onTextKey(symbol.toString()) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    KeyRow {
                        rows[1].forEach { symbol ->
                            ExamBuiltInKeyboardKey(
                                label = symbol.toString(),
                                tag = symbol.toString(),
                                onClick = { onTextKey(symbol.toString()) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    KeyRow {
                        ExamBuiltInKeyboardKey(
                            label = "?123",
                            tag = "layer_symbols",
                            style = ExamKeyStyle.Secondary,
                            onClick = { layer = ExamKeyboardLayer.Symbols },
                            modifier = Modifier.weight(1.4f)
                        )
                        rows[2].forEach { symbol ->
                            ExamBuiltInKeyboardKey(
                                label = symbol.toString(),
                                tag = symbol.toString(),
                                onClick = { onTextKey(symbol.toString()) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        BackspaceKey(onBackspace, Modifier.weight(1.4f))
                    }
                }
            }

            KeyRow {
                ExamBuiltInKeyboardKey(
                    label = if (layer == ExamKeyboardLayer.Letters) "?123" else "ABC",
                    tag = if (layer == ExamKeyboardLayer.Letters) "layer_symbols" else "layer_letters",
                    style = ExamKeyStyle.Secondary,
                    onClick = {
                        layer = if (layer == ExamKeyboardLayer.Letters) {
                            ExamKeyboardLayer.Symbols
                        } else {
                            ExamKeyboardLayer.Letters
                        }
                    },
                    modifier = Modifier.weight(1.5f)
                )
                ExamBuiltInKeyboardKey(
                    label = ExamKeyboardLayouts.Comma,
                    tag = "comma",
                    onClick = { onTextKey(ExamKeyboardLayouts.Comma) },
                    modifier = Modifier.weight(1f)
                )
                ExamBuiltInKeyboardKey(
                    label = "",
                    tag = "space",
                    icon = Icons.Rounded.SpaceBar,
                    description = tr("Space", "Spasi"),
                    onClick = onSpace,
                    modifier = Modifier.weight(4f)
                )
                ExamBuiltInKeyboardKey(
                    label = ExamKeyboardLayouts.Period,
                    tag = "period",
                    onClick = { onTextKey(ExamKeyboardLayouts.Period) },
                    modifier = Modifier.weight(1f)
                )
                ExamBuiltInKeyboardKey(
                    label = "",
                    tag = "enter",
                    icon = Icons.AutoMirrored.Rounded.KeyboardReturn,
                    description = tr("Enter", "Enter"),
                    style = ExamKeyStyle.Accent,
                    onClick = onEnter,
                    modifier = Modifier.weight(1.5f)
                )
            }
        }
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(KeyGap),
        content = content
    )
}

@Composable
private fun BackspaceKey(onBackspace: () -> Unit, modifier: Modifier) {
    ExamBuiltInKeyboardKey(
        label = "",
        tag = "backspace",
        icon = Icons.AutoMirrored.Rounded.Backspace,
        description = tr("Delete", "Hapus"),
        style = ExamKeyStyle.Secondary,
        repeatOnHold = true,
        onClick = onBackspace,
        modifier = modifier
    )
}

internal enum class ExamKeyStyle {
    Normal,
    Secondary,
    Accent,
    Active
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ExamBuiltInKeyboardKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String? = null,
    icon: ImageVector? = null,
    description: String? = null,
    style: ExamKeyStyle = ExamKeyStyle.Normal,
    hint: String? = null,
    onLongClick: (() -> Unit)? = null,
    repeatOnHold: Boolean = false
) {
    val colors = AppColors.current
    val backgroundColor = when (style) {
        ExamKeyStyle.Accent -> colors.blue
        ExamKeyStyle.Secondary -> colors.surfaceSoft
        ExamKeyStyle.Active -> colors.textPrimary
        ExamKeyStyle.Normal -> colors.cardBg
    }
    val contentColor = when (style) {
        ExamKeyStyle.Accent -> colors.onDark
        ExamKeyStyle.Active -> colors.cardBg
        else -> colors.textPrimary
    }

    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val gestures = when {
        // Holding delete keeps deleting, as on any keyboard: a long answer is otherwise
        // one tap per letter.
        repeatOnHold -> Modifier
            .semantics {
                role = Role.Button
                if (description != null) contentDescription = description
                this.onClick { currentOnClick(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        currentOnClick()
                        val repeating = scope.launch {
                            delay(BackspaceRepeatDelayMillis)
                            while (isActive) {
                                currentOnClick()
                                delay(BackspaceRepeatIntervalMillis)
                            }
                        }
                        tryAwaitRelease()
                        repeating.cancel()
                    }
                )
            }
        onLongClick != null -> Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
        else -> Modifier.clickable(onClick = onClick)
    }

    Box(
        modifier = modifier
            .height(KeyHeight)
            .clip(RoundedCornerShape(KeyRadius))
            .background(backgroundColor)
            .border(0.5.dp, colors.outlineStrong, RoundedCornerShape(KeyRadius))
            .then(if (tag != null) Modifier.testTag(ExamRuntimeUiTestTags.KeyboardKeyPrefix + tag) else Modifier)
            .then(gestures),
        contentAlignment = Alignment.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Text(
                text = label,
                color = contentColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                // Leaves room for the small digit in the corner of a first-row key.
                modifier = if (hint != null) Modifier.padding(top = 6.dp, end = 2.dp) else Modifier
            )
        }
        if (hint != null) {
            Text(
                text = hint,
                color = colors.textMuted,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 1.dp, end = 4.dp)
            )
        }
    }
}
