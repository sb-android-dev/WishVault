package com.sbdev.project.wishvault.ui.notifications

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.data.notifications.PromptReason

/**
 * The explanation shown before the system's notification-permission dialog (Android 13+).
 * [reason] is the moment that prompted it; null shows nothing.
 */
@Composable
fun NotificationPromptHost(
    reason: PromptReason?,
    onNotNow: () -> Unit,
    onResult: (granted: Boolean) -> Unit,
) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
    if (reason == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    AlertDialog(
        onDismissRequest = onNotNow,
        icon = { Icon(Icons.Outlined.NotificationsActive, contentDescription = null) },
        title = { Text(stringResource(R.string.notification_prompt_title)) },
        text = {
            Text(
                stringResource(
                    when (reason) {
                        PromptReason.FIRST_WISH -> R.string.notification_prompt_first_wish
                        PromptReason.TARGET_PRICE -> R.string.notification_prompt_target_price
                        PromptReason.TARGET_DATE -> R.string.notification_prompt_target_date
                    }
                )
            )
        },
        confirmButton = {
            TextButton(onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text(stringResource(R.string.action_allow))
            }
        },
        dismissButton = { TextButton(onClick = onNotNow) { Text(stringResource(R.string.action_not_now)) } },
    )
}
