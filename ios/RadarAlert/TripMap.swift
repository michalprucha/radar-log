import SwiftUI
import MapKit

/// Vyhlazení stopy jen pro zobrazení (uložené body zůstávají surové).
func smoothTrail(_ p: [CLLocationCoordinate2D], _ iterations: Int = 2) -> [CLLocationCoordinate2D] {
    var pts = p
    for _ in 0..<iterations {
        if pts.count < 3 { return pts }
        var q = [pts[0]]
        for i in 0..<(pts.count - 1) {
            let a = pts[i], b = pts[i + 1]
            q.append(CLLocationCoordinate2D(latitude: 0.75 * a.latitude + 0.25 * b.latitude, longitude: 0.75 * a.longitude + 0.25 * b.longitude))
            q.append(CLLocationCoordinate2D(latitude: 0.25 * a.latitude + 0.75 * b.latitude, longitude: 0.25 * a.longitude + 0.75 * b.longitude))
        }
        q.append(pts[pts.count - 1])
        pts = q
    }
    return pts
}

/// Mapa s polohou, stopou právě běžící jízdy a značkou auta za tebou.
struct TripMap: UIViewRepresentable {
    var trail: [CLLocationCoordinate2D]
    var trailN: Int
    var car: CLLocationCoordinate2D?
    var recenter: Int
    @Binding var following: Bool
    var navPts: [[Double]] = []
    var navCls: [Int] = []
    var navVersion: Int = 0
    var satellite = false

    func makeCoordinator() -> Coord { Coord(self) }

    func makeUIView(context: Context) -> MKMapView {
        let m = MKMapView()
        m.showsUserLocation = true
        m.showsCompass = false
        m.isPitchEnabled = false
        m.delegate = context.coordinator
        m.setUserTrackingMode(.followWithHeading, animated: false)
        return m
    }

    func updateUIView(_ m: MKMapView, context: Context) {
        let c = context.coordinator
        c.parent = self
        let mt: MKMapType = satellite ? .hybrid : .standard
        if m.mapType != mt { m.mapType = mt }
        if c.drawn != trail.count {
            if let o = c.line { m.removeOverlay(o); c.line = nil }
            if trail.count >= 2 {
                let sm = smoothTrail(trail)
                let l = MKPolyline(coordinates: sm, count: sm.count)
                m.addOverlay(l)
                c.line = l
            }
            c.drawn = trail.count
        }
        if let cc = car {
            if let a = c.carPin { a.coordinate = cc }
            else {
                let a = MKPointAnnotation()
                a.coordinate = cc
                m.addAnnotation(a)
                c.carPin = a
            }
        } else if let a = c.carPin {
            m.removeAnnotation(a)
            c.carPin = nil
        }
        if c.navV != navVersion {
            c.navV = navVersion
            m.removeOverlays(c.navLines)
            m.removeAnnotations(c.navMarks)
            c.navLines = RouteDraw.lines(navPts, navCls)
            c.navMarks = RouteDraw.markers(navPts)
            m.addOverlays(c.navLines)
            m.addAnnotations(c.navMarks)
        }
        if c.lastRecenter != recenter {
            c.lastRecenter = recenter
            c.zoomIn(m)
        }
    }

    final class Coord: NSObject, MKMapViewDelegate {
        var parent: TripMap
        var drawn = -1
        var line: MKPolyline?
        var carPin: MKPointAnnotation?
        var lastRecenter = 0
        var zoomed = false
        var navV = -1
        var navLines: [RunLine] = []
        var navMarks: [MKPointAnnotation] = []
        init(_ p: TripMap) { parent = p }

        /// Přiblíží mapu na úroveň ulice (~350 m) a znovu zapne sledování polohy.
        func zoomIn(_ m: MKMapView) {
            if let loc = m.userLocation.location, loc.horizontalAccuracy >= 0 {
                m.setRegion(MKCoordinateRegion(center: loc.coordinate, latitudinalMeters: 350, longitudinalMeters: 350), animated: false)
                zoomed = true
            }
            m.setUserTrackingMode(.followWithHeading, animated: true)
        }

        func mapView(_ mapView: MKMapView, didUpdate userLocation: MKUserLocation) {
            if !zoomed, let l = userLocation.location, l.horizontalAccuracy >= 0 { zoomIn(mapView) }
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            if let r = RouteDraw.renderer(overlay) { return r }
            if let l = overlay as? MKPolyline {
                let r = MKPolylineRenderer(polyline: l)
                r.strokeColor = UIColor(red: 61 / 255, green: 220 / 255, blue: 151 / 255, alpha: 0.92)
                r.lineWidth = 5
                r.lineCap = .round
                r.lineJoin = .round
                return r
            }
            return MKOverlayRenderer(overlay: overlay)
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            if annotation is MKUserLocation { return nil }
            if annotation.title == "start" || annotation.title == "cil" { return RouteDraw.markerView(annotation) }
            let v = MKAnnotationView(annotation: annotation, reuseIdentifier: nil)
            v.frame = CGRect(x: 0, y: 0, width: 22, height: 22)
            v.backgroundColor = UIColor(red: 1, green: 0.30, blue: 0.30, alpha: 1)
            v.layer.cornerRadius = 11
            v.layer.borderWidth = 3
            v.layer.borderColor = UIColor(red: 14 / 255, green: 20 / 255, blue: 32 / 255, alpha: 1).cgColor
            v.canShowCallout = false
            return v
        }

        func mapView(_ mapView: MKMapView, didChange mode: MKUserTrackingMode, animated: Bool) {
            let f = mode != .none
            DispatchQueue.main.async { [weak self] in
                if self?.parent.following != f { self?.parent.following = f }
            }
        }
    }
}

/// Uložená trasa jízdy (celá se vejde na obrazovku).
struct RouteMap: UIViewRepresentable {
    var points: [CLLocationCoordinate2D]

    func makeCoordinator() -> Coord { Coord() }

    func makeUIView(context: Context) -> MKMapView {
        let m = MKMapView()
        m.delegate = context.coordinator
        m.showsCompass = true
        guard points.count >= 2 else { return m }
        let sm = smoothTrail(points)
        let l = MKPolyline(coordinates: sm, count: sm.count)
        m.addOverlay(l)
        let s = MKPointAnnotation(); s.coordinate = points[0]; s.title = "start"
        let e = MKPointAnnotation(); e.coordinate = points[points.count - 1]; e.title = "cil"
        m.addAnnotations([s, e])
        m.setVisibleMapRect(l.boundingMapRect, edgePadding: UIEdgeInsets(top: 30, left: 30, bottom: 30, right: 30), animated: false)
        return m
    }

    func updateUIView(_ m: MKMapView, context: Context) {}

    final class Coord: NSObject, MKMapViewDelegate {
        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            if let l = overlay as? MKPolyline {
                let r = MKPolylineRenderer(polyline: l)
                r.strokeColor = UIColor(red: 61 / 255, green: 220 / 255, blue: 151 / 255, alpha: 0.95)
                r.lineWidth = 5
                r.lineCap = .round
                r.lineJoin = .round
                return r
            }
            return MKOverlayRenderer(overlay: overlay)
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            let v = MKAnnotationView(annotation: annotation, reuseIdentifier: nil)
            v.frame = CGRect(x: 0, y: 0, width: 18, height: 18)
            v.backgroundColor = annotation.title == "start"
                ? UIColor(red: 61 / 255, green: 220 / 255, blue: 151 / 255, alpha: 1)
                : UIColor(red: 1, green: 159 / 255, blue: 67 / 255, alpha: 1)
            v.layer.cornerRadius = 9
            v.layer.borderWidth = 3
            v.layer.borderColor = UIColor(red: 14 / 255, green: 20 / 255, blue: 32 / 255, alpha: 1).cgColor
            return v
        }
    }
}
