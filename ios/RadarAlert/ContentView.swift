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
    @State private var navFull = true

    private func syncGps() { trip.displayWanted = (mode == 1 || mode == 3) && scenePhase == .active }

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

    /// Při autě za tebou překryje záložku červená obrazovka (mapa má vlastní pruh).
    private func guarded<V: View>(_ v: V) -> some View {
        ZStack {
            v
            if radar.alert { AlertScreen() }
        }
    }

    private var tabs: some View {
        TabView(selection: Binding(get: { mode }, set: { setMode($0) })) {
            guarded(RadarTab(openSettings: { showSettings = true }, openTacho: { setMode(1) }))
                .tabItem { Label("Radar", systemImage: "dot.radiowaves.up.forward") }.tag(0)
            guarded(TachoTab(openSettings: { showSettings = true }, tripTapped: tripTapped))
                .tabItem { Label("Tacho", systemImage: "gauge.medium") }.tag(1)
            MapTab(navFull: $navFull, visible: mode == 3,
                   plan: { plannerEdit = nil; showPlanner = true },
                   routes: { showRoutes = true },
                   tripTapped: tripTapped)
                .tabItem { Label("Mapa", systemImage: "map") }.tag(3)
            guarded(TripsTab(openTacho: { setMode(1) }))
                .tabItem { Label("Jízdy", systemImage: "point.topleft.down.curvedto.point.bottomright.up") }.tag(2)
        }
        .tint(radar.alert && mode != 3 ? Color.white : TH.tint)
    }

    var body: some View {
        tabs
        .onChange(of: nav.active) { a in if a { navFull = true } }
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
            syncGps()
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
            })
        }
        .sheet(isPresented: $showRoutes) {
            RoutesView(onClose: { showRoutes = false }, onNavigate: { p in
                if let r = Plans.load(p) {
                    nav.start(r, name: p.name, profile: p.profile, fallback: p.fallback)
                    if let cc = trip.coord { nav.update(cc.latitude, cc.longitude) }
                }
                showRoutes = false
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
