import ObjectiveC
import UIKit

/// UIKit answers VoiceOver's escape gesture on the navigation bar by going back without running `backAction`.
/// A bar given to `run(_:for:)` runs the action instead, as a tap on Back does, while its screen is on top.
///
/// UIKit's answer is loaded into `UINavigationBar` itself, possibly after the app has started, and does not look
/// at `accessibilityPerformEscapeBlock`. So this gives the one bar a subclass. The bar keeps it: without a
/// guarded action on top, or without a screen to go back to, it answers as UIKit does.
@MainActor
enum CobraBackEscape {
    private static let guardedKey = unsafeBitCast(NSSelectorFromString("cobraBackEscapeGuarded"), to: UnsafeRawPointer.self)
    private static let escape = #selector(NSObject.accessibilityPerformEscape)
    private static let marker = NSSelectorFromString("cobraBackEscape")
    private static let observationKey = unsafeBitCast(NSSelectorFromString("cobraBackEscapeObservation"), to: UnsafeRawPointer.self)

    static func run(_ action: UIAction, for bar: UINavigationBar) {
        objc_setAssociatedObject(action, guardedKey, NSNumber(value: true), .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
        guard let current = object_getClass(bar) else { return }
        if NSStringFromClass(current).hasPrefix("NSKVONotifying_") {
            guard let own = class_getSuperclass(current), !hasAnswer(own) else { return }
            // Key-value observing keeps records in the class it made for the bar, so that class must stay.
            // The bar loses it with its last observer. One that lives as long as the bar prevents that.
            if !hasAnswer(current) { addAnswer(to: current, over: own) }
            if objc_getAssociatedObject(bar, observationKey) == nil {
                let observation = bar.observe(\.tag) { _, _ in }
                objc_setAssociatedObject(bar, observationKey, observation, .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
            }
            return
        }
        guard !hasAnswer(current) else { return }
        let name = "CobraBackEscape_" + NSStringFromClass(current)
        if let known = objc_lookUpClass(name) {
            object_setClass(bar, known)
        } else if let subclass = objc_allocateClassPair(current, name, 0) {
            addAnswer(to: subclass, over: current)
            objc_registerClassPair(subclass)
            object_setClass(bar, subclass)
        }
    }

    /// Takes a bridge's action away from a page that becomes the first in its stack. The bridge knows when to put it back.
    static func removeAction(from page: UIViewController) {
        guard let action = page.navigationItem.backAction, isGuarded(action) else { return }
        page.navigationItem.backAction = nil
    }

    private static func isGuarded(_ action: UIAction) -> Bool {
        (objc_getAssociatedObject(action, guardedKey) as? Bool) == true
    }

    private static func hasAnswer(_ barClass: AnyClass) -> Bool { class_getInstanceMethod(barClass, marker) != nil }

    private static func addAnswer(to barClass: AnyClass, over uiKitClass: AnyClass) {
        guard let method = class_getInstanceMethod(UINavigationBar.self, escape) else { return }
        let answer: @convention(block) (UINavigationBar) -> Bool = { bar in
            if let action = guardedAction(on: bar) {
                UIControl().sendAction(action)
                return true
            }
            typealias Answer = @convention(c) (UINavigationBar, Selector) -> Bool
            return unsafeBitCast(class_getMethodImplementation(uiKitClass, escape), to: Answer.self)(bar, escape)
        }
        let implementation = imp_implementationWithBlock(answer)
        class_addMethod(barClass, escape, implementation, method_getTypeEncoding(method))
        class_addMethod(barClass, marker, implementation, method_getTypeEncoding(method))
    }

    /// UIKit first ends an open search, which leaves nothing. A root has no Back.
    private static func guardedAction(on bar: UINavigationBar) -> UIAction? {
        guard bar.backItem != nil, let item = bar.topItem, item.searchController?.isActive != true,
              let action = item.backAction, isGuarded(action) else { return nil }
        return action
    }
}
