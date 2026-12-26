import Foundation
import CoreLocation
import AVFoundation

/// Hlasové pokyny (čeština), s ztlumením hudby po dobu hlášky.
final class Speaker: NSObject, AVSpeechSynthesizerDelegate {
    static let shared = Speaker()
    private let syn = AVSpeechSynthesizer()
    private var pending = 0
    override init() { super.init(); syn.delegate = self }

    func speak(_ text: String) {
        let s = AVAudioSession.sharedInstance()
        try? s.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers, .interruptSpokenAudioAndMixWithOthers])
        try? s.setActive(true)
        let u = AVSpeechUtterance(string: text)
        u.voice = AVSpeechSynthesisVoice(language: "cs-CZ") ?? AVSpeechSynthesisVoice(language: Locale.current.identifier)
        u.rate = AVSpeechUtteranceDefaultSpeechRate
        // po přepnutí zvuku se výstup (hlavně Bluetooth) chvíli ladí a začátek hlášky by se zadrhl
        if pending == 0 { u.preUtteranceDelay = 0.5 }
        pending += 1
        syn.speak(u)
    }

    var hasCzechVoice: Bool { AVSpeechSynthesisVoice(language: "cs-CZ") != nil }

    func speechSynthesizer(_ s: AVSpeechSynthesizer, didFinish u: AVSpeechUtterance) {
        pending -= 1
        if pending <= 0 {
            pending = 0
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    func speechSynthesizer(_ s: AVSpeechSynthesizer, didCancel u: AVSpeechUtterance) {
        pending = max(0, pending - 1)
    }
}

/// Navigace podle naplánované trasy: poloha na trasu, zbývá, odbočky, mimo trasu.
final class NavManager: ObservableObject {
    @Published var active = false
    @Published var version = 0
    @Published var progressM = 0.0
    @Published var offM = 0.0
    @Published var off = false
    @Published var nextTurnM = 0.0
    @Published var nextTurnType = 0     // 0 cíl, +1..+3 doprava, -1..-3 doleva
    @Published var finished = false
    @Published var voiceOn: Bool = UserDefaults.standard.object(forKey: "navVoice") as? Bool ?? true {
        didSet { UserDefaults.standard.set(voiceOn, forKey: "navVoice") }
    }
    @Published var rerouting = false
    @Published private(set) var startCount = 0

    var name = ""
    var profile = "gravel"
    var fallback: String? = "trekking"
    var pts: [[Double]] = []
    var cls: [Int] = []
    var totalM = 0.0
    /// Když vrátí true, hlasové pokyny se nepřehrávají (např. auto za tebou).
    var suppressVoice: () -> Bool = { false }

    private var cum: [Double] = []
    private struct Turn { var idx: Int; var type: Int }
    private var turns: [Turn] = []
    private var idx = 0
    private var offCount = 0
    private var spKey = -1000
    private var spStage = 0
    private var offSpoken = Date.distantPast
    private var doneSpoken = false

    private static var file: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("nav_route.csv")
    }

    private func dist(_ a: [Double], _ b: [Double]) -> Double { BRouter.distM(a, b) }

    private func bearing(_ a: [Double], _ b: [Double]) -> Double {
        let dy = b[0] - a[0]
        let dx = (b[1] - a[1]) * cos((a[0] + b[0]) / 2 * .pi / 180)
        return atan2(dx, dy) * 180 / .pi
    }

    private func setRoute(_ p: [[Double]], _ c: [Int]) {
        pts = p
        cls = c
        cum = [Double](repeating: 0, count: p.count)
        if p.count > 1 { for i in 1..<p.count { cum[i] = cum[i - 1] + dist(p[i - 1], p[i]) } }
        totalM = p.isEmpty ? 0 : cum[p.count - 1]
        turns = findTurns()
        idx = 0
        progressM = 0
        off = false
        offCount = 0
        offM = 0
        finished = false
        spKey = -1000
        spStage = 0
        offSpoken = .distantPast
        doneSpoken = false
        version += 1
        recalcTurn()
    }

    private func findTurns() -> [Turn] {
        let n = pts.count
        var res: [Turn] = []
        if n < 3 { return res }
        let L = 35.0
        var lastAt = -1000.0
        var cand: [(Int, Double)] = []
        for k in 1..<(n - 1) {
            var a = k
            while a > 0 && cum[k] - cum[a] < L { a -= 1 }
            var b = k
            while b < n - 1 && cum[b] - cum[k] < L { b += 1 }
            if a == k || b == k || pts[k].count > 3 { continue }
            var d = bearing(pts[k], pts[b]) - bearing(pts[a], pts[k])
            while d > 180 { d -= 360 }
            while d < -180 { d += 360 }
            cand.append((k, d))
        }
        var j = 0
        while j < cand.count {
            let (k, d) = cand[j]
            if abs(d) >= 45 {
                var bi = k
                var bd = d
                var e = j + 1
                while e < cand.count && cum[cand[e].0] - cum[k] < 40 {
                    if abs(cand[e].1) > abs(bd) { bi = cand[e].0; bd = cand[e].1 }
                    e += 1
                }
                if cum[bi] - lastAt >= 40 {
                    let ad = abs(bd)
                    let t = ad < 75 ? 1 : (ad < 130 ? 2 : 3)
                    res.append(Turn(idx: bi, type: bd > 0 ? t : -t))
                    lastAt = cum[bi]
                }
                while j < cand.count && cum[cand[j].0] - cum[k] < 40 { j += 1 }
            } else { j += 1 }
        }
        for k in 0..<n where pts[k].count > 3 && pts[k][3] != 0 { res.append(Turn(idx: k, type: Int(pts[k][3]))) }
        res.sort { $0.idx < $1.idx }
        return res
    }

    private func recalcTurn() {
        for t in turns where cum[t.idx] > progressM + 8 {
            nextTurnM = cum[t.idx] - progressM
            nextTurnType = t.type
            return
        }
        nextTurnM = max(0, totalM - progressM)
        nextTurnType = 0
    }

    private func scan(_ me: [Double], _ from: Int, _ to: Int) -> (Int, Double, Double) {
        var bi = from
        var bd = Double.greatestFiniteMagnitude
        var bt = 0.0
        if from > to { return (bi, bd, bt) }
        for i in from...to {
            let a = pts[i], b = pts[i + 1]
            let cosl = cos(a[0] * .pi / 180)
            let bx = (b[1] - a[1]) * 111320 * cosl
            let by = (b[0] - a[0]) * 111320
            let px = (me[1] - a[1]) * 111320 * cosl
            let py = (me[0] - a[0]) * 111320
            let l2 = bx * bx + by * by
            var t = l2 < 1e-6 ? 0 : (px * bx + py * by) / l2
            t = max(0, min(1, t))
            let dx = px - t * bx, dy = py - t * by
            let d = (dx * dx + dy * dy).squareRoot()
            if d < bd { bd = d; bi = i; bt = t }
        }
        return (bi, bd, bt)
    }

    /// Volá se po každé poloze.
    func update(_ lat: Double, _ lon: Double) {
        let n = pts.count
        if !active || n < 2 { return }
        let me = [lat, lon]
        var r = scan(me, max(0, idx - 30), min(n - 2, idx + 300))
        if r.1 > 150 {
            let g = scan(me, 0, n - 2)
            if g.1 < r.1 { r = g }
        }
        idx = r.0
        offM = r.1
        progressM = cum[idx] + r.2 * (cum[idx + 1] - cum[idx])
        if offM > 60 { offCount += 1; if offCount >= 3 && !off { off = true } }
        else if offM < 40 { offCount = 0; if off { off = false } }
        let fin = totalM - progressM < 25
        if fin != finished { finished = fin }
        recalcTurn()
        if voiceOn && !suppressVoice(), let s = nextSpeech() { Speaker.shared.speak(s) }
    }

    func start(_ r: BResult, name nm: String, profile prof: String, fallback fb: String?) {
        profile = prof
        fallback = fb
        name = nm
        active = true
        setRoute(r.pts, r.cls.count == r.pts.count ? r.cls : [Int](repeating: 3, count: r.pts.count))
        save()
        startCount += 1
        if voiceOn { Speaker.shared.speak("Navigace spuštěna") }
    }

    /// Index bodu původní trasy, kam se má vrátit (cca 400 m za nejbližším bodem před námi).
    func rejoinIndex(_ lat: Double, _ lon: Double) -> Int {
        if pts.count < 2 { return 0 }
        let me = [lat, lon]
        let from = max(0, idx - 5)
        var best = from
        var bd = Double.greatestFiniteMagnitude
        var j = from
        while j < pts.count && cum[j] - cum[from] < 6000 {
            let d = dist(me, pts[j])
            if d < bd { bd = d; best = j }
            j += 1
        }
        var t = best
        while t < pts.count - 1 && cum[t] - cum[best] < 400 { t += 1 }
        return t
    }

    /// Přepočet po sjetí z trasy: krátký úsek z polohy na trasu a dál původní trasa.
    func reroute(lat: Double, lon: Double, completion: @escaping (String?) -> Void) {
        if rerouting || !active { return }
        rerouting = true
        let prof = profile, fb = fallback
        if HomeStore.shared.navigating(self), let h = HomeStore.shared.pos {
            Task { @MainActor in
                do {
                    let r = try await BRouter.route([[lat, lon], [h.latitude, h.longitude]], profile: prof, fallback: fb)
                    self.rerouting = false
                    if self.active { self.replace(r) }
                    completion(nil)
                } catch { self.rerouting = false; completion(error.localizedDescription) }
            }
            return
        }
        let t = rejoinIndex(lat, lon)
        let target = pts[t]
        let restPts = Array(pts[t...])
        let restCls: [Int] = cls.count == pts.count ? Array(cls[t...]) : [Int](repeating: 3, count: restPts.count)
        Task {
            do {
                let r = try await BRouter.route([[lat, lon], [target[0], target[1]]], profile: prof, fallback: fb)
                var all = r
                all.pts = r.pts + restPts.dropFirst()
                let c = r.cls.count == r.pts.count ? r.cls : [Int](repeating: 3, count: r.pts.count)
                all.cls = c + restCls.dropFirst()
                all.overlap = -1
                await MainActor.run { self.rerouting = false; self.replace(all); completion(nil) }
            } catch {
                await MainActor.run { self.rerouting = false; completion(error.localizedDescription) }
            }
        }
    }

    func replace(_ r: BResult) {
        setRoute(r.pts, r.cls.count == r.pts.count ? r.cls : [Int](repeating: 3, count: r.pts.count))
        save()
    }

    func stop() {
        active = false
        pts = []
        cls = []
        try? FileManager.default.removeItem(at: Self.file)
        version += 1
    }

    private func save() {
        var s = "#\(profile),\(fallback ?? ""),\(name.replacingOccurrences(of: ",", with: " "))\n"
        for i in 0..<pts.count {
            let p = pts[i]
            s += String(format: "%.6f,%.6f,%.0f,%d", p[0], p[1], p[2], i < cls.count ? cls[i] : 3)
            s += p.count > 3 ? ",\(Int(p[3]))\n" : "\n"
        }
        try? s.write(to: Self.file, atomically: true, encoding: .utf8)
    }

    func load() {
        if active { return }
        guard let txt = try? String(contentsOf: Self.file, encoding: .utf8) else { return }
        var p: [[Double]] = []
        var c: [Int] = []
        var prof = "gravel", fb: String? = "trekking", nm = ""
        for ln in txt.split(separator: "\n") {
            if ln.hasPrefix("#") {
                let h = ln.dropFirst().split(separator: ",", omittingEmptySubsequences: false).map(String.init)
                if h.count > 0 { prof = h[0] }
                if h.count > 1 { fb = h[1].isEmpty ? nil : h[1] }
                if h.count > 2 { nm = h[2] }
                continue
            }
            let s = ln.split(separator: ",").map(String.init)
            if s.count < 4 { continue }
            guard let a = Double(s[0]), let b = Double(s[1]), let e = Double(s[2]), let k = Int(s[3]) else { continue }
            p.append(s.count > 4 ? [a, b, e, Double(s[4]) ?? 0] : [a, b, e]); c.append(k)
        }
        if p.count >= 2 {
            profile = prof; fallback = fb; name = nm
            active = true
            setRoute(p, c)
        }
    }

    private func dirPhrase(_ t: Int) -> String { turnText(t).lowercased() }

    private func nextSpeech() -> String? {
        if !active || pts.count < 2 { return nil }
        if off {
            if Date().timeIntervalSince(offSpoken) > 30 { offSpoken = Date(); return "Jsi mimo trasu" }
            return nil
        }
        offSpoken = .distantPast
        if finished {
            if !doneSpoken { doneSpoken = true; return "Jsi v cíli" }
            return nil
        }
        let key = Int(progressM + nextTurnM)
        if abs(key - spKey) > 25 { spKey = key; spStage = 0 }
        let d = nextTurnM
        if nextTurnType == 0 {
            if spStage < 1 && d <= 200 { spStage = 1; return "Za \(Int((d / 50).rounded()) * 50) metrů cíl" }
            return nil
        }
        if d <= 70 && spStage < 2 { spStage = 2; return dirPhrase(nextTurnType) }
        if d <= 320 && d > 120 && spStage < 1 {
            spStage = 1
            return "Za \(Int((d / 50).rounded()) * 50) metrů, \(dirPhrase(nextTurnType))"
        }
        return nil
    }

    func distText(_ m: Double) -> String {
        if m >= 1000 { return String(format: "%.1f km", m / 1000).replacingOccurrences(of: ".", with: ",") }
        if m >= 100 { return "\(Int((m / 10).rounded()) * 10) m" }
        return "\(Int((m / 5).rounded()) * 5) m"
    }

    func turnText(_ t: Int) -> String {
        if t >= 100 { return t > 100 ? "Kruhový objezd, \(t - 100). výjezd" : "Kruhový objezd" }
        switch t {
        case 0: return "Cíl"
        case 1: return "Mírně doprava"
        case 2: return "Doprava"
        case 3: return "Ostře doprava"
        case -1: return "Mírně doleva"
        case -2: return "Doleva"
        default: return "Ostře doleva"
        }
    }

    func turnArrow(_ t: Int) -> String { t == 0 ? "⚑" : (t > 0 ? "↱" : "↰") }
}
