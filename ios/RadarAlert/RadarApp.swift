import SwiftUI

@main
struct RadarApp: App {
    @StateObject private var radar = RadarManager()
    @StateObject private var trip = TripManager()
    @StateObject private var nav = NavManager()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(radar)
                .environmentObject(trip)
                .environmentObject(nav)
                .onAppear {
                    nav.load()
                    LiveRadar.shared.bind(radar, trip, nav)
                    nav.suppressVoice = { radar.carCount > 0 }
                    nav.toneBusy = { radar.soundPlaying }
                    radar.speedKmh = { trip.hasFix ? trip.speed : nil }
                    trip.onFix = { c in
                        nav.speedKmh = trip.speed; nav.update(c.latitude, c.longitude)
                        let rec = trip.active && !trip.simulating
                        Compare.shared.tick(nav, pace: Eta.speed(active: rec, km: trip.km, moving: trip.movingSec, ascent: trip.ascent, maxKmh: trip.maxKmh).v,
                                            speed: trip.speed, tripStart: rec ? UserDefaults.standard.object(forKey: "trip_start") as? Date : nil)
                    }
                }
        }
    }
}
