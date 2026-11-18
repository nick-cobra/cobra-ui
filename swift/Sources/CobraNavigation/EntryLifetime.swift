import Foundation

@MainActor
public final class CobraEntryLifetime<Entry: Equatable, Child: Equatable> {
    public init() {}

    public private(set) var activeRoute: Entry?
    public private(set) var activeChild: Child?

    public func beginChild(_ child: Child) { activeChild = child }

    public func finishChild(expected child: Child) -> Child? {
        guard activeChild == child else { return nil }
        defer { activeChild = nil }
        return child
    }

    public func begin(_ route: Entry) {
        activeRoute = route
    }

    public func finish() -> Entry? {
        defer { activeRoute = nil; activeChild = nil }
        return activeRoute
    }
}

@MainActor
public final class CobraStackLifetime<Entry: Equatable> {
    public init() {}

    public private(set) var routes: [Entry] = []

    public func append(_ route: Entry) {
        routes.append(route)
    }

    public func removeLast(expected route: Entry) {
        guard routes.last == route else { return }
        routes.removeLast()
    }

    public func replaceLast(expected route: Entry, with replacement: Entry) {
        guard routes.last == route else { return }
        routes[routes.count - 1] = replacement
    }

    public func finish() -> [Entry] {
        defer { routes.removeAll() }
        return routes
    }
}
