package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.AmberAlert
import com.example.ui.theme.AmberAlertContainer
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.DangerCrimsonContainer

enum class NmeDialogTone {
    STANDARD,
    DESTRUCTIVE,
    WARNING
}

/**
 * Unified North Main Equipment modal dialog shell used across all forms, pickers,
 * editors, and confirmations so every popup in the app shares identical proportions,
 * header banner styling, spacing, typography, and sticky footer ergonomics.
 */
@Composable
fun NmeModalDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    headerIcon: ImageVector? = null,
    headerBadge: (@Composable () -> Unit)? = null,
    tone: NmeDialogTone = NmeDialogTone.STANDARD,
    fillHeightFraction: Float? = null,
    maxWidth: Dp = 620.dp,
    closeButtonTestTag: String? = null,
    bodyPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    footer: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val headerBg = when (tone) {
        NmeDialogTone.STANDARD -> MaterialTheme.colorScheme.primaryContainer
        NmeDialogTone.DESTRUCTIVE -> DangerCrimsonContainer
        NmeDialogTone.WARNING -> AmberAlertContainer
    }
    val headerFg = when (tone) {
        NmeDialogTone.STANDARD -> MaterialTheme.colorScheme.onPrimaryContainer
        NmeDialogTone.DESTRUCTIVE -> DangerCrimson
        NmeDialogTone.WARNING -> AmberAlert
    }
    val headerDividerColor = when (tone) {
        NmeDialogTone.STANDARD -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
        NmeDialogTone.DESTRUCTIVE -> DangerCrimson.copy(alpha = 0.26f)
        NmeDialogTone.WARNING -> AmberAlert.copy(alpha = 0.28f)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val surfaceModifier = modifier
            .fillMaxWidth()
            .then(
                if (fillHeightFraction != null) {
                    Modifier.fillMaxHeight(fillHeightFraction)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 12.dp, vertical = 14.dp)
            .widthIn(max = maxWidth)

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
            modifier = surfaceModifier
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Consistent Tinted Header Banner
                Surface(
                    color = headerBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (headerIcon != null) {
                                Icon(
                                    imageVector = headerIcon,
                                    contentDescription = null,
                                    tint = headerFg,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = headerFg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (headerBadge != null) {
                                        headerBadge()
                                    }
                                }
                                if (!subtitle.isNullOrBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = headerFg.copy(alpha = 0.82f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = if (closeButtonTestTag != null) {
                                Modifier.testTag(closeButtonTestTag)
                            } else {
                                Modifier
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close $title",
                                tint = headerFg
                            )
                        }
                    }
                }
                HorizontalDivider(color = headerDividerColor)

                // Body Area (flexes cleanly so header & sticky footer never get pushed off-screen)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = fillHeightFraction != null)
                        .padding(bodyPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content
                )

                // Consistent Sticky Footer Bar
                if (footer != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = footer
                    )
                }
            }
        }
    }
}

/**
 * Warm grouped section card used inside NmeModalDialog for structured multi-section forms.
 */
@Composable
fun NmeDialogSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!title.isNullOrBlank() || trailing != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (!title.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (icon != null) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(8.dp))
                        trailing()
                    }
                }
            }
            content()
        }
    }
}

/**
 * Balanced 2-column option selector grid that maintains 48dp touch targets and avoids
 * single-column chip stacking under large Android system font scales.
 */
@Composable
fun NmeChoiceGrid(
    options: List<Pair<String, Boolean>>,
    testTags: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    destructiveIndices: Set<Int> = emptySet()
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.chunked(2).forEachIndexed { rowIdx, pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEachIndexed { colIdx, (label, selected) ->
                    val globalIdx = rowIdx * 2 + colIdx
                    val isDestructive = globalIdx in destructiveIndices
                    val activeBg = if (isDestructive) DangerCrimsonContainer else MaterialTheme.colorScheme.primaryContainer
                    val activeBorder = if (isDestructive) DangerCrimson else MaterialTheme.colorScheme.primary
                    val activeFg = if (isDestructive) DangerCrimson else MaterialTheme.colorScheme.onPrimaryContainer

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) activeBg else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) activeBorder else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(globalIdx) }
                            .testTag(testTags.getOrElse(globalIdx) { "choice_$globalIdx" })
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) activeFg else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
