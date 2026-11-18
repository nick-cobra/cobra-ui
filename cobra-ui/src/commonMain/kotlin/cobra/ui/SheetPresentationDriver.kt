package cobra.ui

/** Outcome of one frame-bounded native presentation attempt. */
public enum class SheetPresentationStep { Presented, Retry, GaveUp }

/** An accepted final attempt succeeds; only refused attempts spend the retry budget. */
public class SheetPresentationDriver(retryBudget: Int) {

    init {
        require(retryBudget >= 0) { "retryBudget must not be negative, was $retryBudget" }
    }

    private var retriesLeft: Int = retryBudget

    /** Records the outcome of one attempt and says what to do next. */
    fun onAttempt(accepted: Boolean): SheetPresentationStep = when {
        accepted -> SheetPresentationStep.Presented
        retriesLeft > 0 -> {
            retriesLeft--
            SheetPresentationStep.Retry
        }
        else -> SheetPresentationStep.GaveUp
    }
}

/** Retry after [awaitFrame]; report [onGaveUp] only after every allowed attempt was refused. */
public suspend fun presentWithRetry(
    driver: SheetPresentationDriver,
    present: () -> Boolean,
    awaitFrame: suspend () -> Unit,
    onGaveUp: () -> Unit,
) {
    var step = driver.onAttempt(accepted = present())
    while (step == SheetPresentationStep.Retry) {
        awaitFrame()
        step = driver.onAttempt(accepted = present())
    }
    if (step == SheetPresentationStep.GaveUp) {
        onGaveUp()
    }
}

/** Large skips Android's partial anchor; content still determines its expanded height. */
public val NativeSheetDetent.skipPartiallyExpanded: Boolean
    get() = this == NativeSheetDetent.Large
