package cobra.reference

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

@Composable
internal fun SignInScreen(state: ReferenceState) {
    val form = state.signInForm
    FormColumn {
        Text("Sign in", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            value = form.email, onValueChange = { form.email = it },
            modifier = Modifier.fillMaxWidth(), enabled = !form.isRunning, singleLine = true,
            label = { Text("Email") },
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next,
            ),
        )
        OutlinedSecureTextField(
            state = form.password,
            // Without this, Compose Multiplatform 1.13 gives VoiceOver the password itself to speak.
            modifier = Modifier.fillMaxWidth().semantics {
                editableText = AnnotatedString("•".repeat(form.password.text.length))
            },
            enabled = !form.isRunning,
            inputTransformation = { if (form.isRunning) revertAllChanges() },
            label = { Text("Password") },
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done,
            ),
            onKeyboardAction = { state.signIn() },
        )
        SubmitButton(
            "Sign in", "Signing in", hint = "Use the email and password of your account.",
            form.isRunning, form.error, onClick = state::signIn,
        )
    }
}
