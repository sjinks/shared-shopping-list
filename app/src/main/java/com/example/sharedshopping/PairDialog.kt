package com.example.sharedshopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

private const val ENDPOINT_INPUT_LIMIT = 500
private const val TOKEN_LENGTH = 64
private val tokenPattern = Regex("[0-9a-f]{64}")

internal class PairRequest(val endpoint: String, val name: String, val invite: String?, val enrollmentCode: String?)

private data class PairForm(
    val endpoint: String,
    val name: String = "",
    val invite: String = "",
    val enrollment: String = "",
    val joining: Boolean = false
) {
    fun canSubmit(pilot: Boolean): Boolean = validEndpoint(endpoint, BuildConfig.DEBUG && !pilot) != null &&
        validDeviceName(name) &&
        when {
            joining -> tokenPattern.matches(invite.trim())
            pilot -> tokenPattern.matches(enrollment.trim())
            else -> true
        }

    fun request(pilot: Boolean) = PairRequest(
        endpoint,
        name,
        invite.trim().takeIf { joining },
        enrollment.trim().takeIf { pilot && !joining }
    )
}

@Composable
internal fun PairDialog(onDismiss: () -> Unit, onPair: (PairRequest, (Int?) -> Unit) -> Unit) {
    val pilot = BuildConfig.PILOT_MODE
    var form by remember {
        mutableStateOf(PairForm(if (pilot) BuildConfig.PILOT_ENDPOINT else "http://10.0.2.2:8787"))
    }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.share_live)) },
        text = { PairFields(form, pilot, failure) { form = it } },
        confirmButton = {
            TextButton(enabled = form.canSubmit(pilot) && !busy, onClick = {
                busy = true
                failure = null
                onPair(form.request(pilot)) { message ->
                    busy = false
                    failure = message
                }
            }) {
                Text(stringResource(if (form.joining) R.string.join_household else R.string.create_household))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun PairFields(form: PairForm, pilot: Boolean, failure: Int?, change: (PairForm) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(if (pilot) R.string.pilot_sync_notice else R.string.development_sync_notice))
        if (failure != null) {
            Text(
                stringResource(failure),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        if (!pilot) {
            OutlinedTextField(
                form.endpoint,
                { if (it.length <= ENDPOINT_INPUT_LIMIT) change(form.copy(endpoint = it)) },
                label = { Text(stringResource(R.string.test_endpoint)) },
                singleLine = true,
                isError = validEndpoint(form.endpoint, BuildConfig.DEBUG) == null
            )
        }
        OutlinedTextField(
            form.name,
            { if (it.length <= MAX_DEVICE_NAME_LENGTH) change(form.copy(name = it)) },
            label = { Text(stringResource(R.string.device_name)) },
            singleLine = true,
            modifier = Modifier.testTag("pair-device")
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(form.joining, role = Role.Checkbox, onValueChange = { change(form.copy(joining = it)) }),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(form.joining, null)
            Text(stringResource(R.string.join_household))
        }
        if (form.joining) {
            OutlinedTextField(
                form.invite,
                { if (it.trim().length <= TOKEN_LENGTH) change(form.copy(invite = it.trim())) },
                label = { Text(stringResource(R.string.invite_code)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                modifier = Modifier.testTag("pair-invite")
            )
        } else if (pilot) {
            OutlinedTextField(
                form.enrollment,
                { if (it.trim().length <= TOKEN_LENGTH) change(form.copy(enrollment = it.trim())) },
                label = { Text(stringResource(R.string.pilot_enrollment_code)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                modifier = Modifier.testTag("pilot-enrollment")
            )
        }
    }
}
