package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.ui.CobraListItem
import cobra.ui.CobraListItemTrailing
import cobra.ui.CobraSection
import cobra.ui.CobraTheme
import cobra.ui.NativeButtonRole

class ListSectionDemonstrationState {
    var clicks by mutableIntStateOf(0)
        private set
    var switchChanges by mutableIntStateOf(0)
        private set
    var notificationsOn by mutableStateOf(true)
        private set
    var appearanceSelected by mutableStateOf(true)
        private set

    fun recordClick() {
        clicks++
    }

    fun setNotifications(on: Boolean) {
        switchChanges++
        notificationsOn = on
    }

    fun toggleAppearance() {
        clicks++
        appearanceSelected = !appearanceSelected
    }
}

@Composable
internal fun ListSectionDemonstration(state: ListSectionDemonstrationState) {
    CobraTheme(applyMaterialTheme = false) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Sections and list items", style = MaterialTheme.typography.titleMedium)
            Text("Section clicks: ${state.clicks}, switch changes: ${state.switchChanges}")
            CobraSection(
                header = "Account",
                footer = "Changes apply to all your devices the next time they connect.",
            ) {
                CobraListItem(
                    title = "Profile",
                    subtitle = "Name, email and photo",
                    icon = SampleIcons.Person,
                    trailing = CobraListItemTrailing.Disclosure,
                    onClick = state::recordClick,
                )
                CobraListItem(
                    title = "Language",
                    icon = SampleIcons.Globe,
                    trailing = CobraListItemTrailing.Value("English", disclosure = true),
                    onClick = state::recordClick,
                )
                CobraListItem(
                    title = "Appearance",
                    icon = SampleIcons.List,
                    trailing = if (state.appearanceSelected) CobraListItemTrailing.Checkmark else CobraListItemTrailing.None,
                    selected = state.appearanceSelected,
                    onClick = state::toggleAppearance,
                )
                CobraListItem(
                    title = "Notifications",
                    subtitle = "One hour before each session",
                    icon = SampleIcons.Bell,
                    trailing = CobraListItemTrailing.Switch(state.notificationsOn, state::setNotifications),
                )
            }
            CobraSection(header = "Access") {
                CobraListItem(
                    title = "Team details",
                    subtitle = "Read-only summary",
                )
                CobraListItem(
                    title = "Billing",
                    icon = SampleIcons.Edit,
                    trailing = CobraListItemTrailing.Value("Managed", disclosure = true),
                    enabled = false,
                    onClick = state::recordClick,
                )
                CobraListItem(
                    title = "Weekly digest",
                    trailing = CobraListItemTrailing.Switch(true, state::setNotifications),
                    enabled = false,
                )
                CobraListItem(
                    title = "Sign out",
                    icon = SampleIcons.Delete,
                    role = NativeButtonRole.Destructive,
                    onClick = state::recordClick,
                )
            }
        }
    }
}

/** Full settings page used for visual comparison captures and iOS UI accessibility/scroll tests. */
@Composable
internal fun ListSectionSettingsPage(
    state: ListSectionDemonstrationState,
    showStatus: Boolean = true,
    extraScrollRoom: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val spacing = CobraTheme.spacing
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CobraTheme.colors.groupedBackground)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(spacing.sectionVertical),
    ) {
        if (showStatus) {
            Text(
                text = "Section clicks: ${state.clicks}, switch changes: ${state.switchChanges}",
                style = CobraTheme.typography.caption,
                color = CobraTheme.colors.secondaryLabel,
                modifier = Modifier.padding(horizontal = spacing.screenHorizontal + spacing.listItemHorizontal),
            )
        }
        CobraSection(
            header = "Account",
            footer = "Changes apply to all your devices the next time they connect.",
        ) {
            CobraListItem(
                title = "Profile",
                subtitle = "Name, email and photo",
                icon = SampleIcons.Person,
                trailing = CobraListItemTrailing.Disclosure,
                onClick = state::recordClick,
            )
            CobraListItem(
                title = "Language",
                icon = SampleIcons.Globe,
                trailing = CobraListItemTrailing.Value("English", disclosure = true),
                onClick = state::recordClick,
            )
            CobraListItem(
                title = "Appearance",
                icon = SampleIcons.List,
                trailing = if (state.appearanceSelected) CobraListItemTrailing.Checkmark else CobraListItemTrailing.None,
                selected = state.appearanceSelected,
                onClick = state::toggleAppearance,
            )
            CobraListItem(
                title = "Notifications",
                subtitle = "One hour before each session",
                icon = SampleIcons.Bell,
                trailing = CobraListItemTrailing.Switch(state.notificationsOn, state::setNotifications),
            )
        }
        CobraSection(
            header = "Access",
            footer = "Contact your club administrator to update managed settings.",
        ) {
            CobraListItem(
                title = "Team details",
                subtitle = "Read-only summary",
            )
            CobraListItem(
                title = "Billing",
                icon = SampleIcons.Edit,
                trailing = CobraListItemTrailing.Value("Managed", disclosure = true),
                enabled = false,
                onClick = state::recordClick,
            )
            CobraListItem(
                title = "Weekly digest",
                trailing = CobraListItemTrailing.Switch(true, state::setNotifications),
                enabled = false,
            )
            CobraListItem(
                title = "Sign out",
                icon = SampleIcons.Delete,
                role = NativeButtonRole.Destructive,
                onClick = state::recordClick,
            )
        }
        if (extraScrollRoom) {
            Spacer(Modifier.fillMaxWidth().height(500.dp))
        }
    }
}
