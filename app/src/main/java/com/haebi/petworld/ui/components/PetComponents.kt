package com.haebi.petworld.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import com.haebi.petworld.ui.icons.PetIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.haebi.petworld.ui.theme.PetSpacing

@Composable
fun PetSurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(PetSpacing.large),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
        ) {
            content()
        }
    }
}

@Composable
fun PetPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = PetSpacing.minTouchTarget),
        shape = MaterialTheme.shapes.medium,
        elevation = null,
        contentPadding = PaddingValues(horizontal = PetSpacing.large, vertical = PetSpacing.small),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
fun PetSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = PetSpacing.minTouchTarget),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = PetSpacing.large, vertical = PetSpacing.small),
    ) {
        Text(label)
    }
}

@Composable
internal fun PetSettingsAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    value: String? = null,
    icon: ImageVector? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = PetSpacing.small),
        horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else secondary)
        if (value != null) Text(value, color = secondary, style = MaterialTheme.typography.bodyMedium)
        Icon(PetIcons.Chevron, contentDescription = null, tint = secondary)
    }
}

@Composable
fun PetEmptyState(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = PetSpacing.xxLarge),
        verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(
            detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

enum class PetStatus {
    NEUTRAL,
    SUCCESS,
    WARNING,
    ERROR,
}

@Composable
fun PetStatusLabel(
    text: String,
    status: PetStatus,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val color = when (status) {
        PetStatus.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        PetStatus.SUCCESS -> if (isDark) Color(0xFF78D9AA) else Color(0xFF187447)
        PetStatus.WARNING -> if (isDark) Color(0xFFFFD28B) else Color(0xFF966217)
        PetStatus.ERROR -> MaterialTheme.colorScheme.error
    }

    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = color,
    )
}
