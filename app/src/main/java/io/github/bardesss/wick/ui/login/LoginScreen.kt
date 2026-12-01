package io.github.bardesss.wick.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.bardesss.wick.R
import io.github.bardesss.wick.ui.Wordmark
import io.github.bardesss.wick.ui.resolve
import io.github.bardesss.wick.ui.theme.InstrumentSans
import io.github.bardesss.wick.ui.theme.WickColors
import io.github.bardesss.wick.ui.theme.WickText

@Composable
fun LoginScreen(viewModel: LoginViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LoginContent(state, viewModel::signIn)
}

@Composable
fun LoginContent(state: LoginState, onSignIn: (String, String, String) -> Unit) {
    val server = rememberTextFieldState()
    val user = rememberTextFieldState()
    // the key stays out of saved state, which the system keeps on disk, so it is remembered only
    val key = remember { TextFieldState() }
    val focus = LocalFocusManager.current
    val submit = { onSignIn(server.text.toString(), user.text.toString(), key.text.toString()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WickColors.Night)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(72.dp))
        Wordmark()
        Spacer(Modifier.height(56.dp))

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LoginField(
                    state = server,
                    label = stringResource(R.string.login_server),
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    onKeyboardAction = { focus.moveFocus(FocusDirection.Down) },
                )
                Text(
                    text = stringResource(R.string.login_server_hint),
                    style = WickText.Meta,
                    color = WickColors.Meta,
                )
            }
            LoginField(
                state = user,
                label = stringResource(R.string.login_user),
                contentType = ContentType.Username,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
                onKeyboardAction = { focus.moveFocus(FocusDirection.Down) },
            )
            LoginKeyField(
                state = key,
                label = stringResource(R.string.login_key),
                onKeyboardAction = {
                    focus.clearFocus()
                    submit()
                },
            )
        }

        Text(
            text = stringResource(R.string.login_hint),
            style = WickText.Meta,
            color = WickColors.Meta,
            modifier = Modifier.padding(top = 10.dp),
        )

        Button(
            onClick = submit,
            enabled = !state.busy && server.text.isNotBlank() && user.text.isNotBlank() && key.text.isNotBlank(),
            shape = RoundedCornerShape(10.dp),
            // while busy the button keeps its enabled look behind the spinner; blank fields get the usual disabled look
            colors = if (state.busy) {
                ButtonDefaults.buttonColors(
                    containerColor = WickColors.Amber,
                    contentColor = WickColors.Night,
                    disabledContainerColor = WickColors.Amber,
                    disabledContentColor = WickColors.Night,
                )
            } else {
                ButtonDefaults.buttonColors(
                    containerColor = WickColors.Amber,
                    contentColor = WickColors.Night,
                )
            },
            modifier = Modifier
                .padding(top = 28.dp)
                .fillMaxWidth()
                .height(52.dp),
        ) {
            if (state.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = WickColors.Night,
                    strokeWidth = 2.dp,
                )
            } else {
                Text(
                    text = stringResource(R.string.login_button),
                    style = WickText.Meta.copy(fontFamily = InstrumentSans, fontSize = 16.sp),
                )
            }
        }

        state.error?.let {
            Text(
                text = it.resolve(),
                style = WickText.Meta.copy(fontSize = 14.sp),
                color = WickColors.Amber,
                modifier = Modifier
                    .padding(top = 16.dp)
                    .align(Alignment.Start)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}

private val FieldShape = RoundedCornerShape(10.dp)
private val FieldStyle = WickText.Meta.copy(fontSize = 16.sp, color = WickColors.Paper)

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = WickColors.Paper,
    unfocusedTextColor = WickColors.Paper,
    focusedContainerColor = WickColors.Raised,
    unfocusedContainerColor = WickColors.Raised,
    focusedBorderColor = WickColors.Meta,
    unfocusedBorderColor = WickColors.Line,
    focusedLabelColor = WickColors.Meta,
    unfocusedLabelColor = WickColors.Meta,
    cursorColor = WickColors.Amber,
)

/** Tells the autofill service what the field holds, when it holds something it knows. */
private fun fieldModifier(contentType: ContentType?) = Modifier.fillMaxWidth().then(
    if (contentType != null) Modifier.semantics { this.contentType = contentType } else Modifier,
)

@Composable
private fun LoginField(
    state: TextFieldState,
    label: String,
    keyboardOptions: KeyboardOptions,
    onKeyboardAction: () -> Unit,
    contentType: ContentType? = null,
) {
    OutlinedTextField(
        state = state,
        label = { Text(label, style = WickText.Meta) },
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = { onKeyboardAction() },
        textStyle = FieldStyle,
        shape = FieldShape,
        colors = fieldColors(),
        modifier = fieldModifier(contentType),
    )
}

/** The API key. It is masked as it is typed and never reaches saved state. */
@Composable
private fun LoginKeyField(state: TextFieldState, label: String, onKeyboardAction: () -> Unit) {
    OutlinedSecureTextField(
        state = state,
        label = { Text(label, style = WickText.Meta) },
        // every character stays hidden, the way the old password field showed it
        textObfuscationMode = TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
        ),
        onKeyboardAction = { onKeyboardAction() },
        textStyle = FieldStyle,
        shape = FieldShape,
        colors = fieldColors(),
        modifier = fieldModifier(ContentType.Password),
    )
}
