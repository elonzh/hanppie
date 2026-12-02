import SwiftUI
import UIKit
import HanppieShared

final class HanppieAppDelegate: NSObject, UIApplicationDelegate {
    static var landscapeLocked = false

    func application(
        _ application: UIApplication,
        supportedInterfaceOrientationsFor window: UIWindow?
    ) -> UIInterfaceOrientationMask {
        if Self.landscapeLocked {
            return .landscape
        }
        return UIDevice.current.userInterfaceIdiom == .pad ? .all : .allButUpsideDown
    }
}

@main
struct HanppieApp: App {
    @UIApplicationDelegateAdaptor(HanppieAppDelegate.self) private var appDelegate
    private let services = ApplePlatformServices()
    var body: some Scene {
        WindowGroup {
            Workbench(services: services)
                .ignoresSafeArea()
        }
    }
}

private struct Workbench: UIViewControllerRepresentable {
    let services: ApplePlatformServices
    func makeUIViewController(context: Context) -> UIViewController {
        IosWorkbenchKt.MainViewController(platform: services)
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
