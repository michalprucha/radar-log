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
struct NavCam {
    var coord: CLLocationCoordinate2D
    var course: Double       // -1 neznámý
    var speed: Double        // km/h
    var turnM: Double        // -1 bez odbočky
    var top: CGFloat         // zakryto pokynem
    var bottom: CGFloat      // zakryto panelem
}

struct TripMap: UIViewRepresentable {
    var trail: [CLLocationCoordinate2D]
    var trailN: Int
    var cars: [CLLocationCoordinate2D] = []
    var recenter: Int
    @Binding var following: Bool
    var navPts: [[Double]] = []
    var navCls: [Int] = []
    var navVersion: Int = 0
    var navDone: [NavManager.Part] = []
    var satellite = false
    /// Kamera navigace; nil = běžné sledování polohy.
    var cam: NavCam? = nil
    var overview = 0
    var home: CLLocationCoordinate2D? = nil
    var homeVersion = 0
    /// Přerušovaná čára z polohy domů (bez internetu); nil = nekreslí se.
    var homeFrom: CLLocationCoordinate2D? = nil
    /// Poloha zkušební jízdy místo skutečné.
    var sim: CLLocationCoordinate2D? = nil

    func makeCoordinator() -> Coord { Coord(self) }

    func makeUIView(context: Context) -> MKMapView {
        let m = MKMapView()
        m.showsUserLocation = true
        m.showsCompass = false
        m.isPitchEnabled = false
        m.delegate = context.coordinator
        m.setUserTrackingMode(cam == nil ? .followWithHeading : .none, animated: false)
        if cam == nil { context.coordinator.showLastPos(m) }
        let pan = UIPanGestureRecognizer(target: context.coordinator, action: #selector(Coord.panned(_:)))
        let pinch = UIPinchGestureRecognizer(target: context.coordinator, action: #selector(Coord.pinched(_:)))
        let dbl = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coord.doubled(_:)))
        dbl.numberOfTapsRequired = 2
        for g in [pan, pinch, dbl] as [UIGestureRecognizer] {
            g.delegate = context.coordinator
            g.cancelsTouchesInView = false
            m.addGestureRecognizer(g)
        }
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
        while c.carPins.count > cars.count {
            // obvykle projelo nejbližší, zbylé značky si mají nechat svoje auta
            var at = c.carPins.count - 1
            if let f = cars.first, c.carPins.count > 1 {
                let p = MKMapPoint(f)
                if p.distance(to: MKMapPoint(c.carPins[1].coordinate)) < p.distance(to: MKMapPoint(c.carPins[0].coordinate)) { at = 0 }
            }
            m.removeAnnotation(c.carPins.remove(at: at))
        }
        for (i, cc) in cars.enumerated() {
            if i < c.carPins.count {
                let pin = c.carPins[i]
                UIView.animate(withDuration: 0.35, delay: 0, options: [.curveLinear, .beginFromCurrentState, .allowUserInteraction]) { pin.coordinate = cc }
            }
            else {
                let a = MKPointAnnotation()
                a.coordinate = cc
                m.addAnnotation(a)
                c.carPins.append(a)
            }
        }
        if c.navV != navVersion {
            c.navV = navVersion
            m.removeOverlays(c.navLines)
            m.removeAnnotations(c.navMarks)
            let origin = navDone.first?.pts.first
            c.navLines = navDone.flatMap { RouteDraw.lines($0.pts, $0.cls, origin: origin) }
                + RouteDraw.lines(navPts, navCls, origin: origin)
            c.navMarks = RouteDraw.markers(navPts, origin: origin)
            m.addOverlays(c.navLines)
            m.addAnnotations(c.navMarks)
        }
        if c.homeV != homeVersion {
            c.homeV = homeVersion
            if let a = c.homePin { m.removeAnnotation(a); c.homePin = nil }
            if let h = home { let a = HomeAnn(h); m.addAnnotation(a); c.homePin = a }
        }
        c.guide(m, homeFrom, home)
        if let s = sim {
            if m.showsUserLocation { m.showsUserLocation = false }
            if let a = c.simPin { a.coordinate = s }
            else {
                let a = MKPointAnnotation()
                a.coordinate = s
                a.title = "sim"
                m.addAnnotation(a)
                c.simPin = a
            }
        } else if let a = c.simPin {
            m.removeAnnotation(a)
            c.simPin = nil
            m.showsUserLocation = true
        }
        if c.lastRecenter != recenter {
            c.lastRecenter = recenter
            c.endOverview()
            c.manual = false
            c.navFollow = true
            c.ahead = 0
            c.lastMove = .distantPast
            if cam == nil { c.zoomIn(m) }
        }
        if c.lastOverview != overview {
            c.lastOverview = overview
            c.toggleOverview(m)
        }
        if let n = cam { c.navigate(m, n) }
        else if c.navOn {
            c.navOn = false
            c.endOverview()
            c.zoomIn(m)
        }
    }

    final class Coord: NSObject, MKMapViewDelegate, UIGestureRecognizerDelegate {
        var parent: TripMap
        var drawn = -1
        var line: MKPolyline?
        var carPins: [MKPointAnnotation] = []
        var simPin: MKPointAnnotation?
        var homeV = -1
        var homePin: HomeAnn?
        var homeLine: HomeLine?
        var homeAt: CLLocationCoordinate2D?
        var lastRecenter = 0
        var zoomed = false
        var touched = false
        var lastPin: MKPointAnnotation?

        private var lastSpan: Double {
            let v = UserDefaults.standard.double(forKey: "lastSpan")
            return v > 0 ? min(max(v, 200), 3000) : 350
        }

        /// Šedá tečka na poslední známé poloze, dokud GPS nechytne.
        func showLastPos(_ m: MKMapView) {
            guard let p = UserDefaults.standard.array(forKey: "lastPos") as? [Double], p.count == 2 else { return }
            let a = MKPointAnnotation()
            a.coordinate = CLLocationCoordinate2D(latitude: p[0], longitude: p[1])
            a.title = "last"
            m.addAnnotation(a)
            lastPin = a
            m.setRegion(MKCoordinateRegion(center: a.coordinate, latitudinalMeters: lastSpan, longitudinalMeters: lastSpan), animated: false)
        }

        func mapView(_ mapView: MKMapView, regionDidChangeAnimated animated: Bool) {
            guard zoomed, !navOn, parent.cam == nil else { return }
            // výška výřezu v metrech
            UserDefaults.standard.set(mapView.region.span.latitudeDelta * 111_320, forKey: "lastSpan")
        }
        var navV = -1
        var navLines: [RunLine] = []
        var navMarks: [MKPointAnnotation] = []
        // navigace
        var navOn = false
        var navFollow = true
        var manual = false
        var pinching = false
        var ahead = 0.0
        var spd = -1.0
        var course = 0.0
        var lastMove = Date.distantPast
        var lastCoord: CLLocationCoordinate2D?
        var lastOverview = 0
        var ovTimer: Timer?
        init(_ p: TripMap) { parent = p }

        /// Čára vzdušnou cestou domů. Na začátku ukáže polohu i domov naráz.
        func guide(_ m: MKMapView, _ from: CLLocationCoordinate2D?, _ home: CLLocationCoordinate2D?) {
            guard let f = from, let h = home else {
                if let l = homeLine { m.removeOverlay(l); homeLine = nil; homeAt = nil; zoomIn(m) }
                return
            }
            if let a = homeAt, a.latitude == f.latitude, a.longitude == f.longitude { return }
            homeAt = f
            let first = homeLine == nil
            if let l = homeLine { m.removeOverlay(l) }
            let l = HomeLine(coordinates: [f, h], count: 2)
            m.addOverlay(l)
            homeLine = l
            if first {
                m.setUserTrackingMode(.none, animated: false)
                m.setVisibleMapRect(l.boundingMapRect, edgePadding: UIEdgeInsets(top: 220, left: 50, bottom: 340, right: 80), animated: true)
            }
        }

        func setFollowing(_ f: Bool) {
            DispatchQueue.main.async { [weak self] in
                if self?.parent.following != f { self?.parent.following = f }
            }
        }

        func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith o: UIGestureRecognizer) -> Bool { true }

        @objc func panned(_ g: UIPanGestureRecognizer) {
            if g.state == .began { touched = true }
            guard navOn, g.state == .began, g.numberOfTouches < 2 else { return }
            endOverview()
            navFollow = false
            setFollowing(false)
        }

        @objc func pinched(_ g: UIPinchGestureRecognizer) {
            guard navOn else { return }
            if g.state == .began { pinching = true; manual = true }
            if g.state == .ended || g.state == .cancelled || g.state == .failed { pinching = false; lastMove = .distantPast }
        }

        @objc func doubled(_ g: UITapGestureRecognizer) { if navOn { manual = true } }

        func endOverview() { ovTimer?.invalidate(); ovTimer = nil }

        /// Celá trasa na 10 s, pak se mapa vrátí k poloze.
        func toggleOverview(_ m: MKMapView) {
            guard navOn, let first = navLines.first else { return }
            if ovTimer != nil { back(); return }
            var r = first.boundingMapRect
            for l in navLines { r = r.union(l.boundingMapRect) }
            navFollow = false
            setFollowing(false)
            m.layer.removeAllAnimations()
            let t = parent.cam?.top ?? 160, b = parent.cam?.bottom ?? 240
            m.setVisibleMapRect(r, edgePadding: UIEdgeInsets(top: t + 20, left: 30, bottom: b + 20, right: 70), animated: true)
            ovTimer = Timer.scheduledTimer(withTimeInterval: 10, repeats: false) { [weak self] _ in self?.back() }
        }

        private func back() {
            endOverview()
            navFollow = true
            manual = false
            ahead = 0
            lastMove = .distantPast
            setFollowing(true)
        }

        private func want(_ n: NavCam) -> Double {
            let v = spd
            var a = v <= 15 ? 200 : (v <= 25 ? 200 + (v - 15) * 10 : (v <= 35 ? 300 + (v - 25) * 15 : 450))
            if n.turnM >= 0 { a = max(100, min(a, n.turnM + 60)) }
            return a
        }

        /// Kamera po směru jízdy, poloha dole, výhled podle rychlosti a odbočky.
        func navigate(_ m: MKMapView, _ n: NavCam) {
            if !navOn {
                navOn = true
                navFollow = true
                manual = false
                spd = -1
                ahead = 0
                m.setUserTrackingMode(.none, animated: false)
                setFollowing(true)
            }
            if spd < 0 { spd = max(0, n.speed) }
            guard navFollow, !pinching, m.bounds.height > 100 else { return }
            // stačí jednou za novou polohu
            let same = lastCoord.map { $0.latitude == n.coord.latitude && $0.longitude == n.coord.longitude } ?? false
            let dt = Date().timeIntervalSince(lastMove)
            if dt < 0.5 || (same && dt < 3) { return }
            lastMove = Date()
            lastCoord = n.coord
            spd += (max(0, n.speed) - spd) * 0.35
            if n.course >= 0 { course = n.course }
            let H = m.bounds.height
            let usable = max(150, H - n.top - n.bottom)
            let markY = n.top + usable * 0.8
            let px = Double(markY - n.top)
            // kolik metrů je teď jeden bod a jak to souvisí s výškou kamery
            let x = m.bounds.midX
            let p1 = m.convert(CGPoint(x: x, y: H / 2 - 100), toCoordinateFrom: m)
            let p2 = m.convert(CGPoint(x: x, y: H / 2 + 100), toCoordinateFrom: m)
            let mpp = CLLocation(latitude: p1.latitude, longitude: p1.longitude).distance(from: CLLocation(latitude: p2.latitude, longitude: p2.longitude)) / 200
            guard mpp > 0.01, mpp < 100_000 else { return }
            let ratio = m.camera.centerCoordinateDistance / mpp
            var target = mpp
            if !manual {
                let w = want(n)
                if ahead == 0 || abs(w - ahead) / ahead > 0.12 { ahead = w }
                target = ahead / px
            }
            let shift = Double(markY - H / 2) * target
            let br = course * .pi / 180
            let c = CLLocationCoordinate2D(latitude: n.coord.latitude + shift * cos(br) / 111_320,
                                           longitude: n.coord.longitude + shift * sin(br) / (111_320 * cos(n.coord.latitude * .pi / 180)))
            let cm = MKMapCamera(lookingAtCenter: c, fromDistance: target * ratio, pitch: 0, heading: course)
            // první najetí z velké dálky bez animace
            if mpp / target > 8 || target / mpp > 8 { m.camera = cm; return }
            UIView.animate(withDuration: 1.0, delay: 0, options: [.curveLinear, .allowUserInteraction, .beginFromCurrentState]) { m.camera = cm }
        }

        /// Přiblíží mapu na úroveň ulice (~350 m) a znovu zapne sledování polohy.
        func zoomIn(_ m: MKMapView) {
            if let loc = m.userLocation.location, loc.horizontalAccuracy >= 0 {
                let d = lastPin == nil ? 350 : lastSpan
                m.setRegion(MKCoordinateRegion(center: loc.coordinate, latitudinalMeters: d, longitudinalMeters: d), animated: false)
                zoomed = true
            }
            m.setUserTrackingMode(.followWithHeading, animated: true)
        }

        func mapView(_ mapView: MKMapView, didUpdate userLocation: MKUserLocation) {
            guard let l = userLocation.location, l.horizontalAccuracy >= 0 else { return }
            if !navOn, parent.cam == nil, !zoomed {
                // kdo si mapu mezitím posunul, tomu už neskočí
                if touched && lastPin != nil { zoomed = true } else { zoomIn(mapView) }
            }
            if let a = lastPin { mapView.removeAnnotation(a); lastPin = nil }
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            if let r = RouteDraw.renderer(overlay) { return r }
            if let r = HomeLine.renderer(overlay) { return r }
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
            if annotation.title == "last" || annotation.title == "sim" {
                let v = MKAnnotationView(annotation: annotation, reuseIdentifier: nil)
                v.frame = CGRect(x: 0, y: 0, width: 20, height: 20)
                v.backgroundColor = annotation.title == "sim" ? .systemBlue : .systemGray
                v.layer.cornerRadius = 10
                v.layer.borderWidth = 3
                v.layer.borderColor = UIColor.white.cgColor
                return v
            }
            if annotation is HomeAnn { return HomeAnn.view(annotation) }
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
            if navOn || parent.cam != nil { return }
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
