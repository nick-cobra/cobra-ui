package cobra.sample

import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

/** Hosted lifetime checks collect unreachable interop wrappers before inspecting ARC weak references. */
@OptIn(NativeRuntimeApi::class)
fun collectSampleGarbage() {
    GC.collect()
}
