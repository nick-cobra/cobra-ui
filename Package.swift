// swift-tools-version: 6.2
import PackageDescription

let package = Package(
    name: "CobraNavigation",
    platforms: [.iOS(.v16)],
    products: [.library(name: "CobraNavigation", targets: ["CobraNavigation"])],
    targets: [
        .target(name: "CobraNavigation", path: "swift/Sources/CobraNavigation"),
        .testTarget(
            name: "CobraNavigationTests",
            dependencies: ["CobraNavigation"],
            path: "swift/Tests/CobraNavigationTests"
        )
    ],
    swiftLanguageModes: [.v5]
)
