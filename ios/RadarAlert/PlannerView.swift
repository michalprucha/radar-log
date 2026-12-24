import SwiftUI
import MapKit

enum TH {
    static let bg = Color(red: 14 / 255, green: 20 / 255, blue: 32 / 255)
    static let panel = Color(red: 23 / 255, green: 32 / 255, blue: 51 / 255)
    static let text = Color(red: 238 / 255, green: 242 / 255, blue: 248 / 255)
    static let muted = Color(red: 154 / 255, green: 167 / 255, blue: 189 / 255)
    static let green = Color(red: 61 / 255, green: 220 / 255, blue: 151 / 255)
    static let border = Color(red: 51 / 255, green: 66 / 255, blue: 95 / 255)
    static let warn = Color(red: 255 / 255, green: 143 / 255, blue: 126 / 255)
    static let orange = Color(red: 255 / 255, green: 159 / 255, blue: 67 / 255)
}

struct SearchHit: Identifiable {
    let id = UUID()
    var title: String
    var sub: String
    var coord: CLLocationCoordinate2D
}

final class PlannerModel: ObservableObject {
    static let profs: [(String, String?)] = [("gravel", "trekking"), ("fastbike", nil), ("trekking", nil),
                                             ("fastbike-lowtraffic", "trekking"), ("fastbike-verylowtraffic", "trekking"), ("safety", "trekking")]
    static let names = ["Gravel", "Silnice", "Trek", "Klidné", "Velmi klidné", "Bezpečné"]
    static let hint = "Klepni do mapy: start, cíl, další klepnutí přidá průjezdní bod. Body jde přetáhnout, průjezdní bod smažeš klepnutím. Okruh vede zpět do startu jinou cestou, kde to jde."

    @Published var pins: [CLLocationCoordinate2D] = []
    @Published var pinsVersion = 0
    @Published var prof = 0
    @Published var loop = false
    @Published var rev = false
    @Published var result: BResult? = nil
    @Published var routeVersion = 0
    @Published var status = PlannerModel.hint
    @Published var query = ""
    @Published var hits: [SearchHit] = []
    @Published var searching = false
    var fit = true
    var destName = ""
    var edit: Plan?
    private var seq = 0

    init(edit: Plan?) {
        self.edit = edit
        if let e = edit {
            if let i = PlannerModel.profs.firstIndex(where: { $0.0 == e.profile }) { prof = i }
            if let (w, lp) = Plans.waypoints(e) {
                pins = w.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) }
                loop = lp
                pinsVersion += 1
                compute()
            }
        }
    }

    var base: [[Double]] { pins.map { [$0.latitude, $0.longitude] } }

    func startAt(_ c: CLLocationCoordinate2D?) {
        if edit == nil, pins.isEmpty, let c = c { pins = [c]; pinsVersion += 1 }
    }

    private func d(_ a: CLLocationCoordinate2D, _ b: CLLocationCoordinate2D) -> Double {
        CLLocation(latitude: a.latitude, longitude: a.longitude).distance(from: CLLocation(latitude: b.latitude, longitude: b.longitude))
    }

    func tap(_ c: CLLocationCoordinate2D) {
        fit = true
        destName = ""
        if pins.count < 2 { pins.append(c) }
        else {
            var best = 1
            var bc = Double.greatestFiniteMagnitude
            for k in 1..<pins.count {
                let a = pins[k - 1], b = pins[k]
                let cost = d(a, c) + d(c, b) - d(a, b)
                if cost < bc { bc = cost; best = k }
            }
            pins.insert(c, at: best)
        }
        pinsVersion += 1
        compute()
    }

    func move(_ i: Int, _ c: CLLocationCoordinate2D) {
        guard i >= 0 && i < pins.count else { return }
        pins[i] = c
        fit = false
        destName = ""
        compute()
    }

    func remove(_ i: Int) {
        guard i > 0 && i < pins.count - 1 else { return }
        pins.remove(at: i)
        pinsVersion += 1
        fit = false
        compute()
    }

    func clear() {
        seq += 1
        pins = []
        pinsVersion += 1
        result = nil
        routeVersion += 1
        status = PlannerModel.hint
        fit = true
    }

    func setDestination(_ c: CLLocationCoordinate2D, _ name: String) {
        if pins.count >= 2 { pins[pins.count - 1] = c } else { pins.append(c) }
        destName = name
        fit = true
        pinsVersion += 1
        compute()
    }

    func reverse() {
        if loop { rev.toggle(); compute() }
        else if pins.count >= 2 {
            pins.reverse()
            pinsVersion += 1
            fit = false
            compute()
        }
    }

    func setLoop(_ v: Bool) {
        loop = v
        if !v { rev = false }
        compute()
    }

    func setProf(_ i: Int) { prof = i; compute() }

    func compute() {
        guard pins.count >= 2 else { return }
        seq += 1
        let my = seq
        status = "Počítám trasu…"
        let b = base
        let p = PlannerModel.profs[prof]
        let lp = loop, rv = rev
        Task {
            do {
                let r0: BResult
                if lp { r0 = try await BRouter.loop(b, profile: p.0, fallback: p.1) }
                else { r0 = try await BRouter.route(b, profile: p.0, fallback: p.1) }
                let r = (lp && rv) ? BRouter.reversed(r0) : r0
                await MainActor.run {
                    if my != self.seq { return }
                    self.result = r
                    self.routeVersion += 1
                    var s = r.fellBack ? "Profil \(PlannerModel.names[self.prof]) na serveru není, použit Trek." : "Profil: \(PlannerModel.names[self.prof])"
                    if lp {
                        s += " · okruh"
                        if r.overlap >= 0 { s += ", zpět se shoduje z \(Int((r.overlap * 100).rounded())) %" }
                    }
                    self.status = s
                }
            } catch {
                await MainActor.run {
                    if my != self.seq { return }
                    self.result = nil
                    self.routeVersion += 1
                    self.status = "Trasu se nepodařilo spočítat: \(error.localizedDescription)"
                }
            }
        }
    }

    func search(near: CLLocationCoordinate2D?) {
        let q = query.trimmingCharacters(in: .whitespaces)
        if q.isEmpty { return }
        searching = true
        let rq = MKLocalSearch.Request()
        rq.naturalLanguageQuery = q
        if let c = near { rq.region = MKCoordinateRegion(center: c, latitudinalMeters: 120_000, longitudinalMeters: 120_000) }
        MKLocalSearch(request: rq).start { resp, err in
            DispatchQueue.main.async {
                self.searching = false
                let items = resp?.mapItems ?? []
                self.hits = items.prefix(6).map {
                    SearchHit(title: $0.name ?? "Místo", sub: [$0.placemark.thoroughfare, $0.placemark.locality].compactMap { $0 }.joined(separator: ", "), coord: $0.placemark.coordinate)
                }
                if items.isEmpty { self.status = err == nil ? "Nic jsem nenašel." : "Hledání se nepovedlo." }
            }
        }
    }
}

final class PinAnn: MKPointAnnotation {
    var index = 0
    var total = 0
}

struct PlanMap: UIViewRepresentable {
    @ObservedObject var m: PlannerModel

    func makeCoordinator() -> Coord { Coord(m) }

    func makeUIView(context: Context) -> MKMapView {
        let v = MKMapView()
        v.overrideUserInterfaceStyle = .dark
        v.showsUserLocation = true
        v.showsCompass = false
        v.isPitchEnabled = false
        v.delegate = context.coordinator
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coord.tapped(_:)))
        tap.delegate = context.coordinator
        for g in v.gestureRecognizers ?? [] {
            if let t = g as? UITapGestureRecognizer, t.numberOfTapsRequired == 2 { tap.require(toFail: t) }
        }
        v.addGestureRecognizer(tap)
        context.coordinator.map = v
        if let f = m.pins.first {
            v.setRegion(MKCoordinateRegion(center: f, latitudinalMeters: 6000, longitudinalMeters: 6000), animated: false)
        }
        return v
    }

    func updateUIView(_ v: MKMapView, context: Context) {
        let c = context.coordinator
        c.m = m
        if c.pinsV != m.pinsVersion {
            c.pinsV = m.pinsVersion
            v.removeAnnotations(c.pinAnns)
            c.pinAnns = []
            for (i, p) in m.pins.enumerated() {
                let a = PinAnn()
                a.coordinate = p
                a.index = i
                a.total = m.pins.count
                c.pinAnns.append(a)
            }
            v.addAnnotations(c.pinAnns)
            if m.pins.count == 1 && c.firstZoom == false {
                c.firstZoom = true
                v.setRegion(MKCoordinateRegion(center: m.pins[0], latitudinalMeters: 6000, longitudinalMeters: 6000), animated: false)
            }
        }
        if c.routeV != m.routeVersion {
            c.routeV = m.routeVersion
            v.removeOverlays(c.lines)
            c.lines = []
            if let r = m.result {
                c.lines = RouteDraw.lines(r.pts, r.cls)
                v.addOverlays(c.lines)
                if m.fit, let first = c.lines.first {
                    m.fit = false
                    v.setVisibleMapRect(first.boundingMapRect, edgePadding: UIEdgeInsets(top: 170, left: 40, bottom: 380, right: 40), animated: true)
                }
            }
        }
    }

    final class Coord: NSObject, MKMapViewDelegate, UIGestureRecognizerDelegate {
        var m: PlannerModel
        weak var map: MKMapView?
        var pinsV = -1
        var routeV = -1
        var pinAnns: [PinAnn] = []
        var lines: [RunLine] = []
        var firstZoom = false
        init(_ m: PlannerModel) { self.m = m }

        func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive t: UITouch) -> Bool {
            var v: UIView? = t.view
            while let x = v { if x is MKAnnotationView { return false }; v = x.superview }
            return true
        }

        @objc func tapped(_ g: UITapGestureRecognizer) {
            guard let v = map else { return }
            let p = g.location(in: v)
            m.tap(v.convert(p, toCoordinateFrom: v))
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            RouteDraw.renderer(overlay) ?? MKOverlayRenderer(overlay: overlay)
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            guard let a = annotation as? PinAnn else { return nil }
            let last = a.index == a.total - 1 && a.total > 1
            let size: CGFloat = (a.index == 0 || last) ? 28 : 22
            let v = MKAnnotationView(annotation: a, reuseIdentifier: nil)
            v.frame = CGRect(x: 0, y: 0, width: size, height: size)
            v.backgroundColor = a.index == 0 ? UIColor(red: 61 / 255, green: 220 / 255, blue: 151 / 255, alpha: 1)
                : (last ? UIColor(red: 1, green: 159 / 255, blue: 67 / 255, alpha: 1) : UIColor(red: 77 / 255, green: 163 / 255, blue: 1, alpha: 1))
            v.layer.cornerRadius = size / 2
            v.layer.borderWidth = 4
            v.layer.borderColor = UIColor(red: 14 / 255, green: 20 / 255, blue: 32 / 255, alpha: 1).cgColor
            v.isDraggable = true
            v.canShowCallout = false
            return v
        }

        func mapView(_ mapView: MKMapView, annotationView view: MKAnnotationView, didChange newState: MKAnnotationView.DragState, fromOldState oldState: MKAnnotationView.DragState) {
            guard let a = view.annotation as? PinAnn else { return }
            if newState == .ending || newState == .canceling {
                view.dragState = .none
                if newState == .ending { m.move(a.index, a.coordinate) }
            }
        }

        func mapView(_ mapView: MKMapView, didSelect view: MKAnnotationView) {
            guard let a = view.annotation as? PinAnn else { return }
            mapView.deselectAnnotation(a, animated: false)
            if a.index > 0 && a.index < a.total - 1 { m.remove(a.index) }
        }
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [url], applicationActivities: nil) }
    func updateUIViewController(_ c: UIActivityViewController, context: Context) {}
}

func gpxFileURL(_ name: String, _ pts: [[Double]]) -> URL? {
    let safe = name.map { $0.isLetter || $0.isNumber || $0 == "_" || $0 == "-" ? String($0) : "_" }.joined()
    let u = FileManager.default.temporaryDirectory.appendingPathComponent("\(safe).gpx")
    do { try BRouter.gpx(name, pts).write(to: u, atomically: true, encoding: .utf8); return u } catch { return nil }
}

struct PlannerView: View {
    @StateObject private var m: PlannerModel
    @EnvironmentObject var trip: TripManager
    var onClose: () -> Void
    var onGo: (BResult, String, String, String?) -> Void   // trasa, název, profil, záložní profil
    @State private var shareURL: URL? = nil
    @State private var toast: String? = nil

    init(edit: Plan?, onClose: @escaping () -> Void, onGo: @escaping (BResult, String, String, String?) -> Void) {
        _m = StateObject(wrappedValue: PlannerModel(edit: edit))
        self.onClose = onClose
        self.onGo = onGo
    }

    private func pill(_ t: String, _ on: Bool, _ fn: @escaping () -> Void) -> some View {
        Button(action: fn) {
            Text(t).font(.system(size: 14, weight: .bold))
                .foregroundColor(on ? TH.green : TH.muted)
                .padding(.horizontal, 16).padding(.vertical, 8)
                .background(Capsule().fill(on ? Color(red: 19 / 255, green: 38 / 255, blue: 31 / 255) : TH.bg))
                .overlay(Capsule().stroke(on ? Color(red: 30 / 255, green: 90 / 255, blue: 67 / 255) : TH.border, lineWidth: 1))
        }
    }

    private func top(_ t: String, _ c: Color, _ fn: @escaping () -> Void) -> some View {
        Button(action: fn) {
            Text(t).font(.system(size: 14, weight: .bold)).foregroundColor(c)
                .padding(.horizontal, 16).padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 14).fill(TH.bg.opacity(0.92)))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(TH.border, lineWidth: 1))
        }
    }

    private var statsText: String {
        guard let r = m.result else { return "" }
        let min = Int((r.timeS / 60).rounded())
        return String(format: "%.1f km · ↑ %d m · %d:%02d", r.lengthM / 1000, Int(r.ascentM.rounded()), min / 60, min % 60).replacingOccurrences(of: ".", with: ",")
    }

    private var legend: Text {
        guard let r = m.result else { return Text("") }
        let tot = max(1, r.surface.reduce(0, +))
        var t = Text("")
        var first = true
        for i in 0..<4 {
            let f = r.surface[i] / tot
            if f >= 0.01 {
                if !first { t = t + Text("   ") }
                first = false
                t = t + Text("● ").foregroundColor(Color(BRouter.colors[i])) + Text("\(BRouter.names[i]) \(Int((f * 100).rounded())) %")
            }
        }
        if m.loop && r.overlap >= 0 {
            if !first { t = t + Text("   ") }
            t = t + Text("● ").foregroundColor(Color(RouteDraw.pink)) + Text("cesta zpět")
        }
        return t
    }

    private var routeName: String {
        guard let r = m.result else { return "" }
        var nm = "\(PlannerModel.names[m.prof]) \(Int((r.lengthM / 1000).rounded())) km" + (m.loop ? " okruh" : "")
        if !m.destName.isEmpty { nm += " → " + m.destName }
        if let e = m.edit { nm = e.name }
        return nm
    }

    var body: some View {
        ZStack {
            PlanMap(m: m).ignoresSafeArea()
            VStack(spacing: 8) {
                HStack {
                    top("Zavřít", TH.text) { onClose() }
                    Spacer()
                    top("Smazat body", TH.muted) { m.clear() }
                }
                HStack(spacing: 8) {
                    TextField("Hledat cíl (místo, město, adresa)", text: $m.query)
                        .padding(.horizontal, 12).frame(height: 40)
                        .background(RoundedRectangle(cornerRadius: 12).fill(TH.bg.opacity(0.92)))
                        .foregroundColor(TH.text)
                        .submitLabel(.search)
                        .onSubmit { m.search(near: trip.coord) }
                    Button { m.search(near: trip.coord) } label: {
                        Text(m.searching ? "…" : "Hledat").font(.system(size: 14, weight: .bold)).foregroundColor(TH.bg)
                            .padding(.horizontal, 16).frame(height: 40)
                            .background(RoundedRectangle(cornerRadius: 14).fill(TH.green))
                    }
                }
                if !m.hits.isEmpty {
                    VStack(spacing: 0) {
                        ForEach(m.hits) { h in
                            Button {
                                m.setDestination(h.coord, h.title)
                                m.hits = []
                                m.query = ""
                                UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(h.title).font(.system(size: 15, weight: .semibold)).foregroundColor(TH.text)
                                    if !h.sub.isEmpty { Text(h.sub).font(.system(size: 12)).foregroundColor(TH.muted) }
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(10)
                            }
                            Divider().background(TH.border)
                        }
                    }
                    .background(RoundedRectangle(cornerRadius: 12).fill(TH.bg.opacity(0.96)))
                }
                Spacer()
            }
            .padding(.horizontal, 12).padding(.top, 8)

            VStack {
                Spacer()
                VStack(alignment: .leading, spacing: 8) {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(0..<PlannerModel.names.count, id: \.self) { i in
                                pill(PlannerModel.names[i], m.prof == i) { m.setProf(i) }
                            }
                            pill("↺ Okruh", m.loop) { m.setLoop(!m.loop) }
                            pill("⇄ Otočit", m.loop && m.rev) { m.reverse() }
                        }
                    }
                    Text(statsText).font(.system(size: 18, weight: .bold)).foregroundColor(TH.text)
                    if let r = m.result {
                        GeometryReader { g in
                            let tot = max(1, r.surface.reduce(0, +))
                            HStack(spacing: 0) {
                                ForEach(0..<4, id: \.self) { i in
                                    Rectangle().fill(Color(BRouter.colors[i])).frame(width: g.size.width * CGFloat(r.surface[i] / tot))
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(TH.bg)
                            .clipShape(RoundedRectangle(cornerRadius: 5))
                        }
                        .frame(height: 10)
                        legend.font(.system(size: 12)).foregroundColor(TH.muted)
                    }
                    Text(m.status).font(.system(size: 13)).foregroundColor(TH.muted).fixedSize(horizontal: false, vertical: true)
                    HStack(spacing: 8) {
                        Button { saveKeep() } label: { btnLabel("Uložit", TH.text, false) }
                        Button { exportGpx() } label: { btnLabel("GPX", TH.text, false) }.frame(width: 80)
                        Button { go() } label: { btnLabel("Jet podle trasy", TH.bg, true) }.frame(maxWidth: .infinity)
                    }
                }
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 20).fill(TH.panel))
                .overlay(RoundedRectangle(cornerRadius: 20).stroke(TH.border, lineWidth: 1))
                .padding(.horizontal, 8).padding(.bottom, 4)
            }
            if let t = toast {
                VStack {
                    Spacer()
                    Text(t).font(.system(size: 14, weight: .semibold)).foregroundColor(.white)
                        .padding(12).background(RoundedRectangle(cornerRadius: 12).fill(Color.black.opacity(0.85)))
                        .padding(.bottom, 260)
                }
                .transition(.opacity)
            }
        }
        .background(TH.bg.ignoresSafeArea())
        .preferredColorScheme(.dark)
        .onAppear { m.startAt(trip.coord) }
        .sheet(item: Binding(get: { shareURL.map { ShareItem(url: $0) } }, set: { if $0 == nil { shareURL = nil } })) { s in
            ShareSheet(url: s.url)
        }
    }

    private func btnLabel(_ t: String, _ c: Color, _ filled: Bool) -> some View {
        Text(t).font(.system(size: 15, weight: .bold)).foregroundColor(c)
            .frame(maxWidth: .infinity).frame(height: 50)
            .background(RoundedRectangle(cornerRadius: 14).fill(filled ? TH.green : Color.clear))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(filled ? Color.clear : TH.border, lineWidth: 1))
    }

    private func show(_ t: String) {
        withAnimation { toast = t }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) { withAnimation { toast = nil } }
    }

    private func saveKeep() {
        guard let r = m.result else { show("Nejdřív naplánuj trasu"); return }
        let p = PlannerModel.profs[m.prof]
        let nm = routeName
        Plans.save(name: nm, pts: r.pts, cls: r.cls, profile: r.profile, fallback: p.1, lengthM: r.lengthM, ascentM: r.ascentM, wp: m.base, loop: m.loop)
        if let e = m.edit { Plans.delete(e); m.edit = nil }
        show("Uloženo do Moje trasy: \(nm)")
    }

    private func exportGpx() {
        guard let r = m.result else { show("Nejdřív naplánuj trasu"); return }
        let nm = "Trasa \(PlannerModel.names[m.prof]) \(Int((r.lengthM / 1000).rounded())) km"
        shareURL = gpxFileURL(nm, r.pts)
    }

    private func go() {
        guard let r = m.result else { show("Nejdřív naplánuj trasu"); return }
        let p = PlannerModel.profs[m.prof]
        onGo(r, "Trasa \(PlannerModel.names[m.prof]) \(Int((r.lengthM / 1000).rounded())) km", r.profile, p.1)
    }
}

struct ShareItem: Identifiable {
    let url: URL
    var id: String { url.absoluteString }
}
