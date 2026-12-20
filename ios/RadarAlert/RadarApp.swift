import SwiftUI

@main
struct RadarApp: App {
    @StateObject private var radar = RadarManager()
    @StateObject private var trip = TripManager()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(radar)
                .environmentObject(trip)
        }
    }
}
