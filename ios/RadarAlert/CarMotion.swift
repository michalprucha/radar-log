import Foundation

/// Plynulý pohyb aut: každé se sleduje zvlášť, mezi skoky radaru (3 m) pokračuje svou rychlostí. Stejný výpočet má Android v CarMotion.kt.
final class CarMotion {
    struct Shown: Identifiable {
        let id: Int
        let m: Double           // poloha v metrech
        let label: Int          // poslední údaj radaru
        let age: Double         // s od objevení
        let gone: Double        // s od zmizení, 0 = je vidět
        let near: Bool          // zmizelo u kola, tedy projelo
        var gap: Double         // m k bližšímu viditelnému autu
    }

    private struct Car {
        let id: Int
        var m: Double
        var t: Double
        var v = 0.0
        var e = 0.0
        var ev = 0.0
        var hist: [(t: Double, m: Double)]
        let born: Double
        var seen: Double
        var out = 0.0
        var near = false
    }

    private var cars: [Car] = []
    private var nextId = 0
    private var last = -Double.infinity

    /// Údaj radaru, posun rychlostí nejvýš o 5 m a tlumené vyrovnání odchylky.
    private func at(_ c: Car, _ t: Double) -> (m: Double, v: Double) {
        let d = t - c.t
        let k = c.ev + 3 * c.e
        let x = exp(-3 * d)
        let s = c.v * d
        let moved = max(-5, min(5, s))
        let m = c.m + moved + (c.e + k * d) * x
        let base = abs(s) > 5 ? 0 : c.v
        return (m, base + (c.ev - 3 * k * d) * x)
    }

    private func set(_ a: [Int], _ t: Double) {
        if t - last > 1.5 { cars.removeAll() }
        last = t
        var pairs: [(d: Double, c: Int, a: Int)] = []
        for i in cars.indices where cars[i].out == 0 {
            let m = at(cars[i], t).m
            for j in a.indices {
                let d = abs(Double(a[j]) - m)
                if d <= 15 { pairs.append((d: d, c: i, a: j)) }
            }
        }
        pairs.sort { $0.d < $1.d }
        var usedC = Set<Int>()
        var usedA = Set<Int>()
        for p in pairs {
            if usedC.contains(p.c) || usedA.contains(p.a) { continue }
            usedC.insert(p.c)
            usedA.insert(p.a)
            var c = cars[p.c]
            c.seen = t
            let x = Double(a[p.a])
            if x != c.m {
                let q = at(c, t)
                // rychlost z posledních 7 skoků, jeden skok je moc hrubý
                c.hist.append((t: t, m: x))
                if c.hist.count > 7 { c.hist.removeFirst() }
                let h = c.hist[0]
                let v = (x - h.m) / max(0.1, t - h.t)
                c.v = max(-45, min(15, v))
                c.e = q.m - x
                c.ev = q.v - c.v
                c.m = x
                c.t = t
            }
            cars[p.c] = c
        }
        // auto u kola projelo hned, vzdálenému se odpustí krátký výpadek
        for i in cars.indices where cars[i].out == 0 && !usedC.contains(i) {
            if cars[i].m <= 10 || t - cars[i].seen > 0.3 {
                cars[i].out = t
                cars[i].near = cars[i].m <= 20
            }
        }
        for j in a.indices where !usedA.contains(j) {
            let x = Double(a[j])
            cars.append(Car(id: nextId, m: x, t: t, hist: [(t: t, m: x)], born: t, seen: t))
            nextId += 1
        }
        cars.removeAll { $0.out != 0 && t - $0.out >= 0.6 }
    }

    /// Auta pro jeden snímek, nejbližší první. Po zmizení posledního (live false) se údaje radaru už neberou.
    func frame(_ a: [Int], _ t: Double, live: Bool) -> [Shown] {
        if live { set(a, t) }
        var out: [Shown] = cars.map { c in
            let g: Double = c.out == 0 ? 0 : max(0.001, t - c.out)
            return Shown(id: c.id, m: at(c, t).m, label: Int(c.m), age: t - c.born, gone: g, near: c.near, gap: .infinity)
        }
        out.sort { $0.m < $1.m }
        var prev: Double? = nil
        for i in out.indices where out[i].gone == 0 {
            if let q = prev { out[i].gap = out[i].m - q }
            prev = out[i].m
        }
        return out
    }

    /// Plynulý náběh 0 až 1 mezi časy a a b.
    static func ramp(_ t: Double, _ a: Double, _ b: Double) -> Double {
        let x = max(0, min(1, (t - a) / (b - a)))
        return x * x * (3 - 2 * x)
    }
}
