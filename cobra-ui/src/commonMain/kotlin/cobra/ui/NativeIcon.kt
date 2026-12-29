package cobra.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * One icon for both platforms. The app chooses both images; the library has none of its own.
 *
 * An icon has the colour of its component's text and grows with the text size of the device. A screen reader
 * does not read it.
 *
 * - [symbol]: the name of an SF Symbol, which iOS draws, such as "square.and.arrow.up". If iOS does not know the
 *   name, the component shows only its text.
 * - [image]: the image that Android draws.
 */
@Immutable
public class NativeIcon(public val symbol: String, public val image: ImageVector) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is NativeIcon && symbol == other.symbol && image == other.image)

    override fun hashCode(): Int = 31 * symbol.hashCode() + image.hashCode()

    override fun toString(): String = "NativeIcon(symbol=$symbol, image=${image.name})"
}
