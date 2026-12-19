import SwiftUI

@main
struct RadarApp: App {
    @StateObject private var radar = RadarManager()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(radar)
        }
    }
}
