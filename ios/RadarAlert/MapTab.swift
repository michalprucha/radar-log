import SwiftUI
import CoreLocation

struct MapTab: View {
    @ObservedObject private var cmp = Compare.shared
    @AppStorage("planCmp") private var planCmp = true
    @EnvironmentObject var radar: RadarManager
    @EnvironmentObject var trip: TripManager
    @EnvironmentObject var nav: NavManager
    @AppStorage("mapSat") private var satellite = false
    let visible: Bool
    var plan: () -> Void
    var routes: () -> Void
    var tripTapped: () -> Void
    @State private var following = true
    @State private var recenter = 0
    @State private var overview = 0
    @State private var navMsg: String? = nil
    @ObservedObject private var home = HomeStore.shared
    @ObservedObject private var sim = NavSim.shared
    @State private var homeSetup = false
    @State private var homeFrom: HomeStart? = nil
    @State private var homeNote: String? = nil
    // static: jinak by se časovač s každým překreslením spustil od začátku
    private static let homeTick = Timer.publish(every: 5, on: .main, in: .common).autoconnect()

    private struct HomeStart: Identifiable {
        let id = UUID()
        let me: CLLocationCoordinate2D
    }

    private func goHome() {
        guard home.pos != nil else { homeSetup = true; return }
        guard let c = trip.coord else { homeNote = "Ještě nemám polohu z GPS. Zkus to za chvíli."; return }
        if home.dist(c) < HomeStore.nearM { homeNote = "Už jsi doma."; return }
        homeFrom = HomeStart(me: c)
    }

    private func startHome(_ r: BResult) {
        home.guide = false
        nav.start(r, name: HomeStore.name, profile: r.profile, fallback: PlannerModel.profs[home.prof].1)
        if let c = trip.coord { nav.update(c.latitude, c.longitude) }
    }

    private func startGuide() {
        home.lastTry = Date()
        home.guide = true
        if nav.voiceOn { Speaker.shared.speak("Bez internetu, ukazuju směr domů") }
    }

    /// Ukazatel směru běží: zkusí znovu spočítat trasu a rovnou ji spustí.
    private func retryHome(manual: Bool) {
        guard home.guide, !home.busy, let c = trip.coord else { return }
        home.busy = true
        home.lastTry = Date()
        Task { @MainActor in
            do {
                let r = try await home.route(from: c, prof: home.prof)
                home.busy = false
                if home.guide { startHome(r) }
            } catch {
                home.busy = false
                if manual && home.guide { homeNote = (error as? BError)?.net == true ? "Pořád bez internetu." : "Trasu se nepodařilo spočítat." }
            }
        }
    }

    private func homeCheck() {
        guard visible, home.guide else { return }
        if nav.active { home.guide = false; return }
        if let c = trip.coord, home.dist(c) < HomeStore.nearM {
            home.guide = false
            homeNote = "Jsi doma."
            if nav.voiceOn { Speaker.shared.speak("Jsi doma") }
            return
        }
        if Date().timeIntervalSince(home.lastTry) > 20 { retryHome(manual: false) }
    }

    private var navCam: NavCam? {
        guard nav.active, let c = trip.coord else { return nil }
        let win = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.windows.first }.first
        let sa = win?.safeAreaInsets ?? UIEdgeInsets(top: 59, left: 0, bottom: 34, right: 0)
        return NavCam(coord: c, course: trip.course, speed: trip.hasFix ? trip.speed : 0,
                      turnM: nav.off ? -1 : nav.nextTurnM,
                      top: sa.top + 110, bottom: sa.bottom + 245)
    }

    private var carCoords: [CLLocationCoordinate2D] {
        guard radar.alert, let c = trip.coord, trip.course >= 0 else { return [] }
        let br = (trip.course + 180) * .pi / 180
        return radar.carDists.map { m -> CLLocationCoordinate2D in
            let d = Double(m)
            let la = c.latitude + d * cos(br) / 111_320
            let lo = c.longitude + d * sin(br) / (111_320 * cos(c.latitude * .pi / 180))
            return CLLocationCoordinate2D(latitude: la, longitude: lo)
        }
    }

    private func reroute() {
        guard let c = trip.coord else { navMsg = "Nemám polohu"; return }
        navMsg = nil
        nav.reroute(lat: c.latitude, lon: c.longitude) { err in
            navMsg = err.map { "Přepočet se nepovedl: \($0)" }
        }
    }

    var body: some View {
        ZStack {
            // mapa žije jen na zobrazené záložce, aby na pozadí nebrala GPS
            if visible {
                TripMap(trail: trip.trail, trailN: trip.trailN, cars: carCoords, recenter: recenter, following: $following,
                        navPts: nav.pts, navCls: nav.cls, navVersion: nav.version, navDone: nav.done, satellite: satellite, cam: navCam, overview: overview,
                        home: home.pos, homeVersion: home.version, homeFrom: home.guide && !nav.active ? trip.coord : nil,
                        sim: sim.on ? trip.coord : nil)
                    .ignoresSafeArea()
            } else {
                TH.bg.ignoresSafeArea()
            }
            VStack(spacing: 10) {
                if nav.active { navCard } else if home.guide { guideCard }
                HStack(alignment: .top) {
                    if radar.alert { LaneStrip() }
                    Spacer()
                    buttons
                }
                .frame(maxHeight: .infinity, alignment: .top)
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    if nav.active { navPanel } else if home.guide { guidePanel } else { panel }
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .padding(.bottom, 10)
        }
        .onChange(of: nav.active) { a in navMsg = nil; if a { home.guide = false } }
        .onReceive(Self.homeTick) { _ in homeCheck() }
        .fullScreenCover(item: $homeFrom) { s in HomePreviewView(me: s.me, onGo: startHome, onGuide: startGuide) }
        .fullScreenCover(isPresented: $homeSetup) { HomeSetupView(onSaved: afterSetup) }
        .alert(homeNote ?? "", isPresented: Binding(get: { homeNote != nil }, set: { if !$0 { homeNote = nil } })) { Button("OK") {} }
    }

    private func afterSetup() {
        guard let c = trip.coord, home.dist(c) >= HomeStore.nearM else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { goHome() }
    }

    private var guideCard: some View {
        HStack(spacing: 16) {
            if let c = trip.coord, trip.course >= 0 {
                Image(systemName: "location.north.fill").font(.system(size: 36, weight: .bold)).frame(width: 50)
                    .rotationEffect(.degrees(home.relative(c, course: trip.course)))
            } else {
                Image(systemName: "house.fill").font(.system(size: 34, weight: .bold)).frame(width: 50)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(trip.coord.map { nav.distText(home.dist($0)) } ?? "–").font(.system(size: 32, weight: .bold)).lineLimit(1)
                Text(guideText).foregroundColor(Color(white: 0.9))
            }
            Spacer()
        }
        .foregroundColor(.white)
        .padding(.horizontal, 18).padding(.vertical, 14)
        .background(RoundedRectangle(cornerRadius: 30, style: .continuous).fill(Color(red: 91 / 255, green: 42 / 255, blue: 153 / 255)))
    }

    private var guideText: String {
        guard let c = trip.coord else { return "Hledám GPS signál…" }
        if trip.course < 0 { return "Rozjeď se, ať poznám směr" }
        return "Vzdušnou čarou domů, " + HomeStore.side(home.relative(c, course: trip.course))
    }

    private var guidePanel: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Bez internetu").font(.title2.bold())
            Text("Trasu teď spočítat nejde. Šipka ukazuje směr k domovu. Až bude signál, trasa se dopočítá sama.")
                .font(.subheadline).foregroundColor(TH.muted).fixedSize(horizontal: false, vertical: true)
            HStack(spacing: 10) {
                Button(home.busy ? "Zkouším…" : "Zkusit znovu") { retryHome(manual: true) }.buttonStyle(PillStyle.gray)
                Button("Ukončit") { home.guide = false }.buttonStyle(PillStyle.stop)
            }
        }
        .padding(16)
        .glassPanel()
    }

    private var buttons: some View {
        VStack(spacing: 10) {
            RoundButton(symbol: following ? "location.fill" : "location", label: "Moje poloha", color: TH.tint) {
                recenter += 1
                following = true
            }
            if nav.active {
                RoundButton(symbol: nav.voiceOn ? "speaker.wave.2" : "speaker.slash", label: "Hlasové pokyny") { nav.voiceOn.toggle() }
                RoundButton(symbol: "point.topleft.down.curvedto.point.bottomright.up", label: "Celá trasa") { overview += 1 }
            } else {
                RoundButton(symbol: satellite ? "map" : "square.3.layers.3d", label: "Mapa nebo satelit") { satellite.toggle() }
            }
            if !home.guide && !home.navigating(nav) {
                Button(action: goHome) {
                    Image(systemName: "house.fill").font(.system(size: 19, weight: .medium)).foregroundColor(.white)
                        .frame(width: 48, height: 48).background(Circle().fill(TH.fill)).contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Domů")
            }
        }
    }

    private func turnSymbol(_ t: Int) -> String {
        switch t {
        case 0: return "flag.checkered"
        case 100...: return "arrow.triangle.2.circlepath"
        case 4: return "arrow.up"
        case 1: return "arrow.up.right"
        case -1: return "arrow.up.left"
        default: return t > 0 ? "arrow.turn.up.right" : "arrow.turn.up.left"
        }
    }

    @ViewBuilder private var navCard: some View {
        let shape = RoundedRectangle(cornerRadius: 30, style: .continuous)
        if nav.rerouting {
            CalcCard(color: Color(red: 138 / 255, green: 74 / 255, blue: 0), sub: "Jsi \(Int(nav.offM.rounded())) m od původní trasy", delay: 0)
        } else if nav.off {
            Button(action: reroute) {
                HStack(spacing: 14) {
                    Image(systemName: "exclamationmark.triangle.fill").font(.title)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Jsi mimo trasu").font(.title3.bold())
                        Text("\(Int(nav.offM.rounded())) m od trasy").font(.subheadline)
                    }
                    Spacer()
                    Text("Přepočítat").font(.headline)
                        .padding(.horizontal, 14).padding(.vertical, 10)
                        .background(Capsule().fill(Color.white.opacity(0.22)))
                }
                .foregroundColor(.white)
                .padding(16)
                .background(shape.fill(Color(red: 178 / 255, green: 80 / 255, blue: 0)))
            }
            .buttonStyle(.plain)
        } else {
            HStack(spacing: 16) {
                Image(systemName: nav.finished ? "flag.checkered" : turnSymbol(nav.nextTurnType))
                    .font(.system(size: 38, weight: .bold)).frame(width: 50)
                VStack(alignment: .leading, spacing: 2) {
                    Text(nav.finished ? "Jsi v cíli" : (nav.onRing ? nav.exitText(nav.nextTurnType) : nav.distText(nav.nextTurnM))).font(.system(size: 32, weight: .bold))
                        .lineLimit(1).minimumScaleFactor(0.7)
                    if !nav.finished && !(nav.onRing && nav.nextTurnType == 100) {
                        Text(nav.onRing ? "Kruhový objezd" : nav.turnText(nav.nextTurnType)).foregroundColor(Color(white: 0.84))
                    }
                }
                Spacer()
            }
            .foregroundColor(.white)
            .padding(.horizontal, 18).padding(.vertical, 14)
            .background(shape.fill(nav.finished ? Tile.green : Color(red: 28 / 255, green: 28 / 255, blue: 30 / 255)))
        }
    }

    private var speedText: String { trip.hasFix ? "\(Int(trip.speed.rounded()))" : "–" }

    private var gpsNote: String {
        if trip.active { return "Jízda běží · \(trip.timeText) · \(trip.kmText) km" }
        return trip.coord != nil ? "Jízda neběží · GPS jen pro mapu" : "Hledám GPS signál…"
    }

    private var panel: some View {
        VStack(spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text(trip.active ? "\(trip.kmText) km" : "Kam pojedeme?").font(.title2.bold())
                Spacer()
                Text("\(speedText) km/h").font(trip.active ? .title2.bold() : .subheadline).monospacedDigit()
                    .foregroundColor(trip.active ? .primary : TH.muted)
            }
            .padding(.horizontal, 4)
            Text(gpsNote).font(.footnote).foregroundColor(trip.active ? TH.green : TH.muted)
                .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 4)
            HStack(spacing: 10) {
                Button(action: plan) { Label("Naplánovat", systemImage: "plus") }.buttonStyle(PillStyle.primary)
                Button(action: routes) { Label("Moje trasy", systemImage: "list.bullet") }.buttonStyle(PillStyle.gray)
            }
            Button(trip.active ? "Ukončit jízdu" : "Začít jízdu", action: tripTapped)
                .buttonStyle(trip.active ? PillStyle.stop : PillStyle.go)
        }
        .padding(16)
        .glassPanel()
    }

    private func stat(_ v: String, _ n: String) -> some View {
        VStack(spacing: 1) {
            Text(v).font(.system(size: 26, weight: .bold)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
            Text(n).font(.subheadline).foregroundColor(TH.muted).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity)
    }

    private var navPanel: some View {
        let left = max(0, nav.totalM - nav.progressM)
        let e = Eta.speed(active: trip.active && !sim.on, km: trip.km, moving: trip.movingSec, ascent: trip.ascent, maxKmh: trip.maxKmh)
        let amber = Color(red: 0.78, green: 0.52, blue: 0.1)
        return VStack(spacing: 12) {
            HStack(spacing: 4) {
                stat(speedText, "km/h")
                stat(czNum(left / 1000), "km zbývá")
                VStack(spacing: 1) {
                    Text(e.v.map { (e.ride ? "" : "≈ ") + Eta.text(nav.flatLeftM, $0) } ?? "–")
                        .font(.system(size: 26, weight: .bold)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
                    Text(e.v != nil && !e.ride ? "odhad" : "do cíle").font(.subheadline).lineLimit(1).minimumScaleFactor(0.7)
                }
                .foregroundColor(e.v == nil ? TH.muted : (e.ride ? .green : amber))
                .frame(maxWidth: .infinity)
                .background(RoundedRectangle(cornerRadius: 10).fill((e.v == nil ? Color.gray : (e.ride ? .green : amber)).opacity(0.16)))
                stat(trip.altShown.map { "\(Int($0.rounded()))" } ?? "–", "m n. m.")
            }
            if let v = e.v {
                Text(e.ride ? "Podle dnešní jízdy, upřesňuje se plynule" : "Podle tvých posledních jízd, tempo \(Int(v.rounded())) km/h")
                    .font(.footnote).foregroundColor(TH.muted)
            } else if trip.active && !sim.on && trip.movingSec < 300 {
                ProgressView(value: min(trip.movingSec, 300), total: 300)
                Text("Měřím tvoje tempo, čas ukážu za \(Int(((300 - trip.movingSec) / 60).rounded(.up))) min").font(.footnote).foregroundColor(TH.muted)
            } else {
                Text("Čas ukážu, až změřím tvoje tempo při jízdě").font(.footnote).foregroundColor(TH.muted)
            }
            if planCmp {
                if cmp.s.done { CompareSummary(s: cmp.s) } else { CompareStrip(s: cmp.s) }
            }
            if sim.on {
                Text(navMsg ?? "SIMULACE · jízda se neukládá").font(.footnote.bold()).foregroundColor(TH.warn)
                HStack(spacing: 8) {
                    ForEach([15.0, 25.0, 50.0, 100.0], id: \.self) { k in
                        Button("\(Int(k))") { sim.kmh = k }.buttonStyle(sim.kmh == k ? PillStyle.primary : PillStyle.gray)
                    }
                }
                if !radar.replaying {
                    Button("Přehrát testovací záznam") {
                        let u = Bundle.main.url(forResource: "test-radar", withExtension: "txt")
                        navMsg = radar.replay(u.flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? "")
                    }
                    .buttonStyle(PillStyle.gray)
                }
                Button(radar.replaying ? "Zastavit přehrávání radaru" : "Přehrát radar ze schránky") {
                    if radar.replaying { radar.stopReplay() }
                    else { navMsg = radar.replay(UIPasteboard.general.string ?? "") }
                }
                .buttonStyle(PillStyle.gray)
                HStack(spacing: 10) {
                    Button(sim.away ? "Zpět na trasu" : "Sjet z trasy") { sim.leave() }.buttonStyle(PillStyle.gray)
                    Button("Ukončit simulaci") { sim.stop() }.buttonStyle(PillStyle.stop)
                }
            } else {
                Text(navMsg ?? gpsNote).font(.footnote)
                    .foregroundColor(navMsg != nil ? TH.warn : (trip.active ? TH.green : TH.muted))
                HStack(spacing: 10) {
                    Button(trip.active ? "Ukončit jízdu" : "Začít jízdu", action: tripTapped)
                        .buttonStyle(trip.active ? PillStyle.gray : PillStyle.go)
                    Button("Ukončit navigaci") { nav.stop() }.buttonStyle(PillStyle.stop)
                }
            }
        }
        .padding(16)
        .glassPanel()
    }
}
