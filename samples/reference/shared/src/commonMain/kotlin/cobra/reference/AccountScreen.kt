package cobra.reference

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal fun AccountScreen(state: ReferenceState, session: Session) {
    FormColumn {
        Text("Signed in as ${session.email}")
        SecondaryButton("Sign out", isEnabled = !session.isSaving, onClick = state::signOut)
    }
}
