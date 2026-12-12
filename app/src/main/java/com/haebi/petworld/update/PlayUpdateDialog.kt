package com.haebi.petworld.update

import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.RectangleShape
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton

internal val LocalPlayUpdates = staticCompositionLocalOf<PlayUpdates?> { null }

@Composable
internal fun PlayUpdateDialog(canInterrupt: () -> Boolean) {
    val update = LocalPlayUpdates.current ?: return
    val revision = remember(update) { mutableIntStateOf(0) }
    DisposableEffect(update) {
        update.onChanged = { revision.intValue++ }
        revision.intValue++
        onDispose {
            update.onChanged = null
            update.hideShownOffer()
            update.cancelPendingAction()
        }
    }
    val safe = canInterrupt()
    LaunchedEffect(update, safe) {
        if (!safe) {
            update.hideShownOffer()
            update.cancelPendingAction()
        }
    }
    val prompt = remember(update, revision.intValue, safe) { update.prompt(safe) } ?: return
    SideEffect { update.noteOfferVisible(prompt) }

    val title: String
    val message: String
    val label: String
    when (prompt) {
        UpdatePrompt.INSTALL -> {
            title = "업데이트 준비 완료"
            message = if (update.installationFailed) "설치를 완료하지 못했어요. 다시 시도해 주세요."
                else "재시작하면 새 버전이 설치돼요."
            label = if (update.installationFailed) "다시 시도" else "재시작 후 설치"
        }
        UpdatePrompt.RETRY -> {
            title = "업데이트를 시작하지 못했어요"
            message = "연결을 확인한 후 다시 시도해 주세요."
            label = "다시 시도"
        }
        UpdatePrompt.DOWNLOAD, UpdatePrompt.STORE -> {
            title = "업데이트가 있어요"
            message = "Google Play에서 새 버전을 받을 수 있어요."
            label = if (prompt == UpdatePrompt.STORE) "Google Play에서 열기" else "업데이트"
        }
    }
    val dialogWidth = (LocalConfiguration.current.screenWidthDp * 0.87f).dp.coerceAtMost(380.dp)
    AlertDialog(
        onDismissRequest = { update.dismiss(prompt) },
        modifier = Modifier.width(dialogWidth),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Text(
                message,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge.copy(
                    lineBreak = LineBreak.Paragraph.copy(strategy = LineBreak.Strategy.Balanced),
                ),
            )
        },
        confirmButton = {
            PetPrimaryButton(label, { update.perform(prompt, canInterrupt) }, enabled = !update.busy)
        },
        dismissButton = {
            PetSecondaryButton("나중에", { update.dismiss(prompt) })
        },
        shape = RectangleShape,
        containerColor = MaterialTheme.colorScheme.surface,
    )
}
