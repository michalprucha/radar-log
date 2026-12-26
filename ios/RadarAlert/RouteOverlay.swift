import SwiftUI
import MapKit

/// Úsek trasy pro vykreslení: kind 0..3 = povrch, -1 = tmavý lem, -2 = růžový lem cesty zpět.
final class RunLine: MKPolyline {
    var kind = 0
}

enum RouteDraw {
    static let pink = UIColor(red: 1, green: 92 / 255, blue: 168 / 255, alpha: 1)
    static let dark = UIColor(red: 14 / 255, green: 20 / 255, blue: 32 / 255, alpha: 0.85)

    static func coords(_ pts: [[Double]]) -> [CLLocationCoordinate2D] {
        pts.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) }
    }

    /// Index bodu obratu u okruhu (nejvzdálenější od startu), jinak nil.
    static func turnIndex(_ pts: [[Double]], origin: [Double]? = nil) -> Int? {
        guard pts.count > 1 else { return nil }
        let o = origin ?? pts[0]
        guard BRouter.distM(o, pts[pts.count - 1]) < 150 else { return nil }
        var md = 0.0, ei = pts.count - 1
        for (k, p) in pts.enumerated() {
            let d = BRouter.distM(o, p)
            if d > md { md = d; ei = k }
        }
        return ei
    }

    /// Všechny čáry trasy ve správném pořadí kreslení (lem, růžová, povrchy).
    static func lines(_ pts: [[Double]], _ cls: [Int], origin: [Double]? = nil) -> [RunLine] {
        guard pts.count >= 2 else { return [] }
        var out: [RunLine] = []
        var all = coords(pts)
        let cas = RunLine(coordinates: &all, count: all.count)
        cas.kind = -1
        out.append(cas)
        if let ei = turnIndex(pts, origin: origin) {
            var back = Array(all[ei...])
            if back.count >= 2 {
                let b = RunLine(coordinates: &back, count: back.count)
                b.kind = -2
                out.append(b)
            }
        }
        var r = BResult(pts: pts, lengthM: 0, ascentM: 0, timeS: 0, surface: [0, 0, 0, 0], profile: "", fellBack: false, overlap: -1, cls: cls)
        if r.cls.count != pts.count { r.cls = [Int](repeating: 3, count: pts.count) }
        for (c, var cs) in BRouter.runs(r) {
            let l = RunLine(coordinates: &cs, count: cs.count)
            l.kind = c
            out.append(l)
        }
        return out
    }

    static func renderer(_ o: MKOverlay) -> MKOverlayRenderer? {
        guard let l = o as? RunLine else { return nil }
        let r = MKPolylineRenderer(polyline: l)
        r.lineCap = .round
        r.lineJoin = .round
        switch l.kind {
        case -1: r.strokeColor = dark; r.lineWidth = 11
        case -2: r.strokeColor = pink; r.lineWidth = 12
        default: r.strokeColor = BRouter.colors[max(0, min(3, l.kind))]; r.lineWidth = 6
        }
        return r
    }

    /// Start (zelený) a cíl / bod obratu (oranžový).
    static func markers(_ pts: [[Double]], origin: [Double]? = nil) -> [MKPointAnnotation] {
        guard pts.count >= 2 else { return [] }
        let s = MKPointAnnotation()
        let o = origin ?? pts[0]
        s.coordinate = CLLocationCoordinate2D(latitude: o[0], longitude: o[1])
        s.title = "start"
        let ei = turnIndex(pts, origin: origin) ?? (pts.count - 1)
        let e = MKPointAnnotation()
        e.coordinate = CLLocationCoordinate2D(latitude: pts[ei][0], longitude: pts[ei][1])
        e.title = "cil"
        return [s, e]
    }

    static func markerView(_ a: MKAnnotation) -> MKAnnotationView {
        let v = MKAnnotationView(annotation: a, reuseIdentifier: nil)
        v.frame = CGRect(x: 0, y: 0, width: 20, height: 20)
        v.backgroundColor = a.title == "start"
            ? UIColor(red: 61 / 255, green: 220 / 255, blue: 151 / 255, alpha: 1)
            : UIColor(red: 1, green: 159 / 255, blue: 67 / 255, alpha: 1)
        v.layer.cornerRadius = 10
        v.layer.borderWidth = 3
        v.layer.borderColor = UIColor(red: 14 / 255, green: 20 / 255, blue: 32 / 255, alpha: 1).cgColor
        v.canShowCallout = false
        return v
    }
}
