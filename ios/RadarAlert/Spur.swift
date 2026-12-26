import Foundation

/// Po napojení přepočtu odřízne „ocásek“: konec nového úseku, po kterém se původní trasa hned vrací.
enum Spur {
    private static let M = 111_320.0

    /// leg končí v bodě rest[0]; rest je zbytek původní trasy.
    static func join(_ leg: [[Double]], _ legCls: [Int], _ rest: [[Double]], _ restCls: [Int]) -> (pts: [[Double]], cls: [Int], cutM: Double) {
        let plain = (pts: leg + rest.dropFirst(), cls: legCls + restCls.dropFirst(), cutM: 0.0)
        if leg.count < 2 || rest.count < 2 { return plain }
        var cl = [Double](repeating: 0, count: leg.count)
        for i in 1..<leg.count { cl[i] = cl[i - 1] + dist(leg[i - 1], leg[i]) }
        var cr = [Double](repeating: 0, count: rest.count)
        for i in 1..<rest.count { cr[i] = cr[i - 1] + dist(rest[i - 1], rest[i]) }
        var a = cl[leg.count - 1]   // místo na novém úseku, kam až se zbytek vrátil
        var b = 0.0                 // totéž na zbytku
        var k = 0
        var d = 5.0
        while d <= min(cr[rest.count - 1], 1500) {
            while k < rest.count - 2 && cr[k + 1] < d { k += 1 }
            let q = at(rest, cr, k, d)
            var best = Double.greatestFiniteMagnitude
            var pos = a
            for i in 0..<(leg.count - 1) {
                if cl[i] > a + 3 || cl[i + 1] < a - 60 { continue }
                let s = project(q, leg[i], leg[i + 1])
                let p = cl[i] + s.t * (cl[i + 1] - cl[i])
                if p <= a + 3 && s.d < best { best = s.d; pos = p }
            }
            if best > 12 { break }
            a = min(a, pos)
            b = d
            d += 5
        }
        if cl[leg.count - 1] - a < 30 { return plain }
        var n = 0
        while n < leg.count - 1 && cl[n] < a - 1 { n += 1 }
        var m = 0
        while m < rest.count - 1 && cr[m] <= b + 1 { m += 1 }
        let cut = at(leg, cl, max(0, n - 1), a)
        var joint = leg[n]
        joint[0] = cut[0]
        joint[1] = cut[1]
        // pokyn v místě řezu patřil k ocásku, nový se určí z úhlu
        if joint.count > 3 {
            var t = 0
            if n > 0 {
                var turn = bearing(joint, rest[m]) - bearing(leg[n - 1], joint)
                while turn > 180 { turn -= 360 }
                while turn < -180 { turn += 360 }
                let x = abs(turn)
                if x >= 45 { t = (x < 75 ? 1 : (x < 130 ? 2 : 3)) * (turn > 0 ? 1 : -1) }
            }
            joint[3] = Double(t)
        }
        var out = Array(leg[0..<n])
        out.append(joint)
        out.append(contentsOf: rest[m...])
        let c = Array(legCls[0...n]) + Array(restCls[m...])
        return (out, c, cl[leg.count - 1] - a)
    }

    private static func dist(_ a: [Double], _ b: [Double]) -> Double {
        hypot((b[1] - a[1]) * M * cos(a[0] * .pi / 180), (b[0] - a[0]) * M)
    }

    private static func bearing(_ a: [Double], _ b: [Double]) -> Double {
        atan2((b[1] - a[1]) * cos(a[0] * .pi / 180), b[0] - a[0]) * 180 / .pi
    }

    private static func at(_ p: [[Double]], _ cum: [Double], _ i: Int, _ d: Double) -> [Double] {
        let len = cum[i + 1] - cum[i]
        let f = len < 0.01 ? 0 : max(0, min(1, (d - cum[i]) / len))
        return [p[i][0] + (p[i + 1][0] - p[i][0]) * f, p[i][1] + (p[i + 1][1] - p[i][1]) * f]
    }

    /// Vzdálenost bodu od úsečky a poměrné místo na ní.
    private static func project(_ q: [Double], _ a: [Double], _ b: [Double]) -> (d: Double, t: Double) {
        let c = cos(a[0] * .pi / 180)
        let bx = (b[1] - a[1]) * M * c, by = (b[0] - a[0]) * M
        let px = (q[1] - a[1]) * M * c, py = (q[0] - a[0]) * M
        let l2 = bx * bx + by * by
        let t = l2 < 1e-6 ? 0 : max(0, min(1, (px * bx + py * by) / l2))
        return (hypot(px - t * bx, py - t * by), t)
    }
}
