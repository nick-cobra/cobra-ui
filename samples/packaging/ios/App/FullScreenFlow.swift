import PackagingSample
import UIKit

/// A page that opens a full-screen step flow, at once with `--open`. "Check" in a step lists what assistive technologies reach.
@MainActor
func makeFullScreenFlow() -> UIViewController {
    let probe = FullScreenFlowProbe()
    probe.isOpen = ProcessInfo.processInfo.arguments.contains("--open")
    probe.marksTheSecondStep = true
    let screen = probe.createScreen()
    var checks = 0
    probe.reach = { [weak screen] in
        // The page's window. `false` leaves the modal marks out, to show that the page is found without them.
        guard let window = screen?.view.window else { return "no window" }
        let all = labels(in: window, respectingModal: false).contains("The page below")
        checks += 1
        let modal = labels(in: window, respectingModal: true).filter { !$0.hasPrefix("Reached: ") }
        return "\(checks): " + modal.joined(separator: ", ") + (all ? "; all: The page below" : "")
    }
    return screen
}

/// As UIKit documents `accessibilityViewIsModal`: what is beside a modal view is ignored. The front one counts.
private func labels(in object: NSObject, respectingModal: Bool) -> [String] {
    if object.accessibilityElementsHidden || (object as? UIView)?.isHidden == true { return [] }
    if object.isAccessibilityElement { return [object.accessibilityLabel ?? ""] }
    let views = (object as? UIView)?.subviews ?? []
    if respectingModal, let front = views.last(where: \.accessibilityViewIsModal) {
        return labels(in: front, respectingModal: true)
    }
    let count = object.accessibilityElementCount()
    let children: [NSObject] = if let elements = object.accessibilityElements as? [NSObject] {
        elements
    } else if count > 0, count < 1_000 {
        (0..<count).compactMap { object.accessibilityElement(at: $0) as? NSObject }
    } else {
        views
    }
    return children.flatMap { labels(in: $0, respectingModal: respectingModal) }
}
