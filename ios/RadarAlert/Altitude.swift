import Foundation
import CoreMotion

/// Vyhlazená výška z GPS. Skok o víc než 40 m se bere, až když ho potvrdí několik měření po sobě.
struct AltFilter {
    private(set) var alt: Double?
    private var jump = 0

    /// `used` = měření se použilo, `jumped` = výška skočila a rozdíl se nemá počítat do stoupání.
    mutating func add(_ a: Double) -> (used: Bool, jumped: Bool) {
        guard let cur = alt else { alt = a; return (true, true) }
        if abs(a - cur) > 40 {
            jump += 1
            if jump < 6 { return (false, false) }
            alt = a
            jump = 0
            return (true, true)
        }
        jump = 0
        alt = cur * 0.7 + a * 0.3
        return (true, false)
    }

    mutating func reset() { alt = nil; jump = 0 }
}

/// Nastoupané metry. S barometrem stačí malý práh, výška z GPS kolísá,
/// proto se víc vyhlazuje a počítá se až od většího rozdílu.
struct Climb {
    private var baro = false
    private var last: Double?
    private var smooth: Double?
    private var ext = 0.0
    private var up = false
    private var n = 0

    mutating func reset() { skip(); up = false }

    /// Další rozdíl výšky se přeskočí (výpadek, skok, jiný zdroj).
    mutating func skip() { last = nil; smooth = nil; n = 0 }

    /// Vrací metry, které se mají přičíst. Ve stoje se kolísání nepočítá.
    mutating func add(_ alt: Double, baro isBaro: Bool, moving: Bool) -> Double {
        if isBaro != baro { skip(); baro = isBaro }
        let a = smooth.map { $0 + (alt - $0) * (isBaro ? 0.4 : 0.1) } ?? alt
        smooth = a
        n += 1
        if let l = last {
            // co se změnilo ve stoje, posune i srovnávací výšku; GPS se navíc na začátku teprve ustaluje
            if !moving || (!isBaro && n <= 15) { ext += a - l }
        } else {
            ext = a
            up = false
        }
        last = a
        let t = isBaro ? 3.0 : 6.0
        if up {
            if a > ext { let d = a - ext; ext = a; return d }
            if a <= ext - t { up = false; ext = a }
        } else if a < ext {
            ext = a
        } else if a - ext >= t {
            let d = a - ext
            ext = a
            up = true
            return d
        }
        return 0
    }
}

/// Nejvyšší rychlost: prostřední ze tří měření po sobě, takže ji jedna chyba GPS nezkazí.
struct TopSpeed {
    private var v: [Double] = []
    mutating func reset() { v = [] }
    mutating func add(_ s: Double) -> Double {
        v.append(s)
        if v.count > 3 { v.removeFirst() }
        return v.count < 3 ? 0 : v.sorted()[1]
    }
}

enum Gap {
    /// Výpadek GPS nad 20 s: započte se vzdušná čára. Vrací čas v pohybu, nebo nil, když se nemá počítat nic.
    static func moving(dist: Double, dt: Double, autoPause: Bool) -> Double? {
        if dt > 1800 || dist < 50 { return nil }
        let kmh = dist / dt * 3.6
        if kmh > 120 { return nil }
        if !autoPause || kmh >= 8 { return dt }
        // část výpadku se nejspíš stálo, čas se odhadne z 12 km/h
        return min(dt, dist / (12 / 3.6))
    }
}

/// Barometr běží jen během jízdy. Bez povolení nebo čidla zůstane stoupání z GPS.
final class Baro {
    private let am = CMAltimeter()
    private var on = false
    private var value: Double?
    private var at = Date.distantPast

    var alt: Double? { Date().timeIntervalSince(at) < 10 ? value : nil }

    func start() {
        guard !on, CMAltimeter.isRelativeAltitudeAvailable() else { return }
        on = true
        value = nil
        am.startRelativeAltitudeUpdates(to: .main) { [weak self] d, _ in
            guard let s = self, s.on, let d = d else { return }
            // výška z tlaku (standardní atmosféra), zajímají nás jen rozdíly
            let a = 44330 * (1 - pow(d.pressure.doubleValue * 10 / 1013.25, 0.190295))
            if let v = s.alt { s.value = v + (a - v) * 0.6 } else { s.value = a }
            s.at = Date()
        }
    }

    func stop() {
        guard on else { return }
        on = false
        am.stopRelativeAltitudeUpdates()
        value = nil
    }
}
