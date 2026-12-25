import SwiftUI
import CoreLocation

struct MapTab: View {
    @EnvironmentObject var radar: RadarManager
    @EnvironmentObject var trip: TripManager
    @EnvironmentObject var nav: NavManager
    @AppStorage("mapSat") private var satellite = false
    @Binding var navFull: Bool
    let visible: Bool
    var plan: () -> Void
    var routes: () -> Void
    var tripTapped: () -> Void
    @State private var following = true
    @State private var recenter = 0
    @State private var overview = 0
    @State private var navMsg: String? = nil

    private var full: Bool { nav.active && navFull }

    private var navCam: NavCam? {
        guard nav.active, let c = trip.coord else { return nil }
        let win = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.windows.first }.first
        let sa = win?.safeAreaInsets ?? UIEdgeInsets(top: 59, left: 0, bottom: 34, right: 0)
        return NavCam(coord: c, course: trip.course, speed: trip.hasFix ? trip.speed : 0,
                      turnM: nav.off ? -1 : nav.nextTurnM,
                      top: sa.top + 110, bottom: sa.bottom + (navFull ? 190 : 245) + (radar.alert ? 80 : 0))
    }

    private var carCoord: CLLocationCoordinate2D? {
        guard radar.alert, radar.carCount == 1, radar.carDist >= 0, let c = trip.coord, trip.course >= 0 else { return nil }
        let br = (trip.course + 180) * .pi / 180
        let d = Double(radar.carDist)
        let la = c.latitude + d * cos(br) / 111_320
        let lo = c.longitude + d * sin(br) / (111_320 * cos(c.latitude * .pi / 180))
        return CLLocationCoordinate2D(latitude: la, longitude: lo)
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
                TripMap(trail: trip.trail, trailN: trip.trailN, car: carCoord, recenter: recenter, following: $following,
                        navPts: nav.pts, navCls: nav.cls, navVersion: nav.version, satellite: satellite, cam: navCam, overview: overview)
                    .ignoresSafeArea()
            } else {
                TH.bg.ignoresSafeArea()
            }
            VStack(spacing: 10) {
                if nav.active { navCard }
                HStack {
                    Spacer()
                    buttons
                }
                Spacer(minLength: 0)
                if radar.alert { carAlert }
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    if nav.active { navPanel } else { panel }
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 6)
            .padding(.bottom, 10)
        }
        .toolbar(full ? .hidden : .visible, for: .tabBar)
        .onChange(of: nav.active) { _ in navMsg = nil }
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
                RoundButton(symbol: navFull ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right",
                            label: navFull ? "Zmenšit" : "Celá obrazovka") { navFull.toggle() }
            } else {
                RoundButton(symbol: satellite ? "map" : "square.3.layers.3d", label: "Mapa nebo satelit") { satellite.toggle() }
            }
        }
    }

    private var carAlert: some View {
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

    private func turnSymbol(_ t: Int) -> String {
        switch t {
        case 0: return "flag.checkered"
        case 1: return "arrow.up.right"
        case -1: return "arrow.up.left"
        default: return t > 0 ? "arrow.turn.up.right" : "arrow.turn.up.left"
        }
    }

    @ViewBuilder private var navCard: some View {
        let shape = RoundedRectangle(cornerRadius: 30, style: .continuous)
        if nav.off {
            Button(action: reroute) {
                HStack(spacing: 14) {
                    Image(systemName: "exclamationmark.triangle.fill").font(.title)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Jsi mimo trasu").font(.title3.bold())
                        Text("\(Int(nav.offM.rounded())) m od trasy").font(.subheadline)
                    }
                    Spacer()
                    Text(nav.rerouting ? "Počítám…" : "Přepočítat").font(.headline)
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
                    Text(nav.finished ? "Jsi v cíli" : nav.distText(nav.nextTurnM)).font(.system(size: 32, weight: .bold))
                        .lineLimit(1).minimumScaleFactor(0.7)
                    if !nav.finished { Text(nav.turnText(nav.nextTurnType)).foregroundColor(Color(white: 0.84)) }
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

    /// Odhad času do cíle z průměru jízdy, na začátku z 18 km/h.
    private func etaText(_ m: Double) -> String {
        let v = trip.active && trip.movingSec > 300 && trip.avgKmh > 5 ? trip.avgKmh : 18
        let min = Int((m / 1000 / v * 60).rounded())
        return String(format: "%d:%02d", min / 60, min % 60)
    }

    private var navPanel: some View {
        let left = max(0, nav.totalM - nav.progressM)
        return VStack(spacing: 12) {
            HStack(spacing: 4) {
                stat(speedText, "km/h")
                stat(czNum(left / 1000), "km zbývá")
                stat(etaText(left), "do cíle")
                stat(trip.altShown.map { "\(Int($0.rounded()))" } ?? "–", "m n. m.")
            }
            Text(navMsg ?? gpsNote).font(.footnote)
                .foregroundColor(navMsg != nil ? TH.warn : (trip.active ? TH.green : TH.muted))
            HStack(spacing: 10) {
                Button(trip.active ? "Ukončit jízdu" : "Začít jízdu", action: tripTapped)
                    .buttonStyle(trip.active ? PillStyle.gray : PillStyle.go)
                Button("Ukončit navigaci") { nav.stop() }.buttonStyle(PillStyle.stop)
            }
        }
        .padding(16)
        .glassPanel()
    }
}
