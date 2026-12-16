package com.tavern.app.console.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.LocalAppColors

/** Theme-aware confirm dialog with proper primary/outlined buttons. */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    /** Null draws the confirm button alone, for a dialog that only informs. */
    dismissText: String? = "取消",
    /**
     * The action destroys something that cannot be rebuilt. Its confirm button then has to be held
     * instead of tapped: these dialogs open from rows the reader is already tapping, and the
     * confirm button lands where the finger already is.
     */
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary),
        shape = AppPanelShape,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
        text = { Text(message, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            if (destructive) {
                HoldToConfirmButton(
                    text = confirmText,
                    color = LocalAppColors.current.error,
                    onConfirm = onConfirm,
                )
            } else {
                DialogConfirmButton(text = confirmText, onClick = onConfirm)
            }
        },
        dismissButton = dismissText?.let { label ->
            { DialogDismissButton(text = label, onClick = onDismiss) }
        },
    )
}
