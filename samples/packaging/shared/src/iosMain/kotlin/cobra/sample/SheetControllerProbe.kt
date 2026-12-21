package cobra.sample

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import cobra.ui.createCobraUIContentController
import platform.UIKit.UIViewController
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

/** Hosted XCTest fixture drives the actual public sheet factory, with no replacement renderer. */
@OptIn(ExperimentalNativeApi::class)
public class SheetControllerProbe {
    public val state: SheetDemonstrationState = SheetDemonstrationState()
    private var owner by mutableStateOf(ProbeOwner())
    private var active by mutableStateOf(true)
    private var hostFocus: WeakReference<Any>? = null
    private var hostWindow: WeakReference<Any>? = null
    private var observedController: WeakReference<UIViewController>? = null
    public val presentedController: UIViewController? get() = observedController?.get()
    public var ownersMatch: Boolean = false
        private set
    public var separateFocus: Boolean = false
        private set
    public var separateWindow: Boolean = false
        private set
    public var observedPrimary: String = ""
        private set
    public var observedDraft: String = ""
        private set
    public var observedSaved: Boolean = false
        private set
    public var observations: Int = 0
        private set
    public var contentLeft: Double = 0.0
        private set
    public var contentRight: Double = 0.0
        private set
    public var contentBottom: Double = 0.0
        private set

    public fun replaceOwners() { owner = ProbeOwner() }

    /** Ends the test caller, including its explicit lifecycle and captured host environment. */
    public fun retire() {
        check(!state.visible)
        active = false
        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        owner.viewModelStore.clear()
        hostFocus = null
        hostWindow = null
        clearDismissedController()
    }

    public fun clearDismissedController() {
        check(!state.visible)
        observedController?.clear()
        observedController = null
    }

    public val flow: StepFlowDemonstrationState = StepFlowDemonstrationState()
    public fun openFlow() { flow.open() }
    public fun pushItems() { flow.steps.add(FlowStep.Items) }

    public fun createController(): UIViewController = controller(false)
    public fun createStepController(): UIViewController = controller(true)

    private fun controller(steps: Boolean): UIViewController = createCobraUIContentController {
        if (active) CompositionLocalProvider(
            LocalViewModelStoreOwner provides owner,
            LocalLifecycleOwner provides owner,
        ) {
            if (steps) {
                StepFlowDemonstration(flow) { MeasureContent(flow.draft) }
            } else SheetDemonstration(
                state = state,
                inspectHost = {
                    hostFocus = WeakReference(LocalFocusManager.current)
                    hostWindow = WeakReference(LocalWindowInfo.current)
                },
                inspectSheet = { MeasureContent(state.draft) },
            )
        }
    }

    public var childLeft: Double = 0.0
        private set
    public var childRight: Double = 0.0
        private set

    @Composable
    private fun MeasureContent(draft: String) {
        val density = LocalDensity.current.density
        Box(Modifier.fillMaxSize().onGloballyPositioned {
            contentLeft = (it.positionInRoot().x / density).toDouble()
            contentRight = ((it.positionInRoot().x + it.size.width) / density).toDouble()
            contentBottom = ((it.positionInRoot().y + it.size.height) / density).toDouble()
        })
        Box(Modifier.fillMaxSize().safeDrawingPadding().onGloballyPositioned {
            childLeft = (it.positionInRoot().x / density).toDouble()
            childRight = ((it.positionInRoot().x + it.size.width) / density).toDouble()
        })
        val storeOwner = LocalViewModelStoreOwner.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val focus = LocalFocusManager.current
        val window = LocalWindowInfo.current
        val controller = WeakReference(LocalUIViewController.current)
        val primary = MaterialTheme.colorScheme.primary.toString()
        val currentOwner = owner
        val saved = state.saved
        val sameOwners = storeOwner === currentOwner && lifecycleOwner === currentOwner
        val ownFocus = focus !== hostFocus?.get()
        val ownWindow = window !== hostWindow?.get()
        SideEffect {
            observedController = controller
            ownersMatch = sameOwners
            separateFocus = ownFocus
            separateWindow = ownWindow
            observedPrimary = primary
            observedDraft = draft
            observedSaved = saved
            observations++
        }
    }

    private class ProbeOwner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }
}
