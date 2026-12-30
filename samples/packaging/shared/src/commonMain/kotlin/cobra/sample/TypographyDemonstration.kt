package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme

/** As wide as the Gallery's content in a 320-wide window, so that any device shows how each style wraps there. */
@Composable
internal fun TypographyDemonstration() {
    CobraTheme(applyMaterialTheme = false) {
        val typography = CobraTheme.typography
        Column(
            Modifier.padding(vertical = 16.dp).widthIn(max = 272.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Not "Typography": in this style that one long word breaks at the largest iOS text size.
            Text("Text styles", style = MaterialTheme.typography.titleMedium)
            Text("Large title for club news", style = typography.largeTitle)
            Text("Title 1 for match day", style = typography.title1)
            Text("Title for the week ahead", style = typography.title)
            Text("Title 3 for team news", style = typography.title3)
            Text("Headline for the next session", style = typography.headline)
            Text("Body text for the session notes", style = typography.body)
            Text("Callout for the next match", style = typography.callout)
            Text("Secondary text for the details", style = typography.secondary)
            Text("Caption text for the time and place", style = typography.caption)
            Text("Caption 2 for the pitch number", style = typography.caption2)
        }
    }
}
