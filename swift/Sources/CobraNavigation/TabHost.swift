import SwiftUI
import UIKit

public struct CobraTabDescriptor<ID: Hashable>: Identifiable {
    public let id: ID
    public let title: String
    public let systemImage: String
    public let badge: Int

    public init(id: ID, title: String, systemImage: String, badge: Int = 0) {
        self.id = id
        self.title = title
        self.systemImage = systemImage
        self.badge = badge
    }
}

/// The caller owns selection and availability. Stable descriptor IDs retain native content
/// when labels, badges, appearance or the selected tab change.
@MainActor
public struct CobraTabHost<ID: Hashable, Content: View>: View {
    @Binding private var selection: ID
    private let tabs: [CobraTabDescriptor<ID>]
    private let content: (ID) -> Content

    public init(selection: Binding<ID>, tabs: [CobraTabDescriptor<ID>],
                @ViewBuilder content: @escaping (ID) -> Content) {
        self._selection = selection
        self.tabs = tabs
        self.content = content
    }

    public var body: some View {
        TabView(selection: $selection) {
            ForEach(tabs) { tab in
                content(tab.id)
                    .tabItem { label(of: tab) }
                    .badge(tab.badge)
                    .tag(tab.id)
            }
        }
    }

    /// iOS 26 draws a badge but gives its tab no accessibility value. Other versions have their own words for it.
    @ViewBuilder private func label(of tab: CobraTabDescriptor<ID>) -> some View {
        let label = Label(tab.title, systemImage: tab.systemImage)
        if #available(iOS 27, *) {
            label
        } else if #available(iOS 26, *) {
            label.accessibilityValue(tab.badge == 0 ? Text(verbatim: "") : Text(tab.badge, format: .number))
        } else {
            label
        }
    }
}

public enum CobraTabBarRenderingMode: Equatable {
    case legacyUnifiedMaterial
    case floatingLiquidGlass

    public static func resolve(osMajorVersion: Int) -> Self {
        osMajorVersion >= 26 ? .floatingLiquidGlass : .legacyUnifiedMaterial
    }
}

@MainActor
public enum CobraTabBarAppearance {
    public static func makeLegacy(tint: UIColor) -> UITabBarAppearance {
        let appearance = UITabBarAppearance()
        appearance.configureWithDefaultBackground()
        for item in [appearance.stackedLayoutAppearance, appearance.inlineLayoutAppearance,
                     appearance.compactInlineLayoutAppearance] {
            item.selected.iconColor = tint
            item.selected.titleTextAttributes = [.foregroundColor: tint]
        }
        return appearance
    }

    /// Install synchronously before the first legacy tab render. Recreating roots to update a
    /// materialised legacy bar would destroy the caller's retained content.
    public static func installLegacy(tint: UIColor) {
        let appearance = makeLegacy(tint: tint)
        let proxy = UITabBar.appearance()
        proxy.standardAppearance = appearance
        proxy.scrollEdgeAppearance = appearance
    }
}
