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
    private weak var trip: TripManager?
    private weak var nav: NavManager?
    private var subs: [AnyCancellable] = []
    private var tick: Timer?
    private var lastPush = Date.distantPast
    private var lastTry = Date.distantPast
    private var lastKey = ""
    private var pending = false
    private var wasEnding = false
    private var passedAt = Date.distantPast
    private var seenEpisode = 0
    private var seenCount = 0
    private var alertedTurn = -1000.0

    /// Běží aktivita, která může rozsvítit displej místo oznámení.
    @available(iOS 16.2, *)
    nonisolated static var alerting: Bool {
        (UserDefaults.standard.object(forKey: "liveOn") as? Bool ?? true)
            && Activity<RadarAttributes>.activities.contains { $0.activityState == .active || $0.activityState == .stale }
    }

    func bind(_ r: RadarManager, _ t: TripManager, _ n: NavManager) {
        guard radar == nil else { return }
        radar = r
        trip = t
        nav = n
        // změny chodí s každým paketem i polohou, takže slouží zároveň jako pravidelné obnovení
        for p in [r.objectWillChange, t.objectWillChange, n.objectWillChange] {
            subs.append(p.sink { [weak self] _ in
                DispatchQueue.main.async { self?.schedule() }
            })
        }
        // bez radaru a bez pohybu žádné změny nechodí, stav by zastaral
        tick = Timer.scheduledTimer(withTimeInterval: 20, repeats: true) { [weak self] _ in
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
        guard #available(iOS 16.2, *), let r = radar, let t = trip, let n = nav else { return }
        let all = Activity<RadarAttributes>.activities
        let live = all.first { $0.activityState == .active || $0.activityState == .stale }
        let lostNow = r.status.hasPrefix("Radar odpojen") || r.status.hasPrefix("Připojuji") || r.status == RadarManager.outOfRange
        // bez radaru, jízdy i navigace nemá aktivita co ukazovat
        if !on || (!r.isConnected && !t.active && !n.active) {
            lastKey = ""
            if on && lostNow, let a = live {
                // po výpadku se aplikace na pozadí uspí, takže smazání za 5 minut musí obstarat systém
                let last = RadarAttributes.ContentState(mode: 0, count: 0, dist: -1, speed: -1)
                Task { await a.end(ActivityContent(state: last, staleDate: nil), dismissalPolicy: .after(Date().addingTimeInterval(300))) }
                return
            }
            // už ukončenou kartu nechat doběhnout, jinak by ji další obnovení smazalo hned
            for a in all where !on || a.activityState != .ended { Task { await a.end(nil, dismissalPolicy: .immediate) } }
            return
        }
        let car = r.alert && r.carCount > 0
        if r.ending && !wasEnding && r.passedNear { passedAt = Date() }
        wasEnding = r.ending
        // na displej se hledí jen krátce, proto 3 s místo nastaveného klidu v aplikaci
        let passed = Date().timeIntervalSince(passedAt) < 3
        let mode = !r.isConnected ? 0 : (r.noData ? 3 : (r.alert && !r.ending ? 2 : (passed ? 4 : 1)))
        var st = RadarAttributes.ContentState(mode: mode, count: car ? r.carCount : (r.alert && !r.ending ? 1 : 0),
                                              dist: car && r.carCount == 1 ? r.carDist : -1, speed: car ? r.carSpeed : -1)
        if n.active {
            st.nav = n.finished ? 3 : (n.off ? 2 : 1)
            st.turn = n.nextTurnType
            st.turnDist = n.onRing ? "" : n.distText(n.nextTurnM)
            st.turnText = n.onRing ? n.exitText(n.nextTurnType) : n.turnText(n.nextTurnType)
            st.toGo = String(format: "%.1f", max(0, n.totalM - n.progressM) / 1000).replacingOccurrences(of: ".", with: ",")
        }
        if t.active {
            st.trip = true
            st.km = t.kmText
            st.time = t.timeText
            st.climb = "\(Int(t.ascent.rounded()))"
        }
        let now = Date()
        let content = ActivityContent(state: st, staleDate: now.addingTimeInterval(60), relevanceScore: st.hot ? 100 : 50)
        guard let a = live else {
            guard UIApplication.shared.applicationState == .active, now.timeIntervalSince(lastTry) > 5 else { return }
            lastTry = now
            for a in all { Task { await a.end(nil, dismissalPolicy: .immediate) } }
            guard ActivityAuthorizationInfo().areActivitiesEnabled else { note = "Živé aktivity jsou pro Radar vypnuté v Nastavení iPhonu."; return }
            do {
                _ = try Activity.request(attributes: RadarAttributes(name: r.radarTitle), content: content, pushType: nil)
                note = "Běží."
                lastKey = "\(st.mode)|\(st.count)|\(st.nav)|\(st.turn)|\(st.trip)"
                lastPush = now
                seenEpisode = r.episodes
                seenCount = st.count
            } catch {
                note = "Nejde spustit: \(error.localizedDescription)"
                r.log("live aktivita: \(error.localizedDescription)")
            }
            return
        }

        var wake: (String, String)? = nil
        if mode == 2 && (r.episodes != seenEpisode || st.count > seenCount) {
            wake = ("Auto za tebou", st.dist >= 0 ? "\(st.dist) m" : "Blíží se zezadu")
        }
        seenEpisode = r.episodes
        seenCount = st.count
        // každá odbočka jen jednou; pozná se podle místa na trase
        if st.nav == 1 && st.turn != 0 && st.turn != 4 && !n.onRing && n.nextTurnM <= 150 && abs(n.progressM + n.nextTurnM - alertedTurn) > 40 {
            alertedTurn = n.progressM + n.nextTurnM
            if wake == nil { wake = (st.turnText, "za " + st.turnDist) }
        }
        if UIApplication.shared.applicationState == .active { wake = nil }

        // změna stavu hned, vzdálenost nejvýš jednou za sekundu, jinak obnovení po 25 s
        let key = "\(st.mode)|\(st.count)|\(st.nav)|\(st.turn)|\(st.trip)"
        let gap = now.timeIntervalSince(lastPush)
        let moved = st != a.content.state
        if let w = wake {
            lastKey = key
            lastPush = now
            // tichý zvuk, aby upozornění nepřehlušilo tóny radaru a hlas navigace
            let alert = AlertConfiguration(title: "\(w.0)", body: "\(w.1)", sound: .named("silence.wav"))
            Task { await a.update(content, alertConfiguration: alert) }
        } else if key != lastKey || (moved && gap >= (st.mode == 2 ? 1 : 2)) || gap >= 25 {
            lastKey = key
            lastPush = now
            Task { await a.update(content) }
        }
    }
}
