package cobra.ui

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCClass
import kotlinx.cinterop.cstr
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.interpretObjCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIControl
import platform.UIKit.UINavigationBar
import platform.objc.objc_lookUpClass
import platform.objc.sel_registerName
import platform.posix.RTLD_DEFAULT
import platform.posix.dlsym

/**
 * The class of a step sheet's bar. It answers VoiceOver's escape gesture as a tap on Back does, by running the
 * step's `backAction`. UIKit's own answer goes back without that, so a guarded step would leave for a moment.
 *
 * Kotlin cannot override a method of an Objective-C category, so the class is made at run time.
 * `CobraBackEscape` in the Swift package does the same for the two Back bridges.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal val stepNavigationBarClass: ObjCClass? by lazy {
    // Another framework in the app can hold this library too.
    objc_lookUpClass(BAR_CLASS_NAME) ?: run {
        registerBarClass()
        objc_lookUpClass(BAR_CLASS_NAME)
    }
}

private const val BAR_CLASS_NAME = "CobraStepNavigationBar"
private const val ESCAPE = "accessibilityPerformEscape"

/**
 * Kotlin's own bindings turn the new class into a Kotlin object before it is registered. The Objective-C
 * runtime then ends the app, so this calls the same functions with plain pointers.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun registerBarClass() = memScoped {
    val allocate = runtimeFunction<(COpaquePointer?, CPointer<ByteVar>?, ULong) -> COpaquePointer?>("objc_allocateClassPair")
    val addMethod = runtimeFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?) -> Boolean>("class_addMethod")
    val register = runtimeFunction<(COpaquePointer?) -> Unit>("objc_registerClassPair")
    val uiKitClass = interpretCPointer<ByteVar>(checkNotNull(UINavigationBar.`class`()).objcPtr())
    allocate(uiKitClass, BAR_CLASS_NAME.cstr.ptr, 0u)?.let {
        addMethod(it, sel_registerName(ESCAPE), staticCFunction(::answerEscape), "B@:".cstr.ptr)
        register(it)
    }
}

@OptIn(ExperimentalForeignApi::class)
private inline fun <reified F : Function<*>> runtimeFunction(name: String): CPointer<CFunction<F>> =
    checkNotNull(dlsym(RTLD_DEFAULT, name)).reinterpret()

/**
 * UIKit first ends an open search, which leaves nothing. The root has no `backAction`: unanswered, the gesture goes
 * on to whoever closes the sheet, as with UIKit's bar.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun answerEscape(bar: COpaquePointer?, selector: COpaquePointer?): Boolean {
    val item = interpretObjCPointer<UINavigationBar>(bar!!.rawValue).topItem
    if (item?.searchController?.active == true) return uiKitsAnswer(bar, selector)
    val action = item?.backAction ?: return false
    UIControl(CGRectZero.readValue()).sendAction(action)
    return true
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun uiKitsAnswer(bar: COpaquePointer?, selector: COpaquePointer?): Boolean {
    val implementation = runtimeFunction<(COpaquePointer?, COpaquePointer?) -> COpaquePointer?>("class_getMethodImplementation")
    val uiKitClass = interpretCPointer<ByteVar>(checkNotNull(UINavigationBar.`class`()).objcPtr())
    val answer = checkNotNull(implementation(uiKitClass, selector))
    return answer.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?) -> Boolean>>()(bar, selector)
}
