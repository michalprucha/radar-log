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
    @Published var onRing = false       // jsi na kruháku, metry se neukazují
    @Published var nextTurnType = 0     // 0 cíl, +1..+3 doprava, -1..-3 doleva, 4 rovně
    @Published var finished = false
    @Published var voiceOn: Bool = UserDefaults.standard.object(forKey: "navVoice") as? Bool ?? true {
        didSet { UserDefaults.standard.set(voiceOn, forKey: "navVoice") }
    }
    @Published var rerouting = false
    @Published private(set) var startCount = 0
    struct Part { var pts: [[Double]]; var cls: [Int] }
    /// Projeté úseky z doby před přepočtem, jen pro zobrazení.
    private(set) var done: [Part] = []
    /// Zkušební jízda: neukládá se a nespouští záznam jízdy.
    private(set) var sim = false

    var name = ""
    var profile = "gravel"
    var fallback: String? = "trekking"
    var pts: [[Double]] = []
    var cls: [Int] = []
    var totalM = 0.0
    /// Když vrátí true, hlasové pokyny se nepřehrávají (např. auto za tebou).
    var suppressVoice: () -> Bool = { false }
    var toneBusy: () -> Bool = { false }

    private var cum: [Double] = []
    private var flatCum: [Double] = []

    /// Zbytek trasy v metrech po rovině.
    var flatLeftM: Double {
        let left = max(0, totalM - progressM)
        guard flatCum.count == cum.count, cum.count > 1, let end = flatCum.last else { return left }
        var i = min(max(idx, 0), cum.count - 2)
        while i < cum.count - 2 && cum[i + 1] <= progressM { i += 1 }
        let seg = cum[i + 1] - cum[i]
        let f = seg > 0 ? min(max((progressM - cum[i]) / seg, 0), 1) : 0
        return max(left * 0.6, end - (flatCum[i] + (flatCum[i + 1] - flatCum[i]) * f))
    }
    private struct Turn { var idx: Int; var type: Int; var until: Int }
    private var nextAt = 0.0
    private var turns: [Turn] = []
    private var idx = 0
    private var offCount = 0
    private var spKey = -1000
    private var spStage = 0
    private var offSpoken = Date.distantPast
    private var matched = false        // od nastavení trasy už jsme na ní byli
    private var jumps = 0
    private var offSince = Date.distantPast
    private var autoAt = Date.distantPast
    private var autoFrom: [Double]? = nil
    private var lastPos: [Double]? = nil
    private var heading = 0.0
    private var headingAt = Date.distantPast
    private var doneSpoken = false
    private var stops: [[Double]] = []   // zbývající průjezdní body a cíl
    private var stopM: [Double] = []     // kde na trase leží
    private var tried: (p: [Double], d: Double)? = nil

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
        flatCum = Eta.flat(p, cum)
        turns = findTurns()
        idx = 0
        progressM = 0
        off = false
        offCount = 0
        offM = 0
        matched = false
        jumps = 0
        finished = false
        spKey = -1000
        spStage = 0
        offSpoken = .distantPast
        doneSpoken = false
        version += 1
        placeStops()
        recalcTurn()
    }

    private func placeStops() {
        var from = 0
        stopM = stops.map { s in
            if pts.isEmpty { return 0 }
            let near = (from..<pts.count).map { dist(s, pts[$0]) }.min() ?? 0
            var i = from
            while i < pts.count - 1 && dist(s, pts[i]) > near + 30 { i += 1 }
            while i < pts.count - 1 && dist(s, pts[i + 1]) < dist(s, pts[i]) { i += 1 }
            from = i
            return cum[i]
        }
    }

    private func passStops(_ me: [Double]) {
        while stops.count > 1 && ((matched && progressM >= stopM[0] - 30) || dist(me, stops[0]) < 60) {
            stops.removeFirst()
            stopM.removeFirst()
        }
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
                    res.append(Turn(idx: bi, type: bd > 0 ? t : -t, until: bi))
                    lastAt = cum[bi]
                }
                while j < cand.count && cum[cand[j].0] - cum[k] < 40 { j += 1 }
            } else { j += 1 }
        }
        for k in 0..<n where pts[k].count > 3 && pts[k][3] != 0 && pts[k][3] != 5 {
            let type = Int(pts[k][3])
            var until = k
            if type >= 100 {
                var e = k + 1
                while e < n && cum[e] - cum[k] <= 400 {
                    let c = pts[e].count > 3 ? Int(pts[e][3]) : 0
                    if c == 5 { until = e; break }
                    if c >= 100 { break }
                    e += 1
                }
            }
            res.append(Turn(idx: k, type: type, until: until))
        }
        res.sort { $0.idx < $1.idx }
        // „mírně“ nebo „rovně“ těsně před kruhákem by ho jinak schovalo až k nájezdu
        // totéž do 50 m za výjezdem: bývá to jen zatáčka u dělicího ostrůvku
        return res.filter { t in
            !((abs(t.type) == 1 || t.type == 4) && res.contains {
                $0.type >= 100 && (($0.idx > t.idx && cum[$0.idx] - cum[t.idx] <= 60) ||
                    ($0.until > $0.idx && t.idx > $0.idx && cum[t.idx] - cum[$0.until] <= 50))
            })
        }
    }

    private func recalcTurn() {
        // kruhák zůstává na kartě až do výjezdu, na něm se ukazuje vzdálenost k výjezdu
        for t in turns {
            // bez značky výjezdu (starší uložené trasy) aspoň 40 m za nájezd
            let end = t.type < 100 ? cum[t.idx] - 8 : (t.until > t.idx ? cum[t.until] + 15 : cum[t.idx] + 40)
            if end <= progressM { continue }
            nextAt = cum[t.idx]
            nextTurnM = cum[t.idx] > progressM ? cum[t.idx] - progressM : end - progressM
            onRing = t.type >= 100 && cum[t.idx] <= progressM
            nextTurnType = t.type
            return
        }
        nextAt = totalM
        nextTurnM = max(0, totalM - progressM)
        onRing = false
        nextTurnType = 0
    }

    /// hold: penalizace za vzdálenost od dosavadního postupu, aby se u okruhu a cesty tam a zpět nepřeskakovalo.
    private func scan(_ me: [Double], _ from: Int, _ to: Int, _ hold: Double) -> (Int, Double, Double) {
        var bi = from
        var bd = Double.greatestFiniteMagnitude
        var bt = 0.0
        var best = Double.greatestFiniteMagnitude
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
            let score = d + hold * abs(cum[i] - progressM)
            if score < best { best = score; bd = d; bi = i; bt = t }
        }
        return (bi, bd, bt)
    }

    /// Volá se po každé poloze.
    var speedKmh = -1.0      // rychlost k poslední poloze, -1 = neznámá

    func update(_ lat: Double, _ lon: Double) {
        let n = pts.count
        if !active || n < 2 { return }
        let now = Date()
        let me = [lat, lon]
        if let last = lastPos {
            if dist(last, me) >= 10 {
                heading = (bearing(last, me) + 360).truncatingRemainder(dividingBy: 360)
                headingAt = now
                lastPos = me
            }
        } else { lastPos = me }
        var lo = min(idx, n - 2)
        while lo > 0 && progressM - cum[lo] < 200 { lo -= 1 }
        var hi = lo
        while hi < n - 2 && cum[hi] - progressM < 1000 { hi += 1 }
        var r = scan(me, lo, hi, 0.01)
        if r.1 > 60 {
            // dál na trase chytit až po třech polohách za sebou; na začátku hned
            let g = scan(me, 0, n - 2, 0)
            jumps = g.1 < 40 ? jumps + 1 : 0
            if (!matched && g.1 < r.1) || jumps >= 3 { r = g }
        } else { jumps = 0 }
        offM = r.1
        // mimo trasu se postup nehýbe, jinak by přepočet navazoval na jiný úsek
        if r.1 <= 60 {
            matched = true
            idx = r.0
            progressM = cum[idx] + r.2 * (cum[idx + 1] - cum[idx])
        }
        if offM > 60 { offCount += 1; if offCount >= 3 && !off { off = true; offSince = now } }
        else if offM < 40 { offCount = 0; if off { off = false } }
        passStops(me)
        let fin = totalM - progressM < 25
        if fin != finished { finished = fin }
        recalcTurn()
        // s autem za zády jen číslo výjezdu, a to když nezní varování
        if voiceOn, let s = !suppressVoice() ? nextSpeech() : (toneBusy() ? nil : exitSpeech()) { Speaker.shared.speak(s) }
        // sám se přepočítá po 10 s mimo trasu; bez pohybu aspoň 50 m se pokus neopakuje
        if off && matched && !finished && !rerouting && now.timeIntervalSince(offSince) >= 10
            && now.timeIntervalSince(autoAt) >= 30 && (autoFrom.map { dist($0, me) >= 50 } ?? true) {
            autoAt = now
            autoFrom = me
            if voiceOn && !suppressVoice() { Speaker.shared.speak("Přepočítávám") }
            reroute(lat: lat, lon: lon) { _ in }
        }
    }

    func start(_ r: BResult, name nm: String, profile prof: String, fallback fb: String?, sim s: Bool = false) {
        sim = s
        done = []
        profile = prof
        fallback = fb
        name = nm
        active = true
        stops = r.stops
        tried = nil
        setRoute(r.pts, r.cls.count == r.pts.count ? r.cls : [Int](repeating: 3, count: r.pts.count))
        save()
        if !s { startCount += 1 }
        Compare.shared.reset()
        if voiceOn { Speaker.shared.speak("Navigace spuštěna") }
    }

    /// Body původní trasy, kam se dá vrátit: cca 200 m, 1 a 4 km za nejbližším bodem před námi.
    private func rejoinIndexes(_ lat: Double, _ lon: Double) -> [Int] {
        let me = [lat, lon]
        let from = max(0, idx - 5)
        var best = from
        var bd = Double.greatestFiniteMagnitude
        var j = from
        while j < pts.count && cum[j] - cum[from] < 3000 {
            let d = dist(me, pts[j])
            if d < bd { bd = d; best = j }
            j += 1
        }
        var out: [Int] = []
        for ahead in [200.0, 1000.0, 4000.0] {
            var t = best
            while t < pts.count - 1 && cum[t] - cum[best] < ahead { t += 1 }
            if !out.contains(t) { out.append(t) }
        }
        return out
    }

    /// Přepočet po sjetí z trasy: přes zbývající body do cíle. Trasa bez bodů (GPX) se napojí na původní.
    func reroute(lat: Double, lon: Double, completion: @escaping (String?) -> Void) {
        if rerouting || !active || pts.count < 2 { return }
        rerouting = true
        let prof = profile, fb = fallback
        let dir: Int? = Date().timeIntervalSince(headingAt) < 15 ? Int(heading.rounded()) : nil
        let ver = version
        let home = HomeStore.shared.navigating(self) ? HomeStore.shared.pos : nil
        let old = pts
        let oldCls = cls.count == pts.count ? cls : [Int](repeating: 3, count: pts.count)
        let me = [lat, lon]
        var list = stops
        // od bodu, ke kterému vedl minulý přepočet, se jede pryč: jezdec ho vynechává
        if list.count > 1, let t = tried, t.p == list[0], dist(me, t.p) > t.d { list.removeFirst() }
        let targets = home == nil && list.isEmpty ? rejoinIndexes(lat, lon) : []
        let remaining = targets.map { totalM - cum[$0] }
        Task { @MainActor in
            do {
                let all: BResult
                if let h = home {
                    all = try await BRouter.route([[lat, lon], [h.latitude, h.longitude]], profile: prof, fallback: fb, heading: dir)
                } else if !list.isEmpty {
                    all = try await BRouter.route([me] + list, profile: prof, fallback: fb, heading: dir)
                } else {
                    var pick: (r: BResult, j: (pts: [[Double]], cls: [Int], cutM: Double), m: Double)? = nil
                    var fail: Error? = nil
                    // veřejný server souběžné dotazy zabíjí, proto po řadě; když je pomalý, stačí první nalezená
                    let began = Date()
                    for (i, t) in targets.enumerated() {
                        if pick != nil && Date().timeIntervalSince(began) > 6 { break }
                        do {
                            let r = try await BRouter.route([[lat, lon], [old[t][0], old[t][1]]], profile: prof, fallback: fb, heading: dir)
                            let c = r.cls.count == r.pts.count ? r.cls : [Int](repeating: 3, count: r.pts.count)
                            let j = Spur.join(r.pts, c, Array(old[t...]), Array(oldCls[t...]))
                            let m = r.lengthM + remaining[i] - 2 * j.cutM
                            // vzdálenější bod jen když ušetří znatelný kus
                            if pick == nil || m < pick!.m - 100 { pick = (r, j, m) }
                        } catch { fail = error }
                    }
                    guard let p = pick else { throw fail ?? BError(msg: "Trasa nenalezena") }
                    var joined = p.r
                    joined.pts = p.j.pts
                    joined.cls = p.j.cls
                    joined.overlap = -1
                    all = joined
                }
                self.rerouting = false
                if self.active && self.version == ver {
                    if home == nil {
                        self.stops = list
                        self.tried = list.first.map { (p: $0, d: self.dist(me, $0)) }
                    }
                    self.replace(all)
                }
                completion(nil)
            } catch {
                self.rerouting = false
                completion(error.localizedDescription)
            }
        }
    }

    private func keepRidden() {
        if !matched || progressM < 20 || idx > pts.count - 2 { return }
        var part = Array(pts[0...idx])
        let len = cum[idx + 1] - cum[idx]
        let f = len < 0.01 ? 0 : max(0, min(1, (progressM - cum[idx]) / len))
        let a = pts[idx], b = pts[idx + 1]
        part.append([a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2]])
        done.append(Part(pts: part, cls: part.indices.map { $0 < cls.count ? cls[$0] : 3 }))
    }

    func replace(_ r: BResult) {
        keepRidden()
        setRoute(r.pts, r.cls.count == r.pts.count ? r.cls : [Int](repeating: 3, count: r.pts.count))
        save()
    }

    func stop() {
        Compare.shared.reset()
        done = []
        stops = []
        tried = nil
        sim = false
        active = false
        pts = []
        cls = []
        try? FileManager.default.removeItem(at: Self.file)
        version += 1
    }

    private func save() {
        if sim { return }
        var s = "#\(profile),\(fallback ?? ""),\(name.replacingOccurrences(of: ",", with: " "))\n"
        for i in 0..<pts.count {
            let p = pts[i]
            s += String(format: "%.6f,%.6f,%.0f,%d", p[0], p[1], p[2], i < cls.count ? cls[i] : 3)
            s += p.count > 3 ? ",\(Int(p[3]))\n" : "\n"
        }
        for p in stops { s += String(format: "*%.6f,%.6f\n", p[0], p[1]) }
        // projeté úseky: ^ začíná úsek, ~ pokračuje
        for part in done {
            for (i, p) in part.pts.enumerated() {
                s += (i == 0 ? "^" : "~") + String(format: "%.6f,%.6f,%d\n", p[0], p[1], part.cls[i])
            }
        }
        try? s.write(to: Self.file, atomically: true, encoding: .utf8)
    }

    func load() {
        if active { return }
        guard let txt = try? String(contentsOf: Self.file, encoding: .utf8) else { return }
        var p: [[Double]] = []
        var c: [Int] = []
        var old: [Part] = []
        var st: [[Double]] = []
        var prof = "gravel", fb: String? = "trekking", nm = ""
        for ln in txt.split(separator: "\n") {
            if ln.hasPrefix("#") {
                let h = ln.dropFirst().split(separator: ",", omittingEmptySubsequences: false).map(String.init)
                if h.count > 0 { prof = h[0] }
                if h.count > 1 { fb = h[1].isEmpty ? nil : h[1] }
                if h.count > 2 { nm = h[2] }
                continue
            }
            if ln.hasPrefix("*") {
                let s = ln.dropFirst().split(separator: ",").map(String.init)
                if s.count > 1, let a = Double(s[0]), let b = Double(s[1]) { st.append([a, b]) }
                continue
            }
            if ln.hasPrefix("^") || ln.hasPrefix("~") {
                if ln.hasPrefix("^") { old.append(Part(pts: [], cls: [])) }
                let s = ln.dropFirst().split(separator: ",").map(String.init)
                if !old.isEmpty, s.count > 2, let a = Double(s[0]), let b = Double(s[1]), let k = Int(s[2]) {
                    old[old.count - 1].pts.append([a, b, 0])
                    old[old.count - 1].cls.append(k)
                }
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
            done = old
            stops = st
            setRoute(p, c)
        }
    }

    private let ordinals = ["první", "druhý", "třetí", "čtvrtý", "pátý", "šestý", "sedmý", "osmý", "devátý", "desátý"]

    /// „třetí výjezd“ slovy, ať hlas nečte číslici jako „tři“.
    private func exitWords(_ t: Int) -> String {
        (ordinals.indices.contains(t - 101) ? ordinals[t - 101] : "\(t - 100).") + " výjezd"
    }

    private func dirPhrase(_ t: Int) -> String { t > 100 ? "kruhový objezd, " + exitWords(t) : turnText(t).lowercased() }

    private var atEntry: Bool {
        let v = speedKmh / 3.6
        return onRing || nextTurnM <= (v < 0 ? 15 : min(max(v * 3, 10), 20))
    }

    private func syncStage() {
        let key = Int(nextAt)
        if abs(key - spKey) > 25 { spKey = key; spStage = 0 }
    }

    /// Číslo výjezdu na vjezdu do kruháku. Zazní i s autem za zády.
    private func exitSpeech() -> String? {
        if !active || pts.count < 2 || off || finished || nextTurnType <= 100 { return nil }
        syncStage()
        if spStage >= 3 || !atEntry { return nil }
        spStage = 3
        let s = exitWords(nextTurnType)
        return s.prefix(1).uppercased() + s.dropFirst()
    }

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
        syncStage()
        let d = nextTurnM
        if nextTurnType == 0 {
            if spStage < 1 && d <= 200 { spStage = 1; return "Za \(Int((d / 50).rounded()) * 50) metrů cíl" }
            return nil
        }
        // poslední pokyn podle rychlosti; hláška ke kruháku je delší, proto dřív
        let ring = nextTurnType >= 100
        let v = speedKmh / 3.6
        let lead: Double = v < 0 ? (ring ? 55 : 40) : (ring ? min(max(v * 7, 35), 70) : min(max(v * 5, 20), 50))
        if d <= lead && spStage < 2 { spStage = ring && atEntry ? 3 : 2; return dirPhrase(nextTurnType) }
        if let s = exitSpeech() { return s }
        if d <= 320 && d > 120 && spStage < 1 {
            spStage = 1
            return "Za \(Int((d / 50).rounded()) * 50) metrů, \(dirPhrase(nextTurnType))"
        }
        return nil
    }

    func exitText(_ t: Int) -> String { t > 100 ? "\(t - 100). výjezd" : "Kruhový objezd" }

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
        case 4: return "Rovně"
        case -1: return "Mírně doleva"
        case -2: return "Doleva"
        default: return "Ostře doleva"
        }
    }

    func turnArrow(_ t: Int) -> String { t == 0 ? "⚑" : t == 4 ? "↑" : (t > 0 ? "↱" : "↰") }
}
