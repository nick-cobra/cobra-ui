package cobra.reference

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

@Composable
internal fun AccountScreen(state: ReferenceState, session: Session) {
    FormColumn {
        Text("Account", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text("Signed in as ${session.email}")
        SecondaryButton("Sign out", onClick = state::signOut)
    }
}
