package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** How much a [NativeButton] stands out. [Plain] has no background, for a quiet action such as "Skip" or "See all". */
public enum class NativeButtonStyle { Standard, Prominent, Plain }

/** What a [NativeButton] does. [Destructive] draws it in the platform's warning colours. */
public enum class NativeButtonRole { Normal, Destructive }

/**
 * A text button drawn by the platform: a `UIButton` on iOS and a Material 3 button on Android.
 *
 * The app owns the action and the [enabled] and [busy] values. The button starts no work itself.
 *
 * It is as wide as its [label] unless [modifier] sets a width. A label that does not fit wraps, and the
 * button grows taller.
 *
 * - [enabled]: `false` draws the platform's disabled look and ignores taps.
 * - [busy]: ignores taps, keeps the button's size and shows a progress indicator in place of the visible
 *   label. A screen reader still reads the label. A button that is both disabled and busy shows as busy.
 * - [busyLabel]: the state a screen reader reads while [busy], such as "Saving". The library supplies no
 *   text of its own.
 * - [icon]: drawn before the label. While the button is [busy], the progress indicator takes the place of both.
 */
@Composable
public expect fun NativeButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: NativeButtonStyle = NativeButtonStyle.Standard,
    role: NativeButtonRole = NativeButtonRole.Normal,
    enabled: Boolean = true,
    busy: Boolean = false,
    busyLabel: String? = null,
    icon: NativeIcon? = null,
)

@Deprecated("For apps compiled before the button had an icon", level = DeprecationLevel.HIDDEN)
@Composable
public expect fun NativeButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: NativeButtonStyle = NativeButtonStyle.Standard,
    role: NativeButtonRole = NativeButtonRole.Normal,
    enabled: Boolean = true,
    busy: Boolean = false,
    busyLabel: String? = null,
)

/**
 * A round button with only an [icon], drawn by the platform as [NativeButton] is.
 *
 * [contentDescription] is what a screen reader reads. It must not be blank. On iOS the button shows it as text if
 * the system does not know the symbol of the [icon].
 *
 * The other parameters are those of [NativeButton].
 */
@Composable
public fun NativeIconButton(
    icon: NativeIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: NativeButtonStyle = NativeButtonStyle.Standard,
    role: NativeButtonRole = NativeButtonRole.Normal,
    enabled: Boolean = true,
    busy: Boolean = false,
    busyLabel: String? = null,
) {
    require(contentDescription.isNotBlank()) { "A button with only an icon needs a contentDescription" }
    PlatformIconButton(icon, contentDescription, onClick, modifier, style, role, enabled, busy, busyLabel)
}

@Composable
internal expect fun PlatformIconButton(
    icon: NativeIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier,
    style: NativeButtonStyle,
    role: NativeButtonRole,
    enabled: Boolean,
    busy: Boolean,
    busyLabel: String?,
)

/**
 * The one action a mounted button or segmented control gives its platform. It reads the current callback, and calls
 * nothing while the control refuses taps or after it has left the screen, however late the platform delivers it.
 */
internal class NativeButtonAction {
    private var current: (() -> Unit)? = null

    fun update(onClick: () -> Unit, acceptsTaps: Boolean) {
        current = onClick.takeIf { acceptsTaps }
    }

    fun retire() {
        current = null
    }

    operator fun invoke() {
        current?.invoke()
    }
}
