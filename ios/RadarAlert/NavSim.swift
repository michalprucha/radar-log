import Foundation
import CoreLocation

/// Zkušební jízda po naplánované trase: místo GPS posílá vymyšlené polohy.
final class NavSim: ObservableObject {
    static let shared = NavSim()
    @Published private(set) var on = false
    @Published private(set) var away = false
    @Published var kmh = 25.0

    private weak var trip: TripManager?
    private weak var nav: NavManager?
    private var timer: Timer?
    private var pos: [Double] = []
    private var idx = 0
    private var course = 0.0
    private var version = -1

    func start(_ r: BResult, name: String, profile: String, fallback: String?, trip t: TripManager, nav n: NavManager) {
        guard r.pts.count >= 2 else { return }
        timer?.invalidate()
        trip = t
        nav = n
        t.simulating = true
        n.start(r, name: name, profile: profile, fallback: fallback, sim: true)
        on = true
        away = false
        pos = [r.pts[0][0], r.pts[0][1]]
        idx = 0
        version = n.version
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.tick(1) }
        tick(0)
    }

    func stop() {
        guard on else { return }
        timer?.invalidate()
        timer = nil
        on = false
        away = false
        trip?.simulating = false
        if let n = nav, n.sim { n.stop() }
    }

    func leave() {
        if away { back(from: idx) } else {
            course = (course + 90).truncatingRemainder(dividingBy: 360)
            away = true
        }
    }

    /// Zpět na trasu: nejbližší bod v jejím okolí; po přepočtu začíná nová trasa poblíž.
    private func back(from: Int) {
        guard let p = nav?.pts, p.count >= 2 else { return }
        var best = min(from, p.count - 1), bd = Double.greatestFiniteMagnitude, run = 0.0
        var i = best
        while i < p.count && run < 1500 {
            let d = BRouter.distM(pos, p[i])
            if d < bd { bd = d; best = i }
            if i + 1 < p.count { run += BRouter.distM(p[i], p[i + 1]) }
            i += 1
        }
        idx = best
        pos = [p[best][0], p[best][1]]
        away = false
    }

    private func bearing(_ a: [Double], _ b: [Double]) -> Double {
        let y = (b[1] - a[1]) * cos(a[0] * .pi / 180), x = b[0] - a[0]
        return (atan2(y, x) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
    }

    private func tick(_ dt: Double) {
        guard let t = trip, let n = nav, n.active, n.sim, t.simulating else { stop(); return }
        if version != n.version {
            version = n.version
            back(from: 0)
        }
        var step = kmh / 3.6 * dt
        var v = kmh
        if away {
            let r = course * .pi / 180
            pos = [pos[0] + step * cos(r) / 111_320, pos[1] + step * sin(r) / (111_320 * cos(pos[0] * .pi / 180))]
        } else {
            let p = n.pts
            while step > 0 && idx < p.count - 1 {
                let next = [p[idx + 1][0], p[idx + 1][1]]
                let d = BRouter.distM(pos, next)
                if d > 0.5 { course = bearing(pos, next) }
                if d <= step {
                    pos = next
                    idx += 1
                    step -= d
                } else {
                    let f = step / d
                    pos = [pos[0] + (next[0] - pos[0]) * f, pos[1] + (next[1] - pos[1]) * f]
                    step = 0
                }
            }
            if idx >= p.count - 1 { v = 0 }
        }
        t.simFix(CLLocationCoordinate2D(latitude: pos[0], longitude: pos[1]), course: course, kmh: v)
    }
}
