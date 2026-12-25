import Foundation
import UIKit
import Combine
import ActivityKit

/// Drží Live aktivitu v souladu se stavem radaru. Spustit ji jde jen z otevřené aplikace.
@MainActor
final class LiveRadar: ObservableObject {
    static let shared = LiveRadar()
    @Published var note = ""
    @Published var on: Bool = UserDefaults.standard.object(forKey: "liveOn") as? Bool ?? true {
        didSet { UserDefaults.standard.set(on, forKey: "liveOn"); lastTry = .distantPast; sync() }
    }
    static var supported: Bool { if #available(iOS 16.2, *) { return true } else { return false } }

    private weak var radar: RadarManager?
    private var sub: AnyCancellable?
    private var lastPush = Date.distantPast
    private var lastTry = Date.distantPast
    private var lastKey = ""
    private var pending = false

    func bind(_ r: RadarManager) {
        guard radar == nil else { return }
        radar = r
        // změny radaru chodí i s každým paketem, takže slouží zároveň jako pravidelné obnovení
        sub = r.objectWillChange.sink { [weak self] _ in
            DispatchQueue.main.async { self?.schedule() }
        }
        sync()
    }

    private func schedule() {
        if pending { return }
        pending = true
        DispatchQueue.main.async { [weak self] in
            self?.pending = false
            self?.sync()
        }
    }

    func sync() {
        guard #available(iOS 16.2, *), let r = radar else { return }
        let all = Activity<RadarAttributes>.activities
        let live = all.first { $0.activityState == .active || $0.activityState == .stale }
        let lostNow = r.status.hasPrefix("Radar odpojen") || r.status.hasPrefix("Připojuji")
        // bez radaru aktivita nemá co ukazovat; při výpadku ale zůstane a řekne to
        if !on || (!r.isConnected && !(lostNow && live != nil)) {
            lastKey = ""
            for a in all { Task { await a.end(nil, dismissalPolicy: .immediate) } }
            return
        }
        let car = r.alert && r.carCount > 0
        let mode = !r.isConnected ? 0 : (r.noData ? 3 : (r.alert ? 2 : 1))
        let st = RadarAttributes.ContentState(mode: mode, count: car ? r.carCount : (r.alert ? 1 : 0),
                                              dist: car && r.carCount == 1 ? r.carDist : -1, speed: car ? r.carSpeed : -1)
        let now = Date()
        let content = ActivityContent(state: st, staleDate: now.addingTimeInterval(60), relevanceScore: mode == 2 ? 100 : 50)
        guard let a = live else {
            guard UIApplication.shared.applicationState == .active, now.timeIntervalSince(lastTry) > 20 else { return }
            lastTry = now
            guard ActivityAuthorizationInfo().areActivitiesEnabled else { note = "Živé aktivity jsou pro Radar vypnuté v Nastavení iPhonu."; return }
            do {
                _ = try Activity.request(attributes: RadarAttributes(name: r.radarTitle), content: content, pushType: nil)
                note = "Běží."
                lastKey = "\(st.mode)|\(st.count)"
                lastPush = now
            } catch {
                note = "Nejde spustit: \(error.localizedDescription)"
                r.log("live aktivita: \(error.localizedDescription)")
            }
            return
        }
        // změna stavu hned, vzdálenost nejvýš jednou za sekundu, jinak obnovení po 25 s
        let key = "\(st.mode)|\(st.count)"
        let gap = now.timeIntervalSince(lastPush)
        let moved = st != a.content.state
        if key != lastKey || (moved && gap >= 1) || gap >= 25 {
            lastKey = key
            lastPush = now
            Task { await a.update(content) }
        }
    }
}
