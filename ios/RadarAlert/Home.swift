import SwiftUI
import MapKit

/// Domov: poloha uložená jen v telefonu, typ trasy domů a ukazatel směru bez internetu.
final class HomeStore: ObservableObject {
    static let shared = HomeStore()
    static let name = "Domů"
    static let nearM = 100.0

    @Published private(set) var pos: CLLocationCoordinate2D?
    @Published var prof: Int { didSet { UserDefaults.standard.set(prof, forKey: "homeProf") } }
    /// Bez internetu: místo trasy se ukazuje směr a vzdálenost vzdušnou čarou.
    @Published var guide = false
    @Published var busy = false
    @Published var version = 0
    var lastTry = Date.distantPast

    private init() {
        let d = UserDefaults.standard
        if let a = d.array(forKey: "home") as? [Double], a.count == 2 { pos = CLLocationCoordinate2D(latitude: a[0], longitude: a[1]) }
        prof = min(max(d.integer(forKey: "homeProf"), 0), PlannerModel.profs.count - 1)
    }

    func save(_ c: CLLocationCoordinate2D) {
        pos = c
        version += 1
        UserDefaults.standard.set([c.latitude, c.longitude], forKey: "home")
    }

    func clear() {
        pos = nil
        guide = false
        version += 1
        UserDefaults.standard.removeObject(forKey: "home")
    }

    func dist(_ c: CLLocationCoordinate2D) -> Double {
        guard let h = pos else { return 0 }
        return BRouter.distM([c.latitude, c.longitude], [h.latitude, h.longitude])
    }

    /// Kam ukazuje šipka vůči směru jízdy, -180 až 180.
    func relative(_ c: CLLocationCoordinate2D, course: Double) -> Double {
        guard let h = pos else { return 0 }
        let dx = (h.longitude - c.longitude) * cos((c.latitude + h.latitude) / 2 * .pi / 180)
        var d = atan2(dx, h.latitude - c.latitude) * 180 / .pi - course
        while d > 180 { d -= 360 }
        while d < -180 { d += 360 }
        return d
    }

    static func side(_ rel: Double) -> String {
        let a = abs(rel)
        if a < 25 { return "rovně" }
        if a > 145 { return "za tebou" }
        return (a < 65 ? "šikmo " : (a > 115 ? "vzadu " : "")) + (rel > 0 ? "vpravo" : "vlevo")
    }

    func route(from c: CLLocationCoordinate2D, prof i: Int) async throws -> BResult {
        guard let h = pos else { throw BError(msg: "Domov není nastavený") }
        let p = PlannerModel.profs[i]
        return try await BRouter.route([[c.latitude, c.longitude], [h.latitude, h.longitude]], profile: p.0, fallback: p.1)
    }

    /// Navigace domů běží: při sjetí z trasy se počítá znovu rovnou domů.
    func navigating(_ nav: NavManager) -> Bool {
        guard nav.active, nav.name == Self.name, let h = pos, let l = nav.pts.last else { return false }
        return BRouter.distM(l, [h.latitude, h.longitude]) < 1000
    }
}

let homeColor = Color(red: 122 / 255, green: 63 / 255, blue: 196 / 255)

/// Značka domova na mapě.
struct HomePin: View {
    var size: CGFloat = 46
    var body: some View {
        VStack(spacing: -size * 0.14) {
            Image(systemName: "house.fill")
                .font(.system(size: size * 0.44, weight: .bold)).foregroundColor(.white)
                .frame(width: size, height: size)
                .background(Circle().fill(homeColor))
                .overlay(Circle().strokeBorder(.white, lineWidth: 3))
            Image(systemName: "arrowtriangle.down.fill")
                .font(.system(size: size * 0.34)).foregroundColor(homeColor)
        }
    }
}

final class HomeAnn: MKPointAnnotation {
    init(_ c: CLLocationCoordinate2D) { super.init(); coordinate = c }

    static func view(_ a: MKAnnotation) -> MKAnnotationView {
        let v = MKMarkerAnnotationView(annotation: a, reuseIdentifier: nil)
        v.markerTintColor = UIColor(homeColor)
        v.glyphImage = UIImage(systemName: "house.fill")
        v.displayPriority = .required
        v.canShowCallout = false
        return v
    }
}

/// Přerušovaná čára vzdušnou cestou domů.
final class HomeLine: MKPolyline {
    static func renderer(_ o: MKOverlay) -> MKOverlayRenderer? {
        guard let l = o as? HomeLine else { return nil }
        let r = MKPolylineRenderer(polyline: l)
        r.strokeColor = UIColor(homeColor)
        r.lineWidth = 5
        r.lineCap = .round
        r.lineDashPattern = [2, 12]
        return r
    }
}

// MARK: - Nastavení domova

final class HomePickMap: ObservableObject {
    weak var map: MKMapView?
    func go(_ c: CLLocationCoordinate2D, _ m: Double, animated: Bool = true) {
        map?.setRegion(MKCoordinateRegion(center: c, latitudinalMeters: m, longitudinalMeters: m), animated: animated)
    }
}

private struct PickMap: UIViewRepresentable {
    let model: HomePickMap
    let start: CLLocationCoordinate2D?
    let showMe: Bool

    func makeUIView(context: Context) -> MKMapView {
        let m = MKMapView()
        m.showsCompass = false
        m.isPitchEnabled = false
        m.isRotateEnabled = false
        // střed mapy musí sedět se špendlíkem, bez posunu kvůli výřezu
        m.insetsLayoutMarginsFromSafeArea = false
        m.layoutMargins = .zero
        m.showsUserLocation = showMe
        let c = start ?? CLLocationCoordinate2D(latitude: 49.8, longitude: 15.5)
        let d: Double = start == nil ? 450_000 : 400
        m.setRegion(MKCoordinateRegion(center: c, latitudinalMeters: d, longitudinalMeters: d), animated: false)
        model.map = m
        return m
    }

    func updateUIView(_ m: MKMapView, context: Context) { if m.showsUserLocation != showMe { m.showsUserLocation = showMe } }
}

struct HomeSetupView: View {
    @EnvironmentObject var trip: TripManager
    @ObservedObject private var home = HomeStore.shared
    @Environment(\.dismiss) private var dismiss
    var onSaved: () -> Void = {}
    @StateObject private var pick = HomePickMap()
    @State private var query = ""
    @State private var hits: [SearchHit] = []
    @State private var searching = false
    @State private var wantMe = false
    @State private var note = "Posuň mapu tak, aby špendlík ukazoval na tvůj dům. Poloha se uloží jen v tomhle telefonu."

    var body: some View {
        VStack(spacing: 0) {
            ZStack(alignment: .top) {
                PickMap(model: pick, start: home.pos ?? trip.coord, showMe: trip.hasPerm)
                    .overlay {
                        // špička špendlíku je přesně uprostřed mapy
                        HomePin().fixedSize().alignmentGuide(VerticalAlignment.center) { $0[.bottom] - 3 }
                            .allowsHitTesting(false)
                    }
                    .ignoresSafeArea(edges: .top)
                VStack(spacing: 8) {
                    HStack(spacing: 8) {
                        RoundButton(symbol: "xmark", label: "Zavřít") { dismiss() }
                        HStack(spacing: 8) {
                            Image(systemName: "magnifyingglass").foregroundColor(TH.muted)
                            TextField("Hledat adresu", text: $query).submitLabel(.search).onSubmit(search)
                            if searching { ProgressView() }
                        }
                        .padding(.horizontal, 14).frame(height: 48)
                        .glass(Capsule())
                    }
                    if !hits.isEmpty { hitList }
                }
                .padding(.horizontal, 12).padding(.top, 8)
            }
            VStack(alignment: .leading, spacing: 10) {
                Text("Kde je domov?").font(.title2.bold())
                Text(note).font(.subheadline).foregroundColor(TH.muted).fixedSize(horizontal: false, vertical: true)
                Button(action: useMe) { Label("Použít moji polohu", systemImage: "location") }.buttonStyle(PillStyle.gray).padding(.top, 6)
                Button(action: save) { Label("Uložit domov", systemImage: "house") }.buttonStyle(PillStyle.primary)
            }
            .padding(16)
            .frame(maxWidth: 640)
            .frame(maxWidth: .infinity)
            .background(Color(.systemBackground).ignoresSafeArea(edges: .bottom))
        }
        .ignoresSafeArea(.keyboard)
        .task(id: wantMe) {
            // čeká na první polohu, dokud ji uživatel chce
            while wantMe && !Task.isCancelled {
                if let l = pick.map?.userLocation.location, l.horizontalAccuracy >= 0, l.horizontalAccuracy < 60 {
                    pick.go(l.coordinate, 200)
                    note = "Špendlík je na tvojí poloze. Zkontroluj ho a ulož."
                    wantMe = false
                    return
                }
                try? await Task.sleep(nanoseconds: 400_000_000)
            }
        }
    }

    private var hitList: some View {
        VStack(spacing: 0) {
            ForEach(hits) { h in
                Button {
                    pick.go(h.coord, 200)
                    hits = []
                    note = "Zkontroluj, že špendlík míří na tvůj dům, a ulož."
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(h.title).font(.subheadline.weight(.semibold)).foregroundColor(TH.text)
                        if !h.sub.isEmpty { Text(h.sub).font(.footnote).foregroundColor(TH.muted) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
                }
                Divider()
            }
        }
        .glassPanel(24)
    }

    private func useMe() {
        if trip.auth == .denied || trip.auth == .restricted {
            note = "Poloha je zakázaná. Povol ji v Nastavení iPhonu, nebo najdi domov na mapě či přes adresu."
            return
        }
        if !trip.hasPerm { trip.requestPermission() }
        note = "Hledám GPS signál…"
        wantMe = true
    }

    private func search() {
        let q = query.trimmingCharacters(in: .whitespaces)
        if q.isEmpty { return }
        searching = true
        let rq = MKLocalSearch.Request()
        rq.naturalLanguageQuery = q
        if let c = trip.coord { rq.region = MKCoordinateRegion(center: c, latitudinalMeters: 120_000, longitudinalMeters: 120_000) }
        MKLocalSearch(request: rq).start { resp, err in
            DispatchQueue.main.async {
                searching = false
                hits = (resp?.mapItems ?? []).prefix(5).map {
                    SearchHit(title: $0.name ?? "Místo", sub: [$0.placemark.thoroughfare, $0.placemark.locality].compactMap { $0 }.joined(separator: ", "), coord: $0.placemark.coordinate)
                }
                if hits.isEmpty { note = err == nil ? "Nic jsem nenašel. Zkus jiný název." : "Hledání se nepovedlo." }
            }
        }
    }

    private func save() {
        guard let m = pick.map else { return }
        // z dálky by se domov uložil o stovky metrů vedle
        if m.region.span.latitudeDelta > 0.03 { note = "Přibliž mapu, ať je vidět tvoje ulice."; return }
        home.save(m.convert(CGPoint(x: m.bounds.midX, y: m.bounds.midY), toCoordinateFrom: m))
        dismiss()
        onSaved()
    }
}

// MARK: - Náhled trasy domů

private struct HomeRouteMap: UIViewRepresentable {
    let me: CLLocationCoordinate2D
    let home: CLLocationCoordinate2D
    let route: BResult?
    let version: Int

    final class Coord: NSObject, MKMapViewDelegate {
        var v = -1
        var lines: [RunLine] = []
        func mapView(_ m: MKMapView, rendererFor o: MKOverlay) -> MKOverlayRenderer { RouteDraw.renderer(o) ?? MKOverlayRenderer(overlay: o) }
        func mapView(_ m: MKMapView, viewFor a: MKAnnotation) -> MKAnnotationView? { a is HomeAnn ? HomeAnn.view(a) : nil }
    }

    func makeCoordinator() -> Coord { Coord() }

    func makeUIView(context: Context) -> MKMapView {
        let m = MKMapView()
        m.delegate = context.coordinator
        m.showsUserLocation = true
        m.showsCompass = false
        m.isPitchEnabled = false
        m.addAnnotation(HomeAnn(home))
        return m
    }

    func updateUIView(_ m: MKMapView, context: Context) {
        let c = context.coordinator
        if c.v == version { return }
        c.v = version
        m.removeOverlays(c.lines)
        c.lines = route.map { RouteDraw.lines($0.pts, $0.cls) } ?? []
        m.addOverlays(c.lines)
        var r = MKMapRect(origin: MKMapPoint(me), size: MKMapSize(width: 1, height: 1))
            .union(MKMapRect(origin: MKMapPoint(home), size: MKMapSize(width: 1, height: 1)))
        if let l = c.lines.first { r = r.union(l.boundingMapRect) }
        m.setVisibleMapRect(r, edgePadding: UIEdgeInsets(top: 110, left: 50, bottom: 40, right: 50), animated: route != nil)
    }
}

struct HomePreviewView: View {
    @EnvironmentObject var trip: TripManager
    @EnvironmentObject var nav: NavManager
    @EnvironmentObject var radar: RadarManager
    @ObservedObject private var home = HomeStore.shared
    @Environment(\.dismiss) private var dismiss
    let me: CLLocationCoordinate2D
    let onGo: (BResult) -> Void
    let onGuide: () -> Void
    @State private var route: BResult?
    @State private var version = 0
    @State private var status = ""
    @State private var busy = true
    @State private var offline = false

    private func stat(_ v: String, _ n: String) -> some View {
        VStack(spacing: 1) {
            Text(v).font(.system(size: 26, weight: .bold)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
            Text(n).font(.subheadline).foregroundColor(TH.muted)
        }
        .frame(maxWidth: .infinity)
    }

    private var time: String {
        guard let r = route else { return "–" }
        if let e = Eta.plan(r.pts) { return e.time }
        let min = Int((r.timeS / 60).rounded())
        return String(format: "%d:%02d", min / 60, min % 60)
    }

    private var pills: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(0..<PlannerModel.names.count, id: \.self) { i in
                    Button { home.prof = i } label: {
                        Text(PlannerModel.names[i]).font(.subheadline.weight(.semibold))
                            .foregroundColor(home.prof == i ? .white : .primary)
                            .padding(.horizontal, 15).padding(.vertical, 10)
                            .background(Capsule().fill(home.prof == i ? TH.fill : Color(.tertiarySystemFill)))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var panel: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: "house.fill").font(.title3).foregroundColor(.white).frame(width: 44, height: 44)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(homeColor))
                VStack(alignment: .leading, spacing: 1) {
                    Text(nav.active ? "Jet rovnou domů?" : "Domů").font(.title2.bold())
                    Text(status).font(.subheadline).foregroundColor(TH.muted)
                }
            }
            HStack {
                stat(route.map { czNum($0.lengthM / 1000) } ?? "–", "km")
                stat(time, "odhad")
                stat(route.map { "\(Int($0.ascentM.rounded())) m" } ?? "–", "stoupání")
            }
            pills
            if nav.active {
                Text("Navigace po trase „\(nav.name)“ skončí. " + (trip.active ? "Jízda se počítá dál." : "Uložené trasy zůstanou v Moje trasy."))
                    .font(.footnote).foregroundColor(TH.muted).fixedSize(horizontal: false, vertical: true)
            }
            Button { if let r = route { dismiss(); onGo(r) } } label: { Label("Jet domů", systemImage: "house") }
                .buttonStyle(PillStyle.primary).disabled(route == nil).opacity(route == nil ? 0.5 : 1)
            if nav.active { Button("Pokračovat v trase") { dismiss() }.buttonStyle(PillStyle.gray) }
        }
        .padding(16)
        .frame(maxWidth: 640)
        .frame(maxWidth: .infinity)
        .background(Color(.systemBackground).ignoresSafeArea(edges: .bottom))
    }

    var body: some View {
        VStack(spacing: 0) {
            ZStack(alignment: .topLeading) {
                if let h = home.pos { HomeRouteMap(me: me, home: h, route: route, version: version).ignoresSafeArea(edges: .top) }
                VStack(alignment: .leading, spacing: 10) {
                    RoundButton(symbol: "xmark", label: "Zavřít") { dismiss() }
                    if radar.alert && !radar.ending { CarStrip() }
                    if busy { CalcCard().id(home.prof) }
                }
                .padding(.horizontal, 12).padding(.top, 8)
            }
            panel
        }
        .task(id: home.prof) { await compute() }
        .alert("Bez internetu", isPresented: $offline) {
            Button("Ukázat směr domů") { dismiss(); nav.stop(); onGuide() }
            Button("Pokračovat v trase", role: .cancel) { dismiss() }
        } message: {
            Text("Trasu domů teď spočítat nejde. Můžu ukazovat směr a vzdálenost vzdušnou čarou. Navigace po trase „\(nav.name)“ tím skončí.")
        }
    }

    @MainActor private func compute() async {
        route = nil
        version += 1
        status = ""
        busy = true
        do {
            let r = try await home.route(from: me, prof: home.prof)
            if Task.isCancelled { return }
            busy = false
            route = r
            version += 1
            status = r.fellBack ? "Tenhle typ server nemá, použit Trek" : "Z tvé aktuální polohy"
        } catch {
            if Task.isCancelled { return }
            busy = false
            if (error as? BError)?.net == true {
                status = "Bez internetu trasu spočítat nejde."
                // počká, až okno dojede, jinak by se zavření ztratilo
                try? await Task.sleep(nanoseconds: 700_000_000)
                if Task.isCancelled { return }
                if nav.active { offline = true } else { dismiss(); onGuide() }
            } else {
                status = "Nepovedlo se, zkus jiný typ. \(error.localizedDescription)"
            }
        }
    }
}

/// Svislý pruh na mapě a tachu: nahoře jezdec, zdola se blíží auto (0–140 m).
struct LaneStrip: View {
    @EnvironmentObject var radar: RadarManager
    @State private var motion = CarMotion()

    private func carLayer(_ t: Double, _ w: CGFloat, _ room: CGFloat) -> some View {
        let cars = motion.frame(radar.shownDists, t, live: radar.carCount > 0)
        return ZStack {
            ForEach(Array(cars.reversed())) { c in
                car.overlay(RoundedRectangle(cornerRadius: 11, style: .continuous).stroke(TH.alert, lineWidth: 2))
                    .position(x: w / 2, y: 78 + room * CGFloat(max(0, min(1, c.m / 140))))
                    .opacity(CarMotion.ramp(c.age, 0, 0.25) * (1 - CarMotion.ramp(c.gone, 0, 0.35)))
            }
        }
    }

    private var car: some View {
        RoundedRectangle(cornerRadius: 11, style: .continuous).fill(Color.white).frame(width: 44, height: 40)
            .overlay(Image(systemName: "car.fill").font(.system(size: 22, weight: .bold)).foregroundColor(TH.alert))
    }

    var body: some View {
        let n = radar.shownCount, m = radar.shownDist
        GeometryReader { g in
            let w = g.size.width, h = g.size.height
            let room = max(0, h - 150)
            ZStack {
                Capsule().fill(TH.alert)
                Circle().fill(Color.white).frame(width: 40, height: 40)
                    .overlay(Image(systemName: "location.north.fill").font(.system(size: 18, weight: .bold)).foregroundColor(TH.alert))
                    .position(x: w / 2, y: 30)
                TimelineView(.animation) { ctx in
                    carLayer(ctx.date.timeIntervalSinceReferenceDate, w, room)
                }
                Text(n > 4 ? "\(n) aut" : (n > 1 ? "\(n) auta" : (m >= 0 ? "\(m) m" : "")))
                    .font(.system(size: 17, weight: .bold)).monospacedDigit().foregroundColor(.white)
                    .position(x: w / 2, y: h - 28)
            }
        }
        .frame(width: 64)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(n > 1 ? "Auta za tebou: \(n)" : "Auto za tebou\(m >= 0 ? " \(m) metrů" : "")")
    }
}

/// Vodorovné upozornění v náhledu trasy domů.
struct CarStrip: View {
    @EnvironmentObject var radar: RadarManager
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "car.fill").font(.title2)
            Text(radar.carCount > 1 ? "Auta za tebou (\(radar.carCount))" : "Auto za tebou").font(.title3.bold())
            Spacer()
            if radar.carCount == 1 && radar.carDist >= 0 { Text("\(radar.carDist) m").font(.title2.bold()).monospacedDigit() }
        }
        .foregroundColor(.white)
        .padding(.horizontal, 18).padding(.vertical, 16)
        .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(TH.alert))
    }
}

/// Řádky domova v Nastavení.
struct HomeSettings: View {
    @ObservedObject private var home = HomeStore.shared
    @State private var setup = false
    @State private var ask = false
    var body: some View {
        Section {
            Button { setup = true } label: {
                HStack {
                    RowLabel(title: "Domov", symbol: "house.fill", color: homeColor)
                    Spacer()
                    Text(home.pos == nil ? "Nenastaveno" : "Změnit").foregroundColor(TH.muted)
                }
            }
            Picker(selection: $home.prof) {
                ForEach(0..<PlannerModel.names.count, id: \.self) { Text(PlannerModel.names[$0]).tag($0) }
            } label: { RowLabel(title: "Trasa domů", symbol: "bicycle", color: Tile.blue) }
            if home.pos != nil { Button("Smazat domov", role: .destructive) { ask = true } }
        } header: { Text("Domov") } footer: {
            Text("Poloha domova je uložená jen v telefonu. Při výpočtu trasy se pošle serveru tras.")
        }
        .fullScreenCover(isPresented: $setup) { HomeSetupView() }
        .alert("Smazat domov?", isPresented: $ask) {
            Button("Smazat", role: .destructive) { home.clear() }
            Button("Zrušit", role: .cancel) {}
        }
    }
}
