package com.tavern.app.console.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.pressScale

/**
 * The single sub-page header used across the console: one back affordance, one
 * title position and an optional action slot. Pages that need their own body
 * layout use this directly; the rest use [PageScaffold].
 */
@Composable
fun PageTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // A minimum, not a fixed 56: at 1.3x font scale a two-line title needs more than the
            // one-line height, and a fixed bar drew the second line outside itself. The cost is a
            // taller header on the pages whose title wraps.
            .heightIn(min = AppDimens.topBarHeight)
            .padding(start = AppSpacing.xs, end = AppSpacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The scale goes on the glyph, not on the button: the ripple is drawn by the button at its
        // own size, so the mark shrinks inside a stationary touch target and the press origin stays
        // under the finger.
        val backSource = remember { MutableInteractionSource() }
        IconButton(onClick = onBack, interactionSource = backSource) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "返回",
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .size(AppDimens.iconMd)
                    .pressScale(backSource, 0.92f)
            )
        }
        Spacer(modifier = Modifier.width(AppSpacing.xs))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            // Two lines so a long title, and every file page carrying a path, is read whole. The
            // bar above grows to hold them rather than the type shrinking to fit.
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (actions != null) {
            Spacer(modifier = Modifier.width(AppSpacing.sm))
            Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                actions()
            }
        }
    }
}

/**
 * Shared scaffold for every console sub-page. Gives all pages one title
 * position, one back affordance and one content gutter, so navigating between
 * them does not shift the header around.
 */
@Composable
fun PageScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        PageTopBar(title = title, onBack = onBack, actions = actions)
        Box(modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}
