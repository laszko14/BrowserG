package com.jhaiian.clint.browser.markers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.ui.theme.LocalClintColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Prośba o zatwierdzenie nazwy świeżo oznaczonego filmu. [suggested] jest już zapisana, [raw] to tytuł odczytany ze strony. */
internal data class MarkNameRequest(val profile: String, val key: String, val host: String, val raw: String, val suggested: String)

/** Okno „Nazwa filmu” po oznaczeniu: zatwierdź proponowaną nazwę albo popraw ją. Poprawka uczy regułę dla serwisu. */
@Composable
internal fun MarkNameHost(activity: MainActivity) {
    val request = activity.markNameRequest.value ?: return
    val colors = LocalClintColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(request) { mutableStateOf(request.suggested) }
    fun close() { activity.markNameRequest.value = null }
    AlertDialog(
        onDismissRequest = ::close,
        containerColor = colors.popupBackground,
        title = { Text(stringResource(R.string.marked_videos_name_title), color = colors.popupText, fontSize = 18.sp) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(MarkedVideos.MAX_TITLE_LENGTH) }, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.marked_videos_name_hint)) }, maxLines = 3
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val value = text.trim()
                close()
                scope.launch {
                    withContext(Dispatchers.IO) { MarkedVideos.setTitle(context.applicationContext, request.profile, request.key, value) }
                    if (value != request.suggested) {
                        TitleRules.learn(PreferenceManager.getDefaultSharedPreferences(context), request.host, request.raw, value)
                    }
                }
            }) { Text(stringResource(R.string.marked_videos_name_confirm), color = colors.primary) }
        },
        dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.marked_videos_name_keep), color = colors.primary) } }
    )
}
