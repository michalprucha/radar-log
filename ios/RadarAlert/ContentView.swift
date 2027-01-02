import SwiftUI
import CoreLocation

/// Kostra aplikace: čtyři záložky, dialogy a navazující obrazovky.
struct ContentView: View {
    @EnvironmentObject var radar: RadarManager
    @EnvironmentObject var trip: TripManager
    @EnvironmentObject var nav: NavManager
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage("look") private var look = 0
    @State private var showSettings = false
    @State private var mode = 0          // 0 Radar, 1 Tacho, 2 Jízdy, 3 Mapa
    @State private var askLoc = false
    @State private var denied = false
    @State private var pendingMode = -1
    @State private var summary = false
    @State private var summaryText = ""
    @State private var tripInfo = false
    @State private var showRename = false
    @State private var showPlanner = false
    @State private var plannerEdit: Plan? = nil
    @State private var showRoutes = false
    @State private var showJoin = false
    @State private var joining = false
    @State private var joinTitle = ""
    @State private var joinText = ""
    @State private var joinError = ""
    @State private var showJoinError = false
    @State private var joinPlan: Plan? = nil
    @State private var joinRoute: BResult? = nil

    /// GPS jen když je vidět Tacho nebo Mapa. Stav aplikace se čte přímo ze systému, uložený scenePhase může být starý.
    private func syncGps(_ active: Bool = UIApplication.shared.applicationState == .active) {
        trip.displayWanted = (mode == 1 || mode == 3) && active
    }

    private func setMode(_ m: Int) {
        if (m == 1 || m == 3) && !trip.hasPerm {
            if trip.auth == .denied || trip.auth == .restricted { denied = true; return }
            pendingMode = m
            askLoc = true
            return
        }
        mode = m
        syncGps()
    }

    private func tripTapped() {
        if trip.active {
            summaryText = "Ujeto: \(trip.kmText) km\nČas v pohybu: \(trip.timeText)\nPrůměrná rychlost: \(String(format: "%.1f", trip.avgKmh).replacingOccurrences(of: ".", with: ",")) km/h\nMaximální rychlost: \(Int(trip.maxKmh.rounded())) km/h\nNastoupáno: \(Int(trip.ascent.rounded())) m\nVarování před autem: \(trip.warns)×"
            trip.stop()
            summary = true
        } else if UserDefaults.standard.bool(forKey: "tripInfoShown") {
            trip.start()
        } else {
            tripInfo = true
        }
    }

    private func go(_ p: Plan, _ r: BResult) {
        var r = r
        if let flag = Plans.wpFlag(p), let (w, lp) = Plans.waypoints(p) { r.stops = Plans.stops(w, loop: lp, rev: flag == "2") }
        nav.start(r, name: p.name, profile: p.profile, fallback: p.fallback)
        if let cc = trip.coord { nav.update(cc.latitude, cc.longitude) }
    }

    /// Uložená trasa začíná jinde, než stojíš: nabídne napojení. Uložená trasa se nemění.
    private func askStart(_ p: Plan, _ r: BResult) {
        guard let c = trip.coord, r.pts.count >= 2, BRouter.distM([c.latitude, c.longitude], r.pts[0]) >= 100 else { go(p, r); return }
        let me = [c.latitude, c.longitude]
        let j = BRouter.join(me, r.pts)
        joinTitle = "Od začátku trasy jsi " + nav.distText(BRouter.distM(me, r.pts[0]))
        joinText = "Napojit odsud: " + (j.dist > 40 ? "k trase \(nav.distText(j.dist)), " : "")
            + (j.loop ? "objede celý okruh a vrátí tě sem." : (j.skip > 50 ? "přeskočí prvních \(nav.distText(j.skip))." : "pojedeš celou trasu."))
        joinPlan = p
        joinRoute = r
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { showJoin = true }
    }

    private func connect(toStart: Bool) {
        guard let p = joinPlan, let r = joinRoute, let c = trip.coord else { return }
        joining = true
        Task { @MainActor in
            do {
                let x = try await BRouter.fromHere([c.latitude, c.longitude], r, toStart: toStart, profile: p.profile, fallback: p.fallback)
                joining = false
                go(p, x)
            } catch {
                joining = false
                joinError = error.localizedDescription
                showJoinError = true
            }
        }
    }

    /// Při autě za tebou překryje záložku červená obrazovka (mapa a tacho mají svislý pruh).
    private func guarded<V: View>(_ v: V) -> some View {
        ZStack {
            v
            if radar.alert {
                AlertScreen()
                    .transition(.asymmetric(insertion: .opacity.animation(.easeIn(duration: 0.35)),
                                            removal: .opacity.animation(.easeInOut(duration: 0.6))))
                    .zIndex(1)
            }
        }
        .animation(.easeInOut(duration: 0.35), value: radar.alert)
    }

    private var tabs: some View {
        TabView(selection: Binding(get: { mode }, set: { setMode($0) })) {
            guarded(RadarTab(openSettings: { showSettings = true }, openTacho: { setMode(1) }))
                .tabItem { Label("Radar", systemImage: "dot.radiowaves.up.forward") }.tag(0)
            HStack(spacing: 0) {
                if radar.alert && !radar.ending { LaneStrip().padding(.leading, 8).padding(.vertical, 8) }
                TachoTab(openSettings: { showSettings = true }, tripTapped: tripTapped)
            }
            .background(Color(.systemGroupedBackground))
                .tabItem { Label("Tacho", systemImage: "gauge.medium") }.tag(1)
            MapTab(visible: mode == 3,
                   plan: { plannerEdit = nil; showPlanner = true },
                   routes: { showRoutes = true },
                   tripTapped: tripTapped)
                .tabItem { Label("Mapa", systemImage: "map") }.tag(3)
            guarded(TripsTab(openTacho: { setMode(1) }))
                .tabItem { Label("Jízdy", systemImage: "point.topleft.down.curvedto.point.bottomright.up") }.tag(2)
        }
        .tint(radar.alert && (mode == 0 || mode == 2) ? Color.white : TH.tint)
    }

    var body: some View {
        tabs
        .overlay(alignment: .top) {
            if joining { CalcCard().padding(.horizontal, 12).padding(.top, 8) }
        }
        .modifier(JoinDialogs(title: joinTitle, text: joinText, error: joinError, show: $showJoin, showError: $showJoinError,
                              connect: { connect(toStart: $0) },
                              original: { if let p = joinPlan, let r = joinRoute { go(p, r) } }))
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
            applyLook(look)
            DispatchQueue.main.async { applyLook(look) }
            if trip.startView == 1 && trip.hasPerm { mode = 1 }
            syncGps()
        }
        .onChange(of: scenePhase) { p in
            trip.appActive = p == .active
            if p == .active { applyLook(look) }
            syncGps(p == .active)
        }
        .onChange(of: trip.auth) { _ in
            if pendingMode > 0 && trip.hasPerm { mode = pendingMode; pendingMode = -1; syncGps() }
        }
        .alert(pendingMode == 3 ? "Zapnout mapu?" : "Zapnout rychloměr?", isPresented: $askLoc) {
            Button("Povolit polohu") { trip.requestPermission() }
            Button("Zůstat u Radaru", role: .cancel) { pendingMode = -1 }
        } message: {
            Text("Rychloměr a mapa berou polohu, rychlost a nadmořskou výšku z GPS. Poloha se používá jen když je rychloměr nebo mapa zobrazená či běží jízda a nikam se neodesílá. Mapa se stahuje od Applu, ta zná jen zobrazenou oblast. GPS zvyšuje spotřebu baterie.")
        }
        .alert("Poloha je zakázaná", isPresented: $denied) {
            Button("Otevřít Nastavení") {
                if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) }
            }
            Button("Zrušit", role: .cancel) {}
        } message: {
            Text("Tacho a mapa potřebují polohu. Povol ji v Nastavení iPhonu u aplikace Radar.")
        }
        .alert("Počítat jízdu na pozadí?", isPresented: $tripInfo) {
            Button("Začít jízdu") { UserDefaults.standard.set(true, forKey: "tripInfoShown"); trip.start() }
            Button("Zrušit", role: .cancel) {}
        } message: {
            Text("Po stisku Začít jízdu používá aplikace GPS i při zhasnutém displeji, dokud jízdu neukončíš. Poloha se nikam neodesílá. GPS na pozadí zvyšuje spotřebu baterie a iOS bude ukazovat ikonu polohy.")
        }
        .alert("Souhrn jízdy", isPresented: $summary) {
            Button("Hotovo") {}
        } message: {
            Text(summaryText)
        }
        .fullScreenCover(isPresented: $showPlanner) {
            PlannerView(edit: plannerEdit, onClose: { showPlanner = false; plannerEdit = nil }, onGo: { r, name, prof, fb in
                nav.start(r, name: name, profile: prof, fallback: fb)
                if let cc = trip.coord { nav.update(cc.latitude, cc.longitude) }
                showPlanner = false
                plannerEdit = nil
            }, onSim: { r, name, prof, fb in
                NavSim.shared.start(r, name: name, profile: prof, fallback: fb, trip: trip, nav: nav)
                showPlanner = false
                plannerEdit = nil
            })
        }
        .sheet(isPresented: $showRoutes) {
            RoutesView(onClose: { showRoutes = false }, onNavigate: { p in
                showRoutes = false
                if let r = Plans.load(p) { askStart(p, r) }
            }, onEdit: { p in
                plannerEdit = p
                showRoutes = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { showPlanner = true }
            })
        }
        .sheet(isPresented: $showSettings) {
            SettingsView()
                .environmentObject(radar)
                .environmentObject(trip)
        }
        .onChange(of: radar.alert) { a in if a { showSettings = false } }
        .onChange(of: nav.startCount) { _ in
            guard !trip.active else { return }
            if UserDefaults.standard.bool(forKey: "tripInfoShown") {
                trip.start()
            } else {
                // dialog nejde ukázat, dokud se zavírá plánovač nebo náhled trasy
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { tripInfo = true }
            }
        }
        .alert("Připojen jiný radar", isPresented: $radar.diffPrompt) {
            Button("Je to v pořádku") {}
            Button("Pojmenovat jako nový") { showRename = true }
            Button("Odpojit", role: .destructive) { radar.disconnect() }
        } message: {
            Text("Právě jsi připojen k radaru \(radar.radarHw). Pojmenovaný radar „\(radar.radarCustom)“ je jiný.")
        }
        .sheet(isPresented: $showRename) {
            NavigationStack { RadarNameView() }.environmentObject(radar)
        }
    }
}

/// Dotaz při startu uložené trasy mimo její začátek.
struct JoinDialogs: ViewModifier {
    let title: String
    let text: String
    let error: String
    @Binding var show: Bool
    @Binding var showError: Bool
    let connect: (Bool) -> Void
    let original: () -> Void

    func body(content: Content) -> some View {
        content
            .alert(title, isPresented: $show) {
                Button("Napojit odsud") { connect(false) }
                Button("Dojet na začátek") { connect(true) }
                Button("Nechat původní") { original() }
                Button("Zrušit", role: .cancel) {}
            } message: { Text(text) }
            .alert("Napojení se nepovedlo", isPresented: $showError) {
                Button("Jet původní trasu") { original() }
                Button("Zrušit", role: .cancel) {}
            } message: { Text(error) }
    }
}
