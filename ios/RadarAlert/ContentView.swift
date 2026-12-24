import SwiftUI
import CoreLocation

private let bgColor = Color(red: 14 / 255, green: 20 / 255, blue: 32 / 255)
private let surfColor = Color(red: 23 / 255, green: 32 / 255, blue: 51 / 255)
private let textColor = Color(red: 238 / 255, green: 242 / 255, blue: 248 / 255)
private let mutedColor = Color(red: 154 / 255, green: 167 / 255, blue: 189 / 255)
private let greenColor = Color(red: 61 / 255, green: 220 / 255, blue: 151 / 255)
private let blueColor = Color(red: 90 / 255, green: 162 / 255, blue: 255 / 255)
private let alertColor = Color(red: 200 / 255, green: 32 / 255, blue: 14 / 255)
private let warnColor = Color(red: 255 / 255, green: 143 / 255, blue: 126 / 255)
private let borderColor = Color(red: 51 / 255, green: 66 / 255, blue: 95 / 255)

struct OutlineStyle: ButtonStyle {
    let color: Color
    let border: Color
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 15, weight: .semibold))
            .foregroundColor(color)
            .frame(maxWidth: .infinity)
            .frame(height: 52)
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(border, lineWidth: 1))
            .opacity(configuration.isPressed ? 0.6 : 1)
    }
}

struct RadarHero: View {
    let mode: Int // 0 nepřipojeno, 1 OK, 2 poplach
    var body: some View {
        let col: Color = mode == 1 ? greenColor : (mode == 2 ? .white : blueColor)
        ZStack {
            Circle().stroke(col.opacity(0.16), lineWidth: 2).padding(4)
            Circle().stroke(col.opacity(0.32), lineWidth: 2).padding(33)
            Circle().stroke(col.opacity(0.5), lineWidth: 2).padding(56)
            if mode == 0 {
                Circle().fill(col).frame(width: 28, height: 28)
            } else {
                Circle().fill(col).frame(width: 72, height: 72)
                Image(systemName: mode == 1 ? "checkmark" : "car.fill")
                    .font(.system(size: 30, weight: .bold))
                    .foregroundColor(mode == 1 ? bgColor : alertColor)
            }
        }
        .frame(width: 280, height: 280)
    }
}

func appExpiry() -> Date? {
    guard let path = Bundle.main.path(forResource: "embedded", ofType: "mobileprovision"),
          let data = try? Data(contentsOf: URL(fileURLWithPath: path)),
          let text = String(data: data, encoding: .isoLatin1),
          let a = text.range(of: "<?xml"),
          let b = text.range(of: "</plist>") else { return nil }
    let xml = String(text[a.lowerBound..<b.upperBound])
    guard let xd = xml.data(using: .isoLatin1),
          let obj = try? PropertyListSerialization.propertyList(from: xd, options: [], format: nil),
          let dict = obj as? [String: Any] else { return nil }
    return dict["ExpirationDate"] as? Date
}

struct ExpiryView: View {
    let color: Color
    let warn: Color
    var body: some View {
        if let exp = appExpiry() {
            TimelineView(.periodic(from: Date(), by: 60)) { ctx in
                let left = exp.timeIntervalSince(ctx.date)
                let low = left < 24 * 3600
                Text(left <= 0 ? "Platnost aplikace vypršela" : "Aplikace platí ještě \(Int(left) / 86400) d \(Int(left) % 86400 / 3600) h \(Int(left) % 3600 / 60) min")
                    .font(.system(size: 12, weight: low ? .bold : .regular))
                    .foregroundColor(low ? warn : color)
            }
        }
    }
}

// barva zóny podle rychlosti: zelená, limetková, žlutá, oranžová, červená
func speedZoneColor(_ v: Double) -> Color {
    let stops: [(Double, (Double, Double, Double))] = [
        (0, (61, 220, 151)), (22, (163, 230, 53)), (36, (255, 212, 59)), (48, (255, 159, 67)), (60, (255, 77, 77))
    ]
    let x = min(max(v, 0), 60)
    for i in 0..<(stops.count - 1) where x <= stops[i + 1].0 {
        let t = (x - stops[i].0) / (stops[i + 1].0 - stops[i].0)
        let a = stops[i].1, b = stops[i + 1].1
        return Color(red: (a.0 + (b.0 - a.0) * t) / 255, green: (a.1 + (b.1 - a.1) * t) / 255, blue: (a.2 + (b.2 - a.2) * t) / 255)
    }
    return Color(red: 1, green: 77 / 255, blue: 77 / 255)
}

struct SpeedGauge: View {
    var speed: Double
    // plynulý pohyb ručičky mezi aktualizacemi GPS
    var animatableData: Double {
        get { speed }
        set { speed = newValue }
    }
    var body: some View {
        Canvas { ctx, size in
            let k = min(size.width, size.height) / 300
            let c = CGPoint(x: size.width / 2, y: size.height / 2)
            let r = 124 * k
            func pt(_ deg: Double, _ rr: CGFloat) -> CGPoint {
                CGPoint(x: c.x + rr * CGFloat(cos(deg * .pi / 180)), y: c.y + rr * CGFloat(sin(deg * .pi / 180)))
            }
            func arc(_ from: Double, _ to: Double) -> Path {
                var p = Path()
                let n = max(2, Int((to - from) / 3))
                for i in 0...n {
                    let a = from + (to - from) * Double(i) / Double(n)
                    if i == 0 { p.move(to: pt(a, r)) } else { p.addLine(to: pt(a, r)) }
                }
                return p
            }
            let sp = min(max(speed, 0), 60)
            let track = Color(red: 38 / 255, green: 51 / 255, blue: 77 / 255)
            ctx.stroke(arc(135, 405), with: .color(track), style: StrokeStyle(lineWidth: 12 * k, lineCap: .round))
            if sp > 0 {
                // oblouk se vybarvuje po malých úsecích podle rychlosti
                var v = 0.0
                while v < sp {
                    let e = min(sp, v + 0.95)
                    ctx.stroke(arc(135 + 270 * v / 60, 135 + 270 * e / 60),
                               with: .color(speedZoneColor((v + e) / 2)), style: StrokeStyle(lineWidth: 12 * k, lineCap: .butt))
                    v += 0.8
                }
                for vv in [0.0, sp] {
                    let q = pt(135 + 270 * vv / 60, r)
                    ctx.fill(Path(ellipseIn: CGRect(x: q.x - 6 * k, y: q.y - 6 * k, width: 12 * k, height: 12 * k)),
                             with: .color(speedZoneColor(vv)))
                }
            }
            for i in stride(from: 0, through: 60, by: 5) {
                let a = 135 + 270 * Double(i) / 60
                let big = i % 10 == 0
                let on = Double(i) <= sp
                var t = Path()
                t.move(to: pt(a, r - 12 * k))
                t.addLine(to: pt(a, r - (big ? 26 : 21) * k))
                ctx.stroke(t, with: .color(speedZoneColor(Double(i)).opacity(on ? (big ? 1 : 0.67) : (big ? 0.45 : 0.24))),
                           style: StrokeStyle(lineWidth: (big ? 2.5 : 1.2) * k, lineCap: .round))
                if big {
                    ctx.draw(Text("\(i)").font(.system(size: 13 * k, weight: .bold))
                                .foregroundColor(speedZoneColor(Double(i)).opacity(on ? 1 : 0.55)), at: pt(a, r - 42 * k))
                }
            }
            let a = 135 + 270 * sp / 60
            var n = Path()
            n.move(to: c)
            n.addLine(to: pt(a, r - 6 * k))
            let zc = speedZoneColor(sp)
            // záře kolem ručičky
            ctx.stroke(n, with: .color(zc.opacity(0.24)), style: StrokeStyle(lineWidth: 12 * k, lineCap: .round))
            ctx.stroke(n, with: .color(zc), style: StrokeStyle(lineWidth: 5 * k, lineCap: .round))
            let disc = Path(ellipseIn: CGRect(x: c.x - 64 * k, y: c.y - 64 * k, width: 128 * k, height: 128 * k))
            ctx.fill(disc, with: .color(bgColor))
            ctx.stroke(disc, with: .color(track), lineWidth: 2 * k)
        }
    }
}

struct TripButtonStyle: ButtonStyle {
    let active: Bool
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 16, weight: .bold))
            .foregroundColor(active ? warnColor : bgColor)
            .frame(maxWidth: .infinity)
            .frame(height: 56)
            .background(RoundedRectangle(cornerRadius: 16).fill(active ? warnColor.opacity(0.08) : greenColor))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(active ? warnColor : Color.clear, lineWidth: 1))
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

struct ContentView: View {
    @EnvironmentObject var radar: RadarManager
    @EnvironmentObject var trip: TripManager
    @EnvironmentObject var nav: NavManager
    @Environment(\.scenePhase) private var scenePhase
    @State private var showSettings = false
    @State private var mode = 0
    @State private var askLoc = false
    @State private var pendingMode = -1
    @State private var following = true
    @State private var routeTrip: TripRecord? = nil
    @State private var recenter = 0
    @State private var summary = false
    @State private var summaryText = ""
    @State private var tripInfo = false
    @State private var toDelete: UUID? = nil
    @State private var modeOpen = false
    @State private var menuH: CGFloat = 0
    @State private var showRename = false
    @State private var showPlanner = false
    @State private var plannerEdit: Plan? = nil
    @State private var showRoutes = false
    @State private var navMsg: String? = nil
    @State private var navFull = true

    private var showSpeed: Bool { mode == 1 && !radar.alert }
    private var showHistory: Bool { mode == 2 && !radar.alert }
    private var showMap: Bool { mode == 3 }

    private func syncGps() { trip.displayWanted = (mode == 1 || mode == 3) && scenePhase == .active }

    private func setMode(_ m: Int) {
        if (m == 1 || m == 3) && !trip.hasPerm {
            if trip.auth == .denied || trip.auth == .restricted { return }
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

    private func speedNote(_ has: Bool) -> String {
        if trip.active { return "Jízda běží · \(trip.timeText)" + (trip.tripBg ? " · GPS běží i na pozadí" : "") }
        return has ? "Jízda neběží · GPS jen pro rychloměr" : "Hledám GPS signál…"
    }

    private func dataCard(_ label: String, _ value: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.system(size: 12)).foregroundColor(mut)
            Text(value).font(.system(size: 26, weight: .bold)).foregroundColor(color)
                .lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 16).fill(card))
    }

    @ViewBuilder private var speedSection: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            let has = trip.hasFix
            VStack(spacing: 12) {
                ZStack {
                    SpeedGauge(speed: has ? trip.speed : 0)
                        .animation(.easeOut(duration: 0.9), value: has ? trip.speed : 0)
                        .frame(width: 290, height: 290)
                    VStack(spacing: 0) {
                        Text(has ? "\(Int(trip.speed.rounded()))" : "–")
                            .font(.system(size: 76, weight: .bold)).foregroundColor(has ? speedZoneColor(trip.speed) : fg)
                        Text("km/h").font(.system(size: 14)).foregroundColor(mut)
                    }
                }
                Text(speedNote(has)).font(.system(size: 13)).foregroundColor(mut)
                HStack(spacing: 12) {
                    dataCard("Ujeto", "\(trip.kmText) km", trip.active ? greenColor : fg)
                    dataCard("Nadmořská výška", (has && trip.altShown != nil) ? "\(Int(trip.altShown!.rounded())) m" : "–", fg)
                }
                Button(trip.active ? "Ukončit jízdu" : "Začít jízdu") { tripTapped() }
                    .buttonStyle(TripButtonStyle(active: trip.active))
            }
        }
        .padding(.top, 16)
    }

    @ViewBuilder private var historySection: some View {
        VStack(spacing: 8) {
            if trip.history.isEmpty {
                Text("Zatím žádné jízdy.\nPo ukončení jízdy se tu objeví souhrn.")
                    .font(.system(size: 14)).foregroundColor(mut).multilineTextAlignment(.center)
                    .padding(.top, 40)
            } else {
                Text("\(trip.history.count) jízd · \(String(format: "%.1f", trip.history.reduce(0) { $0 + $1.km }).replacingOccurrences(of: ".", with: ",")) km celkem")
                    .font(.system(size: 13)).foregroundColor(mut)
                    .frame(maxWidth: .infinity, alignment: .leading)
                ForEach(trip.history) { t in
                    VStack(alignment: .leading, spacing: 3) {
                        Text(TripManager.dateText(t.date)).font(.system(size: 12)).foregroundColor(mut)
                        Text("\(String(format: "%.1f", t.km).replacingOccurrences(of: ".", with: ",")) km")
                            .font(.system(size: 24, weight: .bold)).foregroundColor(greenColor)
                        Text("\(TripManager.fmt(t.moving)) · Ø \(String(format: "%.1f", t.avg).replacingOccurrences(of: ".", with: ",")) km/h · max \(Int(t.maxKmh.rounded())) km/h")
                            .font(.system(size: 13)).foregroundColor(fg)
                        Text("Nastoupáno \(Int(t.ascent.rounded())) m · varování \(t.warns)×")
                            .font(.system(size: 13)).foregroundColor(mut)
                        HStack(spacing: 24) {
                            if trip.hasRoute(t.id) {
                                Button("Zobrazit trasu") { routeTrip = t }
                                    .font(.system(size: 13, weight: .semibold)).foregroundColor(greenColor)
                            }
                            Button("Smazat") { toDelete = t.id }
                                .font(.system(size: 13, weight: .semibold)).foregroundColor(warnColor)
                        }
                        .padding(.top, 4)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 16).fill(card))
                }
                ShareLink(item: trip.csv, subject: Text("Jízdy z radaru")) {
                    Text("Exportovat (CSV)")
                }
                .buttonStyle(OutlineStyle(color: fg, border: line))
                .padding(.top, 4)
            }
        }
        .padding(.top, 16)
    }

    private func mapChip(_ big: String, _ sub: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(big).font(.system(size: 24, weight: .bold)).foregroundColor(color)
            Text(sub).font(.system(size: 11)).foregroundColor(mutedColor)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 7)
        .background(RoundedRectangle(cornerRadius: 14).fill(bgColor.opacity(0.88)))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(borderColor, lineWidth: 1))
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

    private var tripMapView: some View {
        TripMap(trail: trip.trail, trailN: trip.trailN, car: carCoord, recenter: recenter, following: $following, navPts: nav.pts, navCls: nav.cls, navVersion: nav.version)
    }

    private var fullNav: Bool { mode == 3 && nav.active && navFull }

    @ViewBuilder private var navBanner: some View {
        VStack(spacing: 4) {
            navBannerCard
            Text("Navigace · zbývá \(nav.distText(max(0, nav.totalM - nav.progressM)))" + (navMsg.map { " · " + $0 } ?? ""))
                .font(.system(size: 12)).foregroundColor(mutedColor)
        }
    }

    @ViewBuilder private var navBannerCard: some View {
        Group {
            if nav.off {
                Button { reroute() } label: {
                    HStack {
                        Text("⚠︎ Jsi mimo trasu (\(Int(nav.offM.rounded())) m)").font(.system(size: 16, weight: .bold))
                        Spacer()
                        Text(nav.rerouting ? "Počítám…" : "Přepočítat").font(.system(size: 14, weight: .semibold))
                    }
                    .foregroundColor(.white)
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Color(red: 200 / 255, green: 95 / 255, blue: 20 / 255)))
                }
            } else if nav.finished {
                HStack { Text("⚑ Jsi v cíli").font(.system(size: 18, weight: .bold)); Spacer() }
                    .foregroundColor(.white).padding(14)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Color(red: 20 / 255, green: 110 / 255, blue: 75 / 255)))
            } else {
                HStack(spacing: 12) {
                    Text(nav.turnArrow(nav.nextTurnType)).font(.system(size: 34, weight: .bold))
                    VStack(alignment: .leading, spacing: 0) {
                        Text(nav.distText(nav.nextTurnM)).font(.system(size: 22, weight: .bold))
                        Text(nav.turnText(nav.nextTurnType)).font(.system(size: 14))
                    }
                    Spacer()
                    Button { nav.voiceOn.toggle() } label: {
                        Text(nav.voiceOn ? "🔊" : "🔇").font(.system(size: 24))
                    }
                }
                .foregroundColor(.white)
                .padding(.horizontal, 14).padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 14).fill(Color(red: 20 / 255, green: 110 / 255, blue: 75 / 255)))
            }
        }
    }

    private func fullChip(_ big: String, _ sub: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(big).font(.system(size: 19, weight: .bold)).foregroundColor(color).lineLimit(1).minimumScaleFactor(0.7)
            Text(sub).font(.system(size: 11)).foregroundColor(mutedColor)
        }
        .padding(.horizontal, 10).padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14).fill(surfColor))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(borderColor, lineWidth: 1))
    }

    private func roundBtn(_ sym: String, _ fn: @escaping () -> Void) -> some View {
        Button(action: fn) {
            Image(systemName: sym).font(.system(size: 19)).foregroundColor(textColor)
                .frame(width: 48, height: 48)
                .background(Circle().fill(bgColor.opacity(0.92)))
                .overlay(Circle().stroke(borderColor, lineWidth: 1))
        }
    }

    /// Navigace na celou obrazovku: mapa, banner nahoře, údaje a tlačítka dole.
    @ViewBuilder private var navFullView: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            let has = trip.hasFix
            ZStack {
                tripMapView.ignoresSafeArea()
                VStack(spacing: 0) {
                    navBannerCard.padding(.horizontal, 10).padding(.top, 6)
                    HStack {
                        Spacer()
                        VStack(spacing: 10) {
                            roundBtn("location.fill") { recenter += 1; following = true }.opacity(following ? 0.55 : 1)
                            roundBtn(nav.voiceOn ? "speaker.wave.2" : "speaker.slash") { nav.voiceOn.toggle() }
                            roundBtn("arrow.down.right.and.arrow.up.left") { navFull = false }
                        }
                        .padding(.trailing, 10).padding(.top, 12)
                    }
                    Spacer()
                    if radar.alert && radar.carCount > 0 {
                        HStack {
                            Text(radar.carCount > 1 ? "Auta za tebou (\(radar.carCount))" : "Auto za tebou" + (radar.carDist >= 0 ? ", \(radar.carDist) m" : ""))
                                .font(.system(size: 15, weight: .bold)).foregroundColor(.white)
                                .padding(.horizontal, 14).padding(.vertical, 12)
                                .background(RoundedRectangle(cornerRadius: 14).fill(alertColor))
                            Spacer()
                        }
                        .padding(.horizontal, 10).padding(.bottom, 8)
                    }
                    VStack(spacing: 10) {
                        HStack(spacing: 8) {
                            fullChip(has ? "\(Int(trip.speed.rounded()))" : "–", "km/h", has ? speedZoneColor(trip.speed) : textColor)
                            fullChip(nav.distText(max(0, nav.totalM - nav.progressM)), "zbývá", textColor)
                            fullChip("\(trip.kmText) km", "ujeto", textColor)
                        }
                        Text(trip.active ? "Jízda běží · \(trip.timeText) · \(trip.kmText) km" : (trip.coord != nil ? "Jízda neběží · GPS jen pro mapu" : "Hledám GPS signál…"))
                            .font(.system(size: 13)).foregroundColor(trip.active ? greenColor : mutedColor)
                        if let m = navMsg { Text(m).font(.system(size: 12)).foregroundColor(warnColor) }
                        HStack(spacing: 10) {
                            Button(trip.active ? "Ukončit jízdu" : "Začít jízdu") { tripTapped() }
                                .buttonStyle(TripButtonStyle(active: trip.active))
                            Button("Ukončit navigaci") { nav.stop() }
                                .buttonStyle(OutlineStyle(color: warnColor, border: warnColor))
                        }
                    }
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 24).fill(bgColor.opacity(0.95)))
                    .overlay(RoundedRectangle(cornerRadius: 24).stroke(borderColor, lineWidth: 1))
                    .padding(.horizontal, 8).padding(.bottom, 4)
                }
            }
        }
    }

    @ViewBuilder private var mapSection: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            let has = trip.hasFix
            VStack(spacing: 10) {
                HStack(spacing: 8) {
                    Button(nav.active ? "Ukončit navigaci" : "Naplánovat trasu") {
                        if nav.active { nav.stop() } else { plannerEdit = nil; showPlanner = true }
                    }
                    .buttonStyle(OutlineStyle(color: nav.active ? warnColor : textColor, border: nav.active ? warnColor : borderColor))
                    Button("Moje trasy") { showRoutes = true }
                        .buttonStyle(OutlineStyle(color: textColor, border: borderColor))
                }
                ZStack {
                    tripMapView
                    VStack {
                        HStack(alignment: .top, spacing: 8) {
                            mapChip(has ? "\(Int(trip.speed.rounded()))" : "–", "km/h", has ? speedZoneColor(trip.speed) : textColor)
                            mapChip("\(trip.kmText) km", "ujeto", textColor)
                            Spacer()
                            Button { recenter += 1; following = true } label: {
                                Image(systemName: "location.fill")
                                    .font(.system(size: 18))
                                    .foregroundColor(textColor)
                                    .frame(width: 44, height: 44)
                                    .background(Circle().fill(bgColor.opacity(0.9)))
                                    .overlay(Circle().stroke(borderColor, lineWidth: 1))
                            }
                            .opacity(following ? 0.55 : 1)
                        }
                        Spacer()
                        if radar.alert && radar.carCount > 0 {
                            HStack {
                                Text(radar.carCount > 1 ? "Auta za tebou (\(radar.carCount))" : "Auto za tebou" + (radar.carDist >= 0 ? ", \(radar.carDist) m" : ""))
                                    .font(.system(size: 15, weight: .bold))
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 12)
                                    .background(RoundedRectangle(cornerRadius: 14).fill(alertColor))
                                Spacer()
                            }
                            .padding(.bottom, 14)
                        }
                    }
                    .padding(10)
                }
                .frame(height: UIScreen.main.bounds.height * 0.42)
                .clipShape(RoundedRectangle(cornerRadius: 20))
                .overlay(RoundedRectangle(cornerRadius: 20).stroke(borderColor, lineWidth: 1))
                if nav.active { navBanner }
                if nav.active && !navFull {
                    Button("Navigace na celou obrazovku") { navFull = true }
                        .buttonStyle(OutlineStyle(color: greenColor, border: borderColor))
                }
                Text(trip.active ? "Jízda běží · \(trip.timeText) · \(trip.kmText) km" : (trip.coord != nil ? "Jízda neběží · GPS jen pro mapu" : "Hledám GPS signál…"))
                    .font(.system(size: 13)).foregroundColor(trip.active ? greenColor : mut)
                Button(trip.active ? "Ukončit jízdu" : "Začít jízdu") { tripTapped() }
                    .buttonStyle(TripButtonStyle(active: trip.active))
            }
        }
        .padding(.top, 12)
    }

    private var segment: some View {
        HStack(spacing: 4) {
            ForEach([(0, "Radar"), (1, "Tacho"), (3, "Mapa"), (2, "Jízdy")], id: \.0) { item in
                let i = item.0
                Button(item.1) { setMode(i) }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundColor(mode == i ? greenColor : mutedColor)
                    .frame(maxWidth: .infinity)
                    .frame(height: 40)
                    .background(RoundedRectangle(cornerRadius: 11).fill(mode == i ? Color(red: 19 / 255, green: 38 / 255, blue: 31 / 255) : Color.clear))
                    .overlay(RoundedRectangle(cornerRadius: 11).stroke(mode == i ? Color(red: 30 / 255, green: 90 / 255, blue: 67 / 255) : Color.clear, lineWidth: 1))
            }
        }
        .padding(4)
        .background(RoundedRectangle(cornerRadius: 15).fill(surfColor))
        .overlay(RoundedRectangle(cornerRadius: 15).stroke(borderColor, lineWidth: 1))
    }

    private var banner: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            HStack {
                Circle().fill(greenColor).frame(width: 8, height: 8)
                Text("Jízda běží").font(.system(size: 14, weight: .semibold)).foregroundColor(greenColor)
                Spacer()
                Text("\(trip.kmText) km · \(trip.timeText)").font(.system(size: 14, weight: .semibold)).foregroundColor(fg)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 16).fill(Color(red: 19 / 255, green: 38 / 255, blue: 31 / 255)))
            .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color(red: 30 / 255, green: 90 / 255, blue: 67 / 255), lineWidth: 1))
        }
        .onTapGesture { setMode(1) }
    }

    private var connected: Bool {
        radar.status == "Radar běží" || radar.status == "Spouštím radar…" || radar.status.hasPrefix("Připojeno")
    }
    private var warn: Bool { radar.status.hasPrefix("Radar odpojen") }
    private var fg: Color { radar.alert ? .white : textColor }
    private var mut: Color { radar.alert ? .white : mutedColor }
    private var card: Color { radar.alert ? Color.white.opacity(0.18) : surfColor }
    private var line: Color { radar.alert ? .white : borderColor }

    private var versionText: String {
        let d = Bundle.main.infoDictionary
        let v = d?["CFBundleShortVersionString"] as? String ?? "?"
        let b = d?["CFBundleVersion"] as? String ?? "?"
        return "Verze \(v) (build \(b))"
    }

    private var lost: Bool { connected && radar.noData && !radar.alert }
    private let orangeColor = Color(red: 1.0, green: 0.62, blue: 0.26)

    private var chipText: String {
        if lost { return "Bez dat" }
        if radar.diffRadar && connected && !radar.alert { return "Jiný radar" }
        if radar.alert || connected { return "Připojeno" }
        return warn ? "Nehlídá!" : "Nepřipojeno"
    }
    private var chipColor: Color {
        if radar.alert { return .white }
        if lost { return orangeColor }
        if connected && radar.diffRadar { return orangeColor }
        if connected { return greenColor }
        return warn ? warnColor : mutedColor
    }
    private var bigText: String {
        if radar.alert { return "AUTO!" }
        if lost { return "Bez spojení" }
        return connected ? "OK" : "Nehlídá"
    }
    private var bigColor: Color {
        if radar.alert { return .white }
        if lost { return orangeColor }
        if connected { return greenColor }
        return warn ? warnColor : mutedColor
    }
    private var subText: String {
        if radar.alert { return radar.carCount > 1 ? "Vzadu se blíží vozidla" : "Vzadu se blíží vozidlo" }
        if lost { return "Radar nehlídá, zkouším obnovit" }
        if connected { return "Za tebou nic nejede" }
        return warn ? "Radar se odpojil" : "Radar není připojen"
    }
    private var heroMode: Int {
        if radar.alert { return 2 }
        if lost { return 0 }
        return connected ? 1 : 0
    }

    private func carCard(_ label: String, _ value: String) -> some View {
        VStack(spacing: 2) {
            Text(label)
                .font(.system(size: 12))
                .foregroundColor(.white)
            Text(value)
                .font(.system(size: 22, weight: .bold))
                .foregroundColor(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .padding(.horizontal, 6)
        .background(RoundedRectangle(cornerRadius: 16).fill(Color.white.opacity(0.18)))
    }

    @ViewBuilder private var carCards: some View {
        let sp = radar.carSpeed < 0 ? "–" : "\(radar.carSpeed) km/h"
        VStack(spacing: 8) {
            HStack(spacing: 10) {
                if radar.carCount == 1 {
                    carCard("Vzdálenost", radar.carDist < 0 ? "–" : "\(radar.carDist) m")
                    carCard("Rychlost", sp)
                    carCard("Dorazí za", radar.carEta < 0 ? "–" : "\(radar.carEta) s")
                } else {
                    carCard("Aut v dohledu", "\(radar.carCount)")
                    carCard("Nejbližší jede", sp)
                }
            }
            if radar.carCount > 1 {
                Text("Vzdálenost se u více aut nezobrazuje")
                    .font(.system(size: 12))
                    .foregroundColor(.white)
            }
        }
        .padding(.top, 6)
    }

    private func toneRow(_ title: String, _ sel: Binding<Int>) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 0) {
                Text(title)
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(mut)
                Picker(title, selection: sel) {
                    ForEach(0..<RadarManager.toneNames.count, id: \.self) { i in
                        Text(RadarManager.toneNames[i]).tag(i)
                    }
                }
                .pickerStyle(.menu)
                .tint(fg)
                .labelsHidden()
                .padding(.leading, -8)
            }
            Spacer()
            Button("Vyzkoušet") { radar.testSound(sel.wrappedValue) }
                .buttonStyle(.bordered)
                .tint(fg)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(RoundedRectangle(cornerRadius: 16).fill(card))
    }

    private func modeCard(_ connected: Bool) -> some View {
        Group {
            if connected {
                modeCardInner(connected)
            } else {
                VStack(spacing: 10) {
                    if radar.hasLast {
                        Text("Naposledy připojený radar: " + radar.radarLine)
                            .font(.system(size: 13)).foregroundColor(mut)
                        Button { radar.reconnectLast() } label: {
                            Text(radar.status.hasPrefix("Připojuji") ? "Připojuji…" : "Připojit " + radar.radarShort)
                                .font(.system(size: 17, weight: .bold))
                                .foregroundColor(bgColor)
                                .frame(maxWidth: .infinity).frame(height: 56)
                                .background(RoundedRectangle(cornerRadius: 16).fill(greenColor))
                        }
                        .buttonStyle(.plain)
                        Button { radar.startScan() } label: {
                            Text(radar.status.hasPrefix("Hledám") ? "Hledám radar…" : "Hledat jiný radar")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(fg)
                                .frame(maxWidth: .infinity).frame(height: 52)
                                .overlay(RoundedRectangle(cornerRadius: 16).stroke(line, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                    } else {
                        Button { radar.startScan() } label: {
                            Text(radar.status.hasPrefix("Hledám") ? "Hledám radar…" : "Hledat radar")
                                .font(.system(size: 17, weight: .bold))
                                .foregroundColor(bgColor)
                                .frame(maxWidth: .infinity).frame(height: 56)
                                .background(RoundedRectangle(cornerRadius: 16).fill(greenColor))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private func modeCardInner(_ connected: Bool) -> some View {
        let live = connected && radar.lightMode >= 0
        let busy = !radar.modeBusy.isEmpty
        let sub: String = busy
            ? (radar.modeSteps > 0 ? "\(radar.modeBusy), krok \(radar.modeStep) z \(radar.modeSteps)" : radar.modeBusy)
            : (!live ? "Radar není připojen" : (modeOpen ? "Vyber režim" : "Klepnutím vybereš režim"))
        return Button {
            if !live || busy { return }
            if !radar.modesKnown { radar.requestModes(); return }
            withAnimation { modeOpen.toggle() }
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Režim radaru").font(.system(size: 12)).foregroundColor(mut)
                    Text(RadarManager.lightName(radar.lightMode))
                        .font(.system(size: 19, weight: .bold)).foregroundColor(fg)
                    Text(sub).font(.system(size: 12)).foregroundColor(mut)
                }
                Spacer()
                Text(busy ? "…" : (modeOpen ? "▾" : "▴"))
                    .font(.system(size: 22, weight: .bold)).foregroundColor(greenColor)
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 18).fill(card))
        }
        .buttonStyle(.plain)
        .onChange(of: busy) { b in if b { modeOpen = false } }
        // výklopka se otevírá nad kartou, aby nebylo nutné rolovat dolů
        .overlay(alignment: .top) {
            if modeOpen && live && !busy {
                VStack(spacing: 4) {
                    ForEach(radar.modeList, id: \.self) { m in
                        let on = m == radar.lightMode
                        Button {
                            withAnimation { modeOpen = false }
                            if !on { radar.selectMode(m) }
                        } label: {
                            HStack {
                                Text(RadarManager.lightName(m))
                                    .font(.system(size: 16, weight: .bold))
                                    .foregroundColor(on ? greenColor : fg)
                                Spacer()
                                if on { Text("✓").font(.system(size: 18, weight: .bold)).foregroundColor(greenColor) }
                            }
                            .padding(.horizontal, 16).padding(.vertical, 14)
                            .background(RoundedRectangle(cornerRadius: 14).fill(on ? Color(red: 19 / 255, green: 38 / 255, blue: 31 / 255) : surfColor))
                            .overlay(RoundedRectangle(cornerRadius: 14).stroke(on ? greenColor : borderColor, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(6)
                .background(RoundedRectangle(cornerRadius: 18).fill(bgColor))
                .overlay(RoundedRectangle(cornerRadius: 18).stroke(borderColor, lineWidth: 1))
                .background(GeometryReader { g in
                    Color.clear
                        .onAppear { menuH = g.size.height }
                        .onChange(of: g.size.height) { menuH = $0 }
                })
                .opacity(menuH > 0 ? 1 : 0)
                .offset(y: -(menuH + 6))
            }
        }
    }

    private func pill(_ label: String, _ value: String, _ color: Color, _ w: CGFloat) -> some View {
        VStack(spacing: 2) {
            Text(label).font(.system(size: 11)).foregroundColor(mut)
            Text(value)
                .font(.system(size: 15, weight: .bold))
                .foregroundColor(color)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 10)
        .padding(.horizontal, 4)
        .background(RoundedRectangle(cornerRadius: 16).fill(card))
    }

    var body: some View {
        ZStack {
            (radar.alert ? alertColor : bgColor).ignoresSafeArea()
            if fullNav { navFullView }
            else {
            ScrollView {
                VStack(spacing: 0) {
                    HStack(alignment: .center) {
                        Text(chipText)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundColor(chipColor)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 9)
                            .background(Capsule().fill(radar.alert ? Color.white.opacity(0.18) : surfColor))
                            .overlay(Capsule().stroke(radar.alert ? Color.clear : borderColor, lineWidth: 1))
                        Spacer()
                        Button { showSettings = true } label: {
                            Image(systemName: "gearshape")
                                .font(.system(size: 20))
                                .foregroundColor(fg)
                                .frame(width: 46, height: 46)
                                .background(Circle().fill(card))
                                .overlay(Circle().stroke(radar.alert ? Color.clear : borderColor, lineWidth: 1))
                        }
                    }
                    Text(radar.status)
                        .font(.system(size: 12))
                        .foregroundColor(mut)
                        .padding(.top, 6)
                    if connected {
                        Text(radar.radarLine + (radar.diffRadar ? " · není „\(radar.radarCustom)“" : ""))
                            .font(.system(size: 13))
                            .foregroundColor(radar.diffRadar && !radar.alert ? orangeColor : mut)
                            .padding(.top, 2)
                    }

                    if !radar.alert || showMap { segment.padding(.top, 12) }
                    if mode != 1 && mode != 3 && trip.active && !radar.alert { banner.padding(.top, 10) }

                    if showSpeed {
                        speedSection
                    } else if showHistory {
                        historySection
                    } else if showMap {
                        mapSection
                    } else {
                    VStack(spacing: 8) {
                        RadarHero(mode: heroMode)
                        Text(bigText)
                            .font(.system(size: lost ? 40 : 56, weight: .bold))
                            .foregroundColor(bigColor)
                        Text(subText)
                            .font(.system(size: 16))
                            .foregroundColor(mut)
                        if radar.alert && radar.carCount > 0 {
                            carCards
                        }
                    }
                    .padding(.top, 16)
                    .padding(.bottom, 16)
                    }

                    if !connected {
                        ForEach(radar.found, id: \.identifier) { p in
                            Button(p.name ?? "zařízení") { radar.connect(p) }
                                .buttonStyle(OutlineStyle(color: fg, border: line))
                                .padding(.bottom, 6)
                        }
                    }

                    if !showSpeed && !showHistory && !showMap {
                    HStack(spacing: 6) {
                        pill("Baterie", radar.battery < 0 ? "–" : "\(radar.battery) %", fg, 1)
                        pill("Spojení", !connected ? "–" : (radar.noData ? "Bez dat" : "OK"),
                             !connected || radar.alert ? fg : (radar.noData ? orangeColor : greenColor), 1)
                    }
                    .padding(.top, 6)
                    modeCard(connected)
                        .padding(.top, 8)
                    }

                    HStack(spacing: 12) {
                        Button("Odpojit") { radar.disconnect() }
                            .buttonStyle(OutlineStyle(color: fg, border: line))
                    }
                    .padding(.top, 12)

                    ExpiryView(color: mut, warn: warnColor)
                        .padding(.top, 14)
                        .padding(.bottom, 8)
                }
                .padding(.horizontal, 20)
                .padding(.top, 12)
            }
            }
        }
        .onChange(of: nav.active) { a in if a { navFull = true } }
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
            if trip.startView == 1 && trip.hasPerm { mode = 1 }
            syncGps()
        }
        .onChange(of: scenePhase) { p in
            trip.appActive = p == .active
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
        .alert("Počítat jízdu na pozadí?", isPresented: $tripInfo) {
            Button("Začít jízdu") { UserDefaults.standard.set(true, forKey: "tripInfoShown"); trip.start() }
            Button("Zrušit", role: .cancel) {}
        } message: {
            Text("Po stisku Začít jízdu používá aplikace GPS i při zhasnutém displeji, dokud jízdu neukončíš. Poloha se nikam neodesílá. GPS na pozadí zvyšuje spotřebu baterie a iOS bude ukazovat ikonu polohy.")
        }
        .alert("Smazat jízdu?", isPresented: Binding(get: { toDelete != nil }, set: { if !$0 { toDelete = nil } })) {
            Button("Smazat", role: .destructive) { if let id = toDelete { trip.deleteTrip(id) }; toDelete = nil }
            Button("Zrušit", role: .cancel) { toDelete = nil }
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
            SettingsView(versionText: versionText)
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
        .sheet(item: $routeTrip) { t in
            RouteView(trip: t).environmentObject(trip)
        }
        .sheet(isPresented: $showRename) {
            NavigationStack { RadarNameView() }.environmentObject(radar)
        }
    }
}

struct RouteView: View {
    @EnvironmentObject var trip: TripManager
    @Environment(\.dismiss) private var dismiss
    let trip0: TripRecord
    @State private var gpx: URL? = nil
    init(trip: TripRecord) { trip0 = trip }

    var body: some View {
        ZStack(alignment: .top) {
            RouteMap(points: TripManager.readRoute(TripManager.routeURL(trip0.id))).ignoresSafeArea()
            HStack {
                Button("Zavřít") { dismiss() }
                    .font(.system(size: 14, weight: .bold)).foregroundColor(textColor)
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 14).fill(bgColor.opacity(0.9)))
                Spacer()
                if let u = gpx {
                    ShareLink(item: u) { Text("Exportovat GPX") }
                        .font(.system(size: 14, weight: .bold)).foregroundColor(greenColor)
                        .padding(.horizontal, 16).padding(.vertical, 10)
                        .background(RoundedRectangle(cornerRadius: 14).fill(bgColor.opacity(0.9)))
                }
            }
            .padding(12)
            VStack {
                Spacer()
                HStack {
                    Text("\(TripManager.dateText(trip0.date)) · \(String(format: "%.1f", trip0.km).replacingOccurrences(of: ".", with: ",")) km")
                        .font(.system(size: 13, weight: .bold)).foregroundColor(textColor)
                        .padding(.horizontal, 14).padding(.vertical, 10)
                        .background(RoundedRectangle(cornerRadius: 14).fill(bgColor.opacity(0.9)))
                    Spacer()
                }
                .padding(12)
            }
        }
        .onAppear { gpx = trip.gpxFile(trip0) }
    }
}

struct RadarNameView: View {
    @EnvironmentObject var radar: RadarManager
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""

    var body: some View {
        Form {
            Section(footer: Text("Jméno se ukazuje na hlavní obrazovce." + (radar.radarHw.isEmpty ? "" : " Radar se hlásí jako \(radar.radarHw)."))) {
                TextField("Např. Moje kolo", text: $text)
            }
            Section {
                Button("Uložit") { radar.setCustomName(text); dismiss() }
                    .disabled(!radar.hasLast)
                Button("Původní název") { radar.clearCustomName(); dismiss() }
            }
        }
        .navigationTitle("Název radaru")
        .onAppear { text = radar.ownName }
    }
}

struct SettingsView: View {
    @EnvironmentObject var radar: RadarManager
    @EnvironmentObject var trip: TripManager
    @Environment(\.dismiss) private var dismiss
    let versionText: String
    private let repeatNames = ["Jen první auto", "Jen nové auto", "Průběžně"]
    private let holdVals = [5, 10, 20, 30]

    private func tonePicker(_ title: String, _ sel: Binding<Int>) -> some View {
        HStack {
            Picker(title, selection: sel) {
                ForEach(0..<RadarManager.toneNames.count, id: \.self) { i in
                    Text(RadarManager.toneNames[i]).tag(i)
                }
            }
            .pickerStyle(.menu)
            Button("Vyzkoušet") { radar.testSound(sel.wrappedValue) }
                .buttonStyle(.borderless)
        }
    }

    var body: some View {
        NavigationStack {
            List {
                Section("Zvuky") {
                    tonePicker("Auto za tebou", $radar.tone)
                    tonePicker("Připojení radaru", $radar.toneConnect)
                    tonePicker("Odpojení radaru", $radar.toneDisconnect)
                }
                Section("Chování poplachu") {
                    Picker("Opakování zvuku", selection: $radar.repeatMode) {
                        ForEach(0..<3, id: \.self) { Text(repeatNames[$0]).tag($0) }
                    }
                    Picker("Délka poplachu", selection: $radar.holdSec) {
                        ForEach(holdVals, id: \.self) { Text("\($0) s").tag($0) }
                    }
                }
                Section("Jízda") {
                    Picker("Po spuštění zobrazit", selection: $trip.startView) {
                        Text("Radar").tag(0)
                        Text("Rychloměr").tag(1)
                    }
                    Toggle("Počítat trasu na pozadí", isOn: $trip.tripBg)
                    Toggle("Automatická pauza při stání", isOn: $trip.autoPause)
                }
                Section("Radar") {
                    NavigationLink {
                        RadarNameView()
                    } label: {
                        HStack { Text("Název radaru"); Spacer(); Text(radar.radarTitle).foregroundColor(.secondary) }
                    }
                    Button("Hledat radar") { radar.startScan(); dismiss() }
                    Button("Načíst režimy z radaru") { radar.requestModes(); dismiss() }
                        .disabled(radar.lightMode < 0 || !radar.modeBusy.isEmpty)
                }
                Section("Nástroje") {
                    NavigationLink("Záznam z radaru") { LogView() }
                    Button("Kopírovat záznam") { radar.copyLog() }
                }
                Section("Aplikace") {
                    HStack { Text("Verze"); Spacer(); Text(versionText.replacingOccurrences(of: "Verze ", with: "")).foregroundColor(.secondary) }
                    ExpiryView(color: .secondary, warn: warnColor)
                }
            }
            .navigationTitle("Nastavení")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Hotovo") { dismiss() } } }
        }
        .preferredColorScheme(.dark)
    }
}

struct LogView: View {
    @EnvironmentObject var radar: RadarManager
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Čistí se při každém novém připojení.")
                    .font(.system(size: 12)).foregroundColor(.secondary)
                Text(radar.logLines.suffix(60).joined(separator: "\n"))
                    .font(.system(size: 11, design: .monospaced))
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .textSelection(.enabled)
                Button("Kopírovat záznam") { radar.copyLog() }
                    .buttonStyle(.borderedProminent)
                    .tint(greenColor)
                Text("Pošli ho po jízdě, ať ho můžu rozebrat")
                    .font(.system(size: 12)).foregroundColor(.secondary)
            }
            .padding(20)
        }
        .navigationTitle("Záznam z radaru")
        .navigationBarTitleDisplayMode(.inline)
    }
}
