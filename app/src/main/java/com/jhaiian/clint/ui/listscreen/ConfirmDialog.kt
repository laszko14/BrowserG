package com.jhaiian.clint.ui.listscreen

import com.jhaiian.clint.ui.ResourceText
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jhaiian.clint.ui.ClintDialog
import com.jhaiian.clint.ui.theme.LocalClintColors

data class ConfirmDialogConfig(
    val title: String,
    val message: String,
    val positiveLabel: String,
    val onPositive: () -> Unit = {},
    val negativeLabel: String? = null,
    val onNegative: () -> Unit = {},
    val neutralLabel: String? = null,
    val onNeutral: () -> Unit = {},
    val cancelable: Boolean = true,
    val titleText: ResourceText? = null,
    val messageText: ResourceText? = null,
    val positiveText: ResourceText? = null,
    val negativeText: ResourceText? = null,
    val neutralText: ResourceText? = null
) {
    constructor(
        title: ResourceText,
        message: ResourceText,
        positiveLabel: ResourceText,
        onPositive: () -> Unit = {},
        negativeLabel: ResourceText? = null,
        onNegative: () -> Unit = {},
        cancelable: Boolean = true,
        neutralLabel: ResourceText? = null
    ) : this(
        title = "", message = "", positiveLabel = "", onPositive = onPositive,
        onNegative = onNegative, cancelable = cancelable, titleText = title,
        messageText = message, positiveText = positiveLabel, negativeText = negativeLabel,
        neutralText = neutralLabel
    )
}

@Composable
fun ConfirmDialogHost(config: ConfirmDialogConfig?, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onDismiss: () -> Unit) {
    if (config == null) return
    val colors = LocalClintColors.current
    val resources = LocalResources.current
    ClintDialog(
        title = config.titleText?.resolve(resources) ?: config.title,
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        cancelable = config.cancelable,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                (config.neutralText?.resolve(resources) ?: config.neutralLabel)?.let { label ->
                    TextButton(onClick = { onDismiss(); config.onNeutral() }) {
                        Text(label, color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                }
                (config.negativeText?.resolve(resources) ?: config.negativeLabel)?.let { label ->
                    TextButton(onClick = { onDismiss(); config.onNegative() }) {
                        Text(label, color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                }
                TextButton(onClick = { onDismiss(); config.onPositive() }) {
                    Text(config.positiveText?.resolve(resources) ?: config.positiveLabel, color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Text(config.messageText?.resolve(resources) ?: config.message, color = colors.onSurface, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}
