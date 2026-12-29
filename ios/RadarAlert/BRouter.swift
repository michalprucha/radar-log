import Foundation
import CoreLocation
import UIKit

/// Klient pro BRouter (veřejný server brouter.de). Jen síť a parsování, bez UI.
struct BResult {
    var pts: [[Double]]          // lat, lon, ele
    var lengthM: Double
    var ascentM: Double
    var timeS: Double
    var surface: [Double]        // metry: asfalt, štěrk, terén, neznámé
    var profile: String
    var fellBack: Bool
    var overlap: Double = -1     // podíl cesty zpět, který kopíruje cestu tam (jen okruh)
    var cls: [Int] = []          // třída povrchu úseku, který končí v daném bodě
    var stops: [[Double]] = []   // průjezdní body a cíl v pořadí jízdy, jen pro navigaci
}

struct BError: LocalizedError {
    var msg: String
    var net: Bool = false
    var errorDescription: String? { msg }
}

enum BRouter {
    static let server = "https://brouter.de/brouter"
    static let colors: [UIColor] = [
        UIColor(red: 0x4D / 255, green: 0xA3 / 255, blue: 0xFF / 255, alpha: 1),
        UIColor(red: 0xFF / 255, green: 0xC5 / 255, blue: 0x3D / 255, alpha: 1),
        UIColor(red: 0xA9 / 255, green: 0x7B / 255, blue: 0xFF / 255, alpha: 1),
        UIColor(red: 0x8B / 255, green: 0x97 / 255, blue: 0xAD / 255, alpha: 1)
    ]
    static let names = ["Asfalt", "Štěrk", "Terén", "Neznámé"]

    static func reversed(_ r: BResult) -> BResult {
        let n = r.pts.count
        var o = r
        // po otočení by pokyny platily pro opačný směr
        o.pts = r.pts.reversed().map { Array($0.prefix(3)) }
        if r.cls.count == n && n > 1 {
            o.cls = (0..<n).map { i in i == 0 ? r.cls[n - 1] : r.cls[n - i] }
        }
        return o
    }

    /// wp: lat, lon dvojice (start, případně body mezi, cíl).
    static func route(_ wp: [[Double]], profile: String, fallback: String?, heading: Int? = nil) async throws -> BResult {
        do {
            return try await call(wp, profile: profile, fb: false, nogos: nil, heading: heading)
        } catch let e as BError {
            if let f = fallback, !e.net { return try await call(wp, profile: f, fb: true, nogos: nil, heading: heading) }
            throw e
        }
    }

    private static func call(_ wp: [[Double]], profile: String, fb: Bool, nogos: String?, heading: Int? = nil) async throws -> BResult {
        let ll = wp.map { String(format: "%.6f,%.6f", $0[1], $0[0]) }.joined(separator: "|")
        var s = "\(server)?lonlats=\(ll)&profile=\(profile)&alternativeidx=0&format=geojson&timode=2"
        if let n = nogos { s += "&nogos=\(n)" }
        if let d = heading { s += "&direction=\(d)" }
        guard let url = URL(string: s) else { throw BError(msg: "Špatná adresa") }
        var rq = URLRequest(url: url)
        rq.timeoutInterval = 45
        rq.setValue("RadarAlert-iOS/1.30 (osobni appka)", forHTTPHeaderField: "User-Agent")
        let data: Data
        let resp: URLResponse
        do {
            (data, resp) = try await URLSession.shared.data(for: rq)
        } catch let e as URLError {
            let net = e.code == .notConnectedToInternet || e.code == .timedOut || e.code == .cannotFindHost || e.code == .networkConnectionLost
            throw BError(msg: net ? "Bez připojení k serveru tras" : e.localizedDescription, net: net)
        }
        if let h = resp as? HTTPURLResponse, h.statusCode != 200 {
            let t = String(data: data, encoding: .utf8) ?? ""
            throw BError(msg: "HTTP \(h.statusCode) \(t.prefix(160))".trimmingCharacters(in: .whitespaces))
        }
        return try parse(data, profile: profile, fb: fb)
    }

    static func parse(_ data: Data, profile: String, fb: Bool) throws -> BResult {
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let feats = root["features"] as? [[String: Any]], let f = feats.first,
              let geo = f["geometry"] as? [String: Any], let co = geo["coordinates"] as? [[Double]]
        else { throw BError(msg: "Neočekávaná odpověď serveru") }
        let pr = f["properties"] as? [String: Any] ?? [:]
        var pts: [[Double]] = []
        for p in co where p.count >= 2 { pts.append([p[1], p[0], p.count > 2 ? p[2] : 0]) }
        // pokyny z mapy jako 4. prvek bodu (0 nic, ±1..±3 odbočka, 4 rovně, 100+n kruhový objezd), takže s body
        // projdou skládáním i ukládáním trasy; body bez něj odbočky odhadnou z tvaru
        if let hints = pr["voicehints"] as? [[Any]] {
            var code = [Int](repeating: 0, count: pts.count)
            for h in hints {
                let v = h.compactMap { ($0 as? NSNumber)?.doubleValue }
                if v.count >= 5 && v[0] >= 0 && Int(v[0]) < pts.count { code[Int(v[0])] = hintCode(Int(v[1]), abs(Int(v[2])), v[4]) }
            }
            for i in pts.indices { pts[i].append(Double(code[i])) }
        }
        func num(_ k: String) -> Double {
            if let s = pr[k] as? String { return Double(s) ?? 0 }
            if let d = pr[k] as? Double { return d }
            return 0
        }
        var sf = [Double](repeating: 0, count: 4)
        var cls = [Int](repeating: 3, count: pts.count)
        var ring = [Bool](repeating: false, count: pts.count)
        if let m = pr["messages"] as? [[Any]], m.count > 1, !pts.isEmpty {
            var last = 0
            for i in 1..<m.count {
                let r = m[i].map { "\($0)" }
                if r.count < 10 { continue }
                guard let d = Double(r[3]) else { continue }
                let c = classify(r[9])
                sf[c] += d
                if var lo = Double(r[0]), var la = Double(r[1]) {
                    if abs(lo) > 180 { lo /= 1e6 }
                    if abs(la) > 90 { la /= 1e6 }
                    var best = last
                    var bd = Double.greatestFiniteMagnitude
                    let end = min(pts.count - 1, last + 600)
                    if last <= end {
                        for j in last...end {
                            let dy = pts[j][0] - la, dx = pts[j][1] - lo
                            let dd = dx * dx + dy * dy
                            if dd < bd { bd = dd; best = j }
                        }
                    }
                    if best > last { for k in (last + 1)...best { cls[k] = c; ring[k] = r[9].contains("junction=roundabout") } }
                    last = best
                }
            }
        }
        // 5 = bod výjezdu z kruháku, sám se nehlásí
        for i in pts.indices where ring[i] && (i + 1 >= pts.count || !ring[i + 1]) && pts[i].count > 3 && pts[i][3] < 100 {
            pts[i][3] = 5
        }
        return BResult(pts: pts, lengthM: num("track-length"), ascentM: num("filtered ascend"), timeS: num("total-time"),
                       surface: sf, profile: profile, fellBack: fb, overlap: -1, cls: cls)
    }

    /// Čísla příkazů podle VoiceHint.java v BRouteru.
    private static func hintCode(_ cmd: Int, _ exit: Int, _ angle: Double) -> Int {
        let t = [3, 6, 8, 9].contains(cmd) ? 1 : (abs(angle) >= 130 ? 3 : 2)
        switch cmd {
        case 1: return 4
        case 2, 3, 4, 8: return -t
        case 5, 6, 7, 9: return t
        case 10, 11, 15: return angle > 0 ? 3 : -3
        case 13, 14: return 100 + exit
        default: return 0
        }
    }

    /// 0 asfalt, 1 štěrk, 2 terén, 3 neznámé
    static func classify(_ tags: String) -> Int {
        var t: [String: String] = [:]
        for p in tags.split(separator: " ") {
            if let i = p.firstIndex(of: "=") { t[String(p[p.startIndex..<i])] = String(p[p.index(after: i)...]) }
        }
        if let s = t["surface"] {
            switch s {
            case "asphalt", "paved", "concrete", "concrete:plates", "concrete:lanes", "paving_stones", "sett", "cobblestone", "metal", "wood": return 0
            case "gravel", "fine_gravel", "compacted", "unpaved", "pebblestone", "rock": return 1
            case "dirt", "ground", "grass", "sand", "earth", "mud", "grass_paver", "woodchips": return 2
            default: return 3
            }
        }
        switch t["highway"] ?? "" {
        case "motorway", "trunk", "primary", "secondary", "tertiary", "residential", "unclassified", "living_street", "service", "cycleway", "primary_link", "secondary_link", "tertiary_link": return 0
        case "track":
            switch t["tracktype"] ?? "" {
            case "grade1": return 0
            case "grade2": return 1
            case "grade3", "grade4", "grade5": return 2
            default: return 3
            }
        case "path", "bridleway", "footway", "pedestrian", "steps": return 2
        default: return 3
        }
    }

    /// Úseky stejného povrchu: (třída, souřadnice)
    static func runs(_ r: BResult) -> [(Int, [CLLocationCoordinate2D])] {
        var out: [(Int, [CLLocationCoordinate2D])] = []
        let n = r.pts.count
        var k = 1
        while k < n {
            let c = k < r.cls.count ? r.cls[k] : 3
            var e = k
            while e + 1 < n && (e + 1 < r.cls.count ? r.cls[e + 1] : 3) == c { e += 1 }
            var cs: [CLLocationCoordinate2D] = []
            for j in (k - 1)...e { cs.append(CLLocationCoordinate2D(latitude: r.pts[j][0], longitude: r.pts[j][1])) }
            out.append((c, cs))
            k = e + 1
        }
        return out
    }

    static func gpx(_ name: String, _ pts: [[Double]]) -> String {
        var s = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Radar na kolo\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n"
        s += "<trk><name>\(name.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;"))</name><trkseg>\n"
        for p in pts { s += String(format: "<trkpt lat=\"%.6f\" lon=\"%.6f\"><ele>%.0f</ele></trkpt>\n", p[0], p[1], p[2]) }
        s += "</trkseg></trk></gpx>\n"
        return s
    }

    static func distM(_ a: [Double], _ b: [Double]) -> Double {
        let dy = (a[0] - b[0]) * 111320
        let dx = (a[1] - b[1]) * 111320 * cos((a[0] + b[0]) / 2 * .pi / 180)
        return (dx * dx + dy * dy).squareRoot()
    }

    /// Kde se na trasu napojit: bod, vzdálenost k němu vzduchem, okruh, kolik metrů se přeskočí.
    static func join(_ me: [Double], _ pts: [[Double]]) -> (idx: Int, dist: Double, loop: Bool, skip: Double) {
        var bd = Double.greatestFiniteMagnitude
        for p in pts { bd = min(bd, distM(me, p)) }
        // když trasa vede stejným místem dvakrát, bere se dřívější průjezd
        let i = pts.firstIndex { distM(me, $0) <= bd + 30 } ?? 0
        let loop = distM(pts[0], pts[pts.count - 1]) < 150
        var sk = 0.0
        if i > 0 { for k in 1...i { sk += distM(pts[k - 1], pts[k]) } }
        return (i, distM(me, pts[i]), loop, loop ? 0 : sk)
    }

    private static func withCls(_ r: BResult) -> [Int] {
        r.cls.count == r.pts.count ? r.cls : [Int](repeating: 3, count: r.pts.count)
    }

    /// Trasa z aktuální polohy: napojení v nejbližším bodě (nebo na začátku), okruh se objede celý a vrátí se zpět.
    static func fromHere(_ me: [Double], _ r: BResult, toStart: Bool, profile: String, fallback: String?) async throws -> BResult {
        let oc = withCls(r)
        let j = join(me, r.pts)
        let i = toStart ? 0 : j.idx
        var pts: [[Double]] = Array(r.pts[i...])
        var cls: [Int] = Array(oc[i...])
        if !toStart && j.loop && i > 0 {
            pts += Array(r.pts[1...i])
            cls += Array(oc[1...i])
        }
        var asc = r.ascentM
        let at = [r.pts[i][0], r.pts[i][1]]
        if distM(me, at) > 40 {
            let a = try await route([me, at], profile: profile, fallback: fallback)
            pts = a.pts + pts
            cls = withCls(a) + cls
            asc += a.ascentM
            if !toStart && j.loop {
                let b = try await route([at, me], profile: profile, fallback: fallback)
                pts += b.pts
                cls += withCls(b)
                asc += b.ascentM
            }
        }
        // zdvojené body na spojích
        var op: [[Double]] = []
        var ocl: [Int] = []
        var len = 0.0
        for k in pts.indices {
            if let l = op.last {
                let d = distM(l, pts[k])
                if d < 0.5 { continue }
                len += d
            }
            op.append(pts[k])
            ocl.append(cls[k])
        }
        var o = r
        o.pts = op
        o.cls = ocl
        o.lengthM = len
        o.ascentM = asc
        o.overlap = -1
        return o
    }

    private static func nogosAlong(_ pts: [[Double]]) -> String? {
        if pts.count < 4 { return nil }
        var total = 0.0
        for i in 1..<pts.count { total += distM(pts[i - 1], pts[i]) }
        let step = max(150, total / 120)
        var parts: [String] = []
        var acc = step
        for i in 1..<pts.count {
            acc += distM(pts[i - 1], pts[i])
            if acc < step { continue }
            acc = 0
            let p = pts[i]
            if distM(p, pts[0]) < 350 || distM(p, pts[pts.count - 1]) < 350 { continue }
            parts.append(String(format: "%.6f,%.6f,30", p[1], p[0]))
        }
        return parts.isEmpty ? nil : parts.joined(separator: "|")
    }

    private static func overlapShare(_ back: [[Double]], _ out: [[Double]]) -> Double {
        if back.isEmpty { return 0 }
        var o: [[Double]] = []
        var i = 0
        while i < out.count { o.append(out[i]); i += 2 }
        var near = 0
        for b in back {
            for q in o where distM(b, q) < 30 { near += 1; break }
        }
        return Double(near) / Double(back.count)
    }

    /// Cesta tam podle bodů a zpět do startu jinudy (kde to jde).
    static func loop(_ base: [[Double]], profile: String, fallback: String?) async throws -> BResult {
        let a = try await route(base, profile: profile, fallback: fallback)
        let back = [base[base.count - 1], base[0]]
        var b: BResult? = nil
        if let ng = nogosAlong(a.pts) {
            b = try? await call(back, profile: a.profile, fb: a.fellBack, nogos: ng)
            if let bb = b, bb.lengthM > a.lengthM * 2.5 + 3000 { b = nil }
        }
        if b == nil { b = try await call(back, profile: a.profile, fb: a.fellBack, nogos: nil) }
        let bb = b!
        var sf = [Double](repeating: 0, count: 4)
        for i in 0..<4 { sf[i] = a.surface[i] + bb.surface[i] }
        var pts = a.pts
        pts.append(contentsOf: bb.pts.dropFirst())
        var cl = [Int](repeating: 3, count: pts.count)
        for k in a.cls.indices { cl[k] = a.cls[k] }
        if bb.cls.count > 1 {
            for k in 1..<bb.cls.count where a.pts.count + k - 1 < cl.count { cl[a.pts.count + k - 1] = bb.cls[k] }
        }
        return BResult(pts: pts, lengthM: a.lengthM + bb.lengthM, ascentM: a.ascentM + bb.ascentM, timeS: a.timeS + bb.timeS,
                       surface: sf, profile: a.profile, fellBack: a.fellBack, overlap: overlapShare(bb.pts, a.pts), cls: cl)
    }
}
