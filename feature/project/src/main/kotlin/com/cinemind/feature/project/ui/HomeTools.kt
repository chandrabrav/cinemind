package com.cinemind.feature.project.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cinemind.core.ui.components.SectionHeader
import com.cinemind.core.ui.theme.CineMind
import com.cinemind.core.ui.theme.Radius
import com.cinemind.core.ui.theme.Spacing

/** The quick-start tools on the home screen. Everything is free. */
enum class HomeTool(val label: String, val icon: ImageVector) {
    AUTOCUT("AutoCut", Icons.Default.Bolt),
    AI_EDIT("AI edit", Icons.Default.AutoAwesome),
    EDIT_PHOTO("Edit photo", Icons.Default.PhotoFilter),
    TEMPLATES("Templates", Icons.Default.Dashboard),
    TELEPROMPTER("Teleprompter", Icons.Default.RecordVoiceOver),
}

@Composable
fun HomeToolsRow(onTool: (HomeTool) -> Unit) {
    val c = CineMind.colors
    Column {
        SectionHeader("Create", hint = "AutoCut cuts your clips on the song's beat")
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter),
        ) {
            HomeTool.entries.forEach { tool ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(76.dp)
                        .clip(RoundedCornerShape(Radius.m))
                        .clickable { onTool(tool) }
                        .padding(vertical = Spacing.s),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(Radius.m))
                            .background(if (tool == HomeTool.AUTOCUT) c.accent.copy(alpha = 0.22f) else c.surfaceSunken),
                    ) {
                        Icon(tool.icon, contentDescription = null, tint = if (tool == HomeTool.AUTOCUT) c.accent else c.textPrimary)
                    }
                    Text(
                        tool.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
            }
        }
    }
}
