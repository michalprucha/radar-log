import Foundation

/// Uložené trasy v appce (Documents/plans/<čas>.csv), stejný formát jako na Androidu.
struct Plan: Identifiable {
    var id: String { file.lastPathComponent }
    var file: URL
    var name: String
    var lengthM: Double
    var ascentM: Double
    var ts: Double
    var profile: String
    var fallback: String?
}

enum Plans {
    private static var dir: URL {
        let d = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("plans")
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }

    private static func len(_ p: [[Double]]) -> Double {
        var s = 0.0
        if p.count > 1 { for i in 1..<p.count { s += BRouter.distM(p[i - 1], p[i]) } }
        return s
    }

    private static func ascent(_ p: [[Double]]) -> Double {
        var up = 0.0
        var ref = p.first?[2] ?? 0
        for q in p {
            if q[2] - ref >= 3 { up += q[2] - ref; ref = q[2] }
            else if ref - q[2] >= 3 { ref = q[2] }
        }
        return up
    }

    @discardableResult
    static func save(name: String, pts: [[Double]], cls: [Int], profile: String, fallback: String?, lengthM: Double = -1, ascentM: Double = -1, wp: [[Double]]? = nil, loop: Bool = false, rev: Bool = false) -> URL? {
        let ts = Int(Date().timeIntervalSince1970 * 1000)
        let f = dir.appendingPathComponent("\(ts).csv")
        let L = lengthM >= 0 ? lengthM : len(pts)
        let A = ascentM >= 0 ? ascentM : ascent(pts)
        let nm = name.replacingOccurrences(of: ",", with: " ").replacingOccurrences(of: "\n", with: " ")
        var s = "#\(profile),\(fallback ?? ""),\(nm),\(Int(L.rounded())),\(Int(A.rounded())),\(ts)\n"
        if let w = wp, w.count >= 2 {
            s += "#wp,\(loop ? (rev ? "2" : "1") : "0"),"
            s += w.map { String(format: "%.6f;%.6f", $0[0], $0[1]) }.joined(separator: "|") + "\n"
        }
        for i in 0..<pts.count {
            let p = pts[i]
            s += String(format: "%.6f,%.6f,%.0f,%d", p[0], p[1], p[2], i < cls.count ? cls[i] : 3)
            s += p.count > 3 ? ",\(Int(p[3]))\n" : "\n"
        }
        do { try s.write(to: f, atomically: true, encoding: .utf8) } catch { return nil }
        return f
    }

    static func list() -> [Plan] {
        let fs = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? []
        var out: [Plan] = []
        for f in fs where f.pathExtension == "csv" {
            guard let txt = try? String(contentsOf: f, encoding: .utf8), let h = txt.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: true).first, h.hasPrefix("#") else { continue }
            let s = h.dropFirst().split(separator: ",", omittingEmptySubsequences: false).map(String.init)
            func g(_ i: Int) -> String { i < s.count ? s[i] : "" }
            out.append(Plan(file: f, name: g(2).isEmpty ? f.lastPathComponent : g(2), lengthM: Double(g(3)) ?? 0, ascentM: Double(g(4)) ?? 0,
                            ts: Double(g(5)) ?? 0, profile: g(0).isEmpty ? "gravel" : g(0), fallback: g(1).isEmpty ? nil : g(1)))
        }
        return out.sorted { $0.ts > $1.ts }
    }

    static func load(_ p: Plan) -> BResult? {
        guard let txt = try? String(contentsOf: p.file, encoding: .utf8) else { return nil }
        var pts: [[Double]] = []
        var c: [Int] = []
        for ln in txt.split(separator: "\n") {
            if ln.hasPrefix("#") { continue }
            let s = ln.split(separator: ",").map(String.init)
            if s.count < 4 { continue }
            guard let a = Double(s[0]), let b = Double(s[1]), let e = Double(s[2]), let k = Int(s[3]) else { continue }
            pts.append(s.count > 4 ? [a, b, e, Double(s[4]) ?? 0] : [a, b, e]); c.append(k)
        }
        if pts.count < 2 { return nil }
        var sf: [Double] = [0, 0, 0, 0]
        for i in 1..<pts.count { sf[max(0, min(3, c[i]))] += BRouter.distM(pts[i - 1], pts[i]) }
        return BResult(pts: pts, lengthM: p.lengthM, ascentM: p.ascentM, timeS: 0, surface: sf, profile: p.profile, fellBack: false, overlap: -1, cls: c)
    }

    /// Body trasy pro úpravu (start, průjezdní, cíl) a příznak okruhu.
    static func waypoints(_ p: Plan) -> ([[Double]], Bool)? {
        if let txt = try? String(contentsOf: p.file, encoding: .utf8) {
            for ln in txt.split(separator: "\n") where ln.hasPrefix("#wp,") {
                let s = ln.split(separator: ",", maxSplits: 2, omittingEmptySubsequences: false).map(String.init)
                let lp = s.count > 1 && s[1] != "0"
                var w: [[Double]] = []
                if s.count > 2 {
                    for it in s[2].split(separator: "|") {
                        let q = it.split(separator: ";")
                        if q.count == 2, let a = Double(q[0]), let b = Double(q[1]) { w.append([a, b]) }
                    }
                }
                if w.count >= 2 { return (w, lp) }
            }
        }
        guard let r = load(p), let a = r.pts.first, let b = r.pts.last else { return nil }
        return ([[a[0], a[1]], [b[0], b[1]]], false)
    }

    /// Body, přes které se má po přepočtu ještě jet: bez startu, u okruhu s návratem na start.
    static func stops(_ wp: [[Double]], loop: Bool, rev: Bool) -> [[Double]] {
        guard wp.count >= 2 else { return [] }
        let mid = Array(wp.dropFirst())
        return loop ? (rev ? mid.reversed() : mid) + [wp[0]] : mid
    }

    /// Příznak z řádku #wp: "0" bez okruhu, "1" okruh, "2" otočený okruh. Nil, když trasa body nemá (GPX, starší).
    static func wpFlag(_ p: Plan) -> String? {
        guard let txt = try? String(contentsOf: p.file, encoding: .utf8) else { return nil }
        guard let ln = txt.split(separator: "\n").first(where: { $0.hasPrefix("#wp,") }) else { return nil }
        let s = ln.split(separator: ",", omittingEmptySubsequences: false)
        return s.count > 1 ? String(s[1]) : nil
    }

    static func delete(_ p: Plan) { try? FileManager.default.removeItem(at: p.file) }

    /// Import GPX: trkpt / rtept, volitelně <ele>.
    static func parseGpx(_ data: Data) -> (String, [[Double]])? {
        final class D: NSObject, XMLParserDelegate {
            var pts: [[Double]] = []
            var name = ""
            var cur: [Double]? = nil
            var text = ""
            var inEle = false
            var inName = false
            func parser(_ parser: XMLParser, didStartElement e: String, namespaceURI: String?, qualifiedName: String?, attributes a: [String: String]) {
                if e == "trkpt" || e == "rtept" {
                    if let la = Double(a["lat"] ?? ""), let lo = Double(a["lon"] ?? "") { cur = [la, lo, 0] } else { cur = nil }
                } else if e == "ele" { inEle = true; text = "" }
                else if e == "name" && name.isEmpty { inName = true; text = "" }
            }
            func parser(_ parser: XMLParser, foundCharacters s: String) { if inEle || inName { text += s } }
            func parser(_ parser: XMLParser, didEndElement e: String, namespaceURI: String?, qualifiedName: String?) {
                if e == "ele" { if cur != nil { cur![2] = Double(text.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0 }; inEle = false }
                else if e == "name" { if inName { name = text.trimmingCharacters(in: .whitespacesAndNewlines) }; inName = false }
                else if e == "trkpt" || e == "rtept" { if let c = cur { pts.append(c) }; cur = nil }
            }
        }
        let d = D()
        let p = XMLParser(data: data)
        p.delegate = d
        p.parse()
        if d.pts.count < 2 { return nil }
        return (d.name.isEmpty ? "Importovaná trasa" : d.name, d.pts)
    }
}
