package com.haebi.petworld.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.haebi.petworld.ui.theme.PetSpacing

@Composable
internal fun <T> PetSegmentedOptions(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().selectableGroup()
            .background(palette.surfaceVariant, CircleShape)
            .padding(horizontal = PetSpacing.xSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val active = selected == option
            // The full cell remains tappable even where the selected fill is inset.
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.weight(1f).heightIn(min = PetSpacing.minTouchTarget)
                    .clip(CircleShape)
                    .selectable(selected = active, enabled = enabled, role = Role.RadioButton,
                        onClick = { onSelect(option) })
                    .padding(vertical = PetSpacing.xSmall)
                    .background(if (active) palette.primary else palette.surfaceVariant, CircleShape)
                    .heightIn(min = 40.dp)
                    .padding(horizontal = PetSpacing.xSmall, vertical = PetSpacing.xSmall),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option), textAlign = TextAlign.Center,
                    color = if (active) palette.onPrimary else palette.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
internal fun <T> PetFormOptions(
    title: String,
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
        if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.labelLarge)
        if (options.isNotEmpty()) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.3f) {
                    minOf(options.size, 2)
                } else {
                    minOf(options.size, 3)
                }
                Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
                    options.chunked(columns).forEach { group ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                        ) {
                            group.forEach { option ->
                                FilterChip(
                                    modifier = Modifier.weight(1f).heightIn(min = PetSpacing.minTouchTarget),
                                    selected = selected == option,
                                    enabled = enabled,
                                    onClick = { onSelect(option) },
                                    label = { Text(label(option), style = MaterialTheme.typography.bodyMedium) },
                                    shape = MaterialTheme.shapes.medium,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
