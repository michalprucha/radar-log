import SwiftUI
import MapKit

struct SearchHit: Identifiable {
    let id = UUID()
    var title: String
    var sub: String
    var coord: CLLocationCoordinate2D
}

final class PlannerModel: ObservableObject {
    static let profs: [(String, String?)] = [("gravel", "trekking"), ("fastbike", nil), ("trekking", nil),
                                             ("fastbike-lowtraffic", "trekking"), ("fastbike-verylowtraffic", "trekking"), ("safety", "trekking"), ("mtb", "trekking")]
    static let names = ["Gravel", "Silnice", "Trek", "Klidné", "Velmi klidné", "Bezpečné", "MTB"]
    static let hint = "Klepni do mapy: start, cíl, další klepnutí přidá průjezdní bod. Bod přetáhneš podržením a tažením, průjezdní bod smažeš klepnutím. Okruh vede zpět do startu jinou cestou, kde to jde."

    @Published var pins: [CLLocationCoordinate2D] = []
    @Published var pinsVersion = 0
    @Published var prof = 0
    @Published var loop = false
    @Published var rev = false
    @Published var result: BResult? = nil
    @Published var routeVersion = 0
    @Published var status = PlannerModel.hint
    @Published var busy = false
    @Published var askShape = false
    private var stored = false
    private(set) var ownShape = false
    private var pending: (() -> Void)? = nil
    @Published var query = ""
    @Published var hits: [SearchHit] = []
    @Published var searching = false
    var fit = true
    var destName = ""
    var edit: Plan?
    private(set) var seq = 0

    init(edit: Plan?) {
        self.edit = edit
        if let e = edit {
            if let i = PlannerModel.profs.firstIndex(where: { $0.0 == e.profile }) { prof = i }
            if let (w, lp) = Plans.waypoints(e) {
                pins = w.map { CLLocationCoordinate2D(latitude: $0[0], longitude: $0[1]) }
                loop = lp
                pinsVersion += 1
                let flag = Plans.wpFlag(e)
                rev = flag == "2"
                if var r = Plans.load(e) {
                    // uložená trasa se ukáže tak, jak je, počítá se až po změně
                    if lp { r.overlap = 0 }
                    result = r
                    routeVersion += 1
                    stored = true
                    ownShape = flag == nil
                    status = "Uložená trasa. Přepočítá se, až v ní něco změníš."
                } else {
                    compute()
                }
            }
        }
    }

    var base: [[Double]] { pins.map { [$0.latitude, $0.longitude] } }

    /// Trasa bez průjezdních bodů (GPX, starší) by přepočtem změnila tvar, proto se napřed zeptá.
    private func change(_ f: @escaping () -> Void) {
        guard stored && ownShape else { f(); return }
        pending = f
        pinsVersion += 1   // vrátí přetažený bod na místo
        askShape = true
    }

    func confirmShape(_ yes: Bool) {
        let f = pending
        pending = nil
        guard yes else { return }
        ownShape = false
        f?()
        pinsVersion += 1
    }

    func startAt(_ c: CLLocationCoordinate2D?) {
        if edit == nil, pins.isEmpty, let c = c { pins = [c]; pinsVersion += 1 }
    }

    private func d(_ a: CLLocationCoordinate2D, _ b: CLLocationCoordinate2D) -> Double {
        CLLocation(latitude: a.latitude, longitude: a.longitude).distance(from: CLLocation(latitude: b.latitude, longitude: b.longitude))
    }

    func tap(_ c: CLLocationCoordinate2D) {
        change { [self] in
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
    }

    func move(_ i: Int, _ c: CLLocationCoordinate2D) {
        guard i >= 0 && i < pins.count else { return }
        change { [self] in
            pins[i] = c
            fit = false
            destName = ""
            compute()
        }
    }

    func remove(_ i: Int) {
        guard i > 0 && i < pins.count - 1 else { return }
        change { [self] in
            pins.remove(at: i)
            pinsVersion += 1
            fit = false
            compute()
        }
    }

    func clear() {
        seq += 1
        busy = false
        stored = false
        ownShape = false
        pins = []
        pinsVersion += 1
        result = nil
        routeVersion += 1
        status = PlannerModel.hint
        fit = true
    }

    func setDestination(_ c: CLLocationCoordinate2D, _ name: String) {
        change { [self] in
            if pins.count >= 2 { pins[pins.count - 1] = c } else { pins.append(c) }
            destName = name
            fit = true
            pinsVersion += 1
            compute()
        }
    }

    func reverse() {
        change { [self] in
            if loop { rev.toggle(); compute() }
            else if pins.count >= 2 {
                pins.reverse()
                pinsVersion += 1
                fit = false
                compute()
            }
        }
    }

    func setLoop(_ v: Bool) {
        change { [self] in
            loop = v
            if !v { rev = false }
            compute()
        }
    }

    func setProf(_ i: Int) {
        if i == prof && stored { return }
        change { [self] in prof = i; compute() }
    }

    func compute() {
        guard pins.count >= 2 else { return }
        stored = false
        seq += 1
        let my = seq
        status = ""
        busy = true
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
                    self.busy = false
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
                    self.busy = false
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
        let hold = UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Coord.dragged(_:)))
        hold.minimumPressDuration = 0.15
        hold.delegate = context.coordinator
        tap.require(toFail: hold)
        v.addGestureRecognizer(hold)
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
                    let fitRoute = { v.setVisibleMapRect(first.boundingMapRect, edgePadding: UIEdgeInsets(top: 170, left: 40, bottom: 380, right: 40), animated: true) }
                    // uložená trasa je hotová hned, mapa ještě nemusí mít velikost
                    if v.bounds.width > 10 { fitRoute() } else { DispatchQueue.main.asyncAfter(deadline: .now() + 0.4, execute: fitRoute) }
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
        private var drag: PinAnn?
        private var dragFrom = CGPoint.zero
        private var dragOff = CGSize.zero
        private var moved = false
        private var keyboard = false
        init(_ m: PlannerModel) {
            self.m = m
            super.init()
            let nc = NotificationCenter.default
            nc.addObserver(self, selector: #selector(keyboardShown), name: UIResponder.keyboardWillShowNotification, object: nil)
            nc.addObserver(self, selector: #selector(keyboardHidden), name: UIResponder.keyboardWillHideNotification, object: nil)
        }
        @objc private func keyboardShown() { keyboard = true }
        @objc private func keyboardHidden() { keyboard = false }

        /// Špendlík pod prstem. Vlastní gesta místo výběru a tažení MapKitu: to mazalo bod hned při dotyku a tažení se nerozjelo.
        private func pin(at p: CGPoint) -> PinAnn? {
            guard let v = map else { return nil }
            let near = pinAnns.map { a -> (PinAnn, CGFloat) in
                let q = v.convert(a.coordinate, toPointTo: v)
                return (a, hypot(q.x - p.x, q.y - p.y))
            }
            return near.filter { $0.1 <= 26 }.min { $0.1 < $1.1 }?.0
        }

        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard g is UILongPressGestureRecognizer else { return true }
            return pin(at: g.location(in: map)) != nil
        }

        private func tapPin(_ a: PinAnn) {
            if a.index > 0 && a.index < a.total - 1 { m.remove(a.index) }
        }

        @objc func tapped(_ g: UITapGestureRecognizer) {
            guard let v = map else { return }
            // s otevřenou klávesnicí klepnutí do mapy jen zavírá
            if keyboard {
                UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                return
            }
            let p = g.location(in: v)
            if let a = pin(at: p) { tapPin(a); return }
            m.tap(v.convert(p, toCoordinateFrom: v))
        }

        @objc func dragged(_ g: UILongPressGestureRecognizer) {
            guard let v = map else { return }
            let p = g.location(in: v)
            switch g.state {
            case .began:
                drag = pin(at: p)
                guard let a = drag else { return }
                dragFrom = p
                moved = false
                let q = v.convert(a.coordinate, toPointTo: v)
                dragOff = CGSize(width: q.x - p.x, height: q.y - p.y)
                v.isScrollEnabled = false
                v.view(for: a)?.transform = CGAffineTransform(scaleX: 1.5, y: 1.5)
            case .changed:
                guard let a = drag else { return }
                if hypot(p.x - dragFrom.x, p.y - dragFrom.y) > 8 { moved = true }
                if moved { a.coordinate = v.convert(CGPoint(x: p.x + dragOff.width, y: p.y + dragOff.height), toCoordinateFrom: v) }
            case .ended, .cancelled, .failed:
                v.isScrollEnabled = true
                guard let a = drag else { return }
                drag = nil
                v.view(for: a)?.transform = .identity
                if moved { m.move(a.index, a.coordinate) }
                else if g.state == .ended { tapPin(a) }
            default:
                break
            }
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
            v.isEnabled = false   // dotyky řeší tapped a dragged
            v.canShowCallout = false
            return v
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
    var onSim: (BResult, String, String, String?) -> Void
    @FocusState private var searchFocused: Bool
    @State private var shareURL: URL? = nil
    @State private var toast: String? = nil
    @State private var naming = false
    @State private var newName = ""
    @State private var saveJob: ((String) -> Bool)? = nil

    init(edit: Plan?, onClose: @escaping () -> Void, onGo: @escaping (BResult, String, String, String?) -> Void,
         onSim: @escaping (BResult, String, String, String?) -> Void) {
        _m = StateObject(wrappedValue: PlannerModel(edit: edit))
        self.onClose = onClose
        self.onGo = onGo
        self.onSim = onSim
    }

    private func pill(_ t: String, _ on: Bool, _ fn: @escaping () -> Void) -> some View {
        Button(action: fn) {
            Text(t).font(.subheadline.weight(.semibold))
                .foregroundColor(on ? .white : .primary)
                .padding(.horizontal, 15).padding(.vertical, 9)
                .background(Capsule().fill(on ? TH.fill : Color(.tertiarySystemFill)))
        }
        .buttonStyle(.plain)
    }

    private var statsText: String {
        guard let r = m.result else { return "" }
        let min = Int((r.timeS / 60).rounded())
        if let e = Eta.plan(r.pts) {
            return String(format: "%.1f km · ↑ %d m · ≈ ", r.lengthM / 1000, Int(r.ascentM.rounded())).replacingOccurrences(of: ".", with: ",") + "\(e.time)\npři tvém tempu \(e.kmh) km/h"
        }
        if r.timeS == 0 { return String(format: "%.1f km · ↑ %d m", r.lengthM / 1000, Int(r.ascentM.rounded())).replacingOccurrences(of: ".", with: ",") }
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
                HStack(spacing: 8) {
                    RoundButton(symbol: "xmark", label: "Zavřít") { onClose() }
                    HStack(spacing: 8) {
                        Image(systemName: "magnifyingglass").foregroundColor(TH.muted)
                        TextField("Hledat cíl", text: $m.query)
                            .focused($searchFocused)
                            .submitLabel(.search)
                            .onSubmit { m.search(near: trip.coord) }
                        if m.searching { ProgressView() }
                        else if !m.query.isEmpty {
                            Button("Hledat") { m.search(near: trip.coord) }.font(.subheadline.weight(.semibold)).foregroundColor(TH.tint)
                        }
                    }
                    .padding(.horizontal, 14).frame(height: 48)
                    .glass(Capsule())
                    .contentShape(Capsule())
                    .onTapGesture { searchFocused = true }
                    RoundButton(symbol: "trash", label: "Smazat body") { m.clear() }
                }
                // mezery kolem pole nesmí propustit klepnutí do mapy, jinak vznikne bod
                .contentShape(Rectangle())
                .onTapGesture { }
                if m.busy { CalcCard().id(m.seq) }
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
                    .glassPanel(24)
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
                    Text(statsText).font(.title3.bold()).foregroundColor(TH.text)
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
                        Button("Uložit") { saveKeep() }.buttonStyle(PillStyle.gray).frame(width: 96)
                        Button("GPX") { exportGpx() }.buttonStyle(PillStyle.gray).frame(width: 74)
                        Button("Jet podle trasy") { go() }.buttonStyle(PillStyle.primary)
                    }
                    .disabled(m.busy)
                    .opacity(m.busy ? 0.4 : 1)
                    Button("Simulovat jízdu (zkouška)") { go(sim: true) }.buttonStyle(PillStyle.gray).disabled(m.busy)
                }
                .padding(16)
                .glassPanel()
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
        .onAppear { m.startAt(trip.coord) }
        .alert("Přepočítat trasu?", isPresented: $m.askShape) {
            Button("Přepočítat") { m.confirmShape(true) }
            Button("Zrušit", role: .cancel) { m.confirmShape(false) }
        } message: {
            Text("Trasa nemá průjezdní body. Spočítá se nově jen mezi startem a cílem a původní tvar se ztratí.")
        }
        .alert("Název trasy", isPresented: $naming) {
            TextField(routeName, text: $newName)
            Button("Uložit") { finishSave() }
            Button("Zrušit", role: .cancel) { saveJob = nil }
        }
        .sheet(item: Binding(get: { shareURL.map { ShareItem(url: $0) } }, set: { if $0 == nil { shareURL = nil } })) { s in
            ShareSheet(url: s.url)
        }
    }

    private func show(_ t: String) {
        withAnimation { toast = t }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) { withAnimation { toast = nil } }
    }

    private func saveKeep() {
        guard let r = m.result else { show("Nejdřív naplánuj trasu"); return }
        let p = PlannerModel.profs[m.prof]
        // hodnoty se zapamatují hned, pod otevřeným oknem se trasa může přepočítat
        let wp: [[Double]]? = m.ownShape ? nil : m.base
        let lp = m.loop
        let rv = m.rev
        saveJob = { n in
            Plans.save(name: n, pts: r.pts, cls: r.cls, profile: r.profile, fallback: p.1, lengthM: r.lengthM, ascentM: r.ascentM, wp: wp, loop: lp, rev: rv) != nil
        }
        newName = routeName
        naming = true
    }

    private func finishSave() {
        guard let job = saveJob else { return }
        saveJob = nil
        let t = String(newName.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
        let nm = t.isEmpty ? routeName : t
        guard job(nm) else { show("Trasu se nepodařilo uložit"); return }
        if let e = m.edit { Plans.delete(e); m.edit = nil }
        show("Uloženo do Moje trasy: \(nm)")
    }

    private func exportGpx() {
        guard let r = m.result else { show("Nejdřív naplánuj trasu"); return }
        let nm = "Trasa \(PlannerModel.names[m.prof]) \(Int((r.lengthM / 1000).rounded())) km"
        shareURL = gpxFileURL(nm, r.pts)
    }

    private func go(sim: Bool = false) {
        guard var r = m.result else { show("Nejdřív naplánuj trasu"); return }
        if !m.ownShape { r.stops = Plans.stops(m.base, loop: m.loop, rev: m.rev) }
        let p = PlannerModel.profs[m.prof]
        if sim && trip.active { show("Nejdřív ukonči jízdu"); return }
        (sim ? onSim : onGo)(r, "Trasa \(PlannerModel.names[m.prof]) \(Int((r.lengthM / 1000).rounded())) km", r.profile, p.1)
    }
}

struct ShareItem: Identifiable {
    let url: URL
    var id: String { url.absoluteString }
}
