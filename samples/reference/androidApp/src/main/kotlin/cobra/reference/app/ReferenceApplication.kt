package cobra.reference.app

import android.app.Application
import cobra.reference.FakeReferenceService
import cobra.reference.ReferenceService
import cobra.reference.ReferenceState

/** Holds the app's state for as long as the process lives, so a recreated activity finds it unchanged. */
open class ReferenceApplication : Application() {
    val state by lazy { ReferenceState(createService()) }

    protected open fun createService(): ReferenceService = FakeReferenceService()
}
