import Foundation

/// Odhad času z vlastního tempa. Tempo i trasa se přepočítávají na „kilometry po rovině“.
enum Eta {
    /// 1 m nahoru se počítá jako 10 m po rovině navíc; z kopce se 2 m ubírají.
    static let up = 10.0, down = 2.0

    /// Délka trasy po rovině ke každému bodu. Výška se bere až od rozdílu 5 m, jinak by šum přidával kopce.
    static func flat(_ pts: [[Double]], _ cum: [Double]) -> [Double] {
        var out = cum
        var ref = pts.first.map { $0.count > 2 ? $0[2] : 0 } ?? 0
        var extra = 0.0
        for i in pts.indices where i < cum.count {
            let e = pts[i].count > 2 ? pts[i][2] : 0
            let dz = e - ref
            if abs(dz) >= 5 { extra += dz > 0 ? dz * up : dz * down; ref = e }
            out[i] = cum[i] + extra
        }
        return out
    }

    /// Uložená jízda má jen nastoupáno; jezdí se hlavně okruhy, takže se klesání bere stejné jako stoupání.
    static func flatKm(_ km: Double, _ ascent: Double) -> Double { km + ascent * (up - down) / 1000 }

    /// Tempo z posledních 10 jízd; krátké a podezřele rychlé (autem) se nepočítají.
    static func history() -> Double? {
        guard let d = UserDefaults.standard.data(forKey: "trip_hist"),
              let all = try? JSONDecoder().decode([TripRecord].self, from: d) else { return nil }
        let a = all.filter { $0.moving >= 600 && $0.avg > 3 && $0.avg <= 35 }.prefix(10)
        let h = a.reduce(0) { $0 + $1.moving } / 3600
        return h > 0 ? a.reduce(0) { $0 + flatKm($1.km, $1.ascent) } / h : nil
    }

    /// v = tempo po rovině (nil = zatím nevíme), ride = už v něm je dnešní jízda.
    static func speed(active: Bool, km: Double, moving: Double, ascent: Double, maxKmh: Double) -> (v: Double?, ride: Bool) {
        let old = history()
        let avg = moving > 0 ? km / (moving / 3600) : 0
        // autem: tempo z kola nedává smysl, platí jen to dnešní
        if active && moving >= 60 && (avg > 35 || maxKmh > 65) { return (flatKm(km, ascent) / (moving / 3600), true) }
        guard active, moving >= 300, avg > 3, avg <= 35 else { return (old, false) }
        let now = flatKm(km, ascent) / (moving / 3600)
        guard let o = old else { return (now, true) }
        let w = moving / (moving + 1200)      // 5 min pětina, 20 min polovina
        return (o * (1 - w) + now * w, true)
    }

    static func text(_ meters: Double, _ kmh: Double) -> String {
        let min = Int((meters / 1000 / kmh * 60).rounded())
        return String(format: "%d:%02d", min / 60, min % 60)
    }

    /// Celý čas trasy pro plánovač; bez historie nil.
    static func plan(_ pts: [[Double]]) -> (time: String, kmh: Int)? {
        guard let v = history(), pts.count > 1 else { return nil }
        var cum = [Double](repeating: 0, count: pts.count)
        for i in 1..<pts.count { cum[i] = cum[i - 1] + BRouter.distM(pts[i - 1], pts[i]) }
        return (text(flat(pts, cum).last ?? 0, v), Int(v.rounded()))
    }
}
