import SwiftUI

extension RadarManager {
    var isConnected: Bool { status == "Radar běží" || status == "Spouštím radar…" || status.hasPrefix("Připojeno") }
    var isWarn: Bool { status.hasPrefix("Radar odpojen") }
    var isLost: Bool { isConnected && noData && !alert }
}

/// Oblouky radaru za kolem.
struct RadarArcs: View {
    let color: Color
    let on: Bool
    var body: some View {
        ZStack(alignment: .top) {
            ForEach(0..<3, id: \.self) { i in
                Circle()
                    .trim(from: 0.13, to: 0.37)
                    .stroke(color.opacity(on ? [0.95, 0.55, 0.3][i] : 0.25), style: StrokeStyle(lineWidth: 5, lineCap: .round))
                    .frame(width: CGFloat(88 + i * 44), height: CGFloat(88 + i * 44))
                    .offset(y: 27 - CGFloat(44 + i * 22) + CGFloat(i) * -2 + 8)
            }
            Circle().fill(color).frame(width: 54, height: 54)
                .overlay(Image(systemName: on ? "location.north.fill" : "wifi.slash")
                    .font(.system(size: 25, weight: .bold)).foregroundColor(.white))
        }
        .frame(height: 128, alignment: .top)
        .accessibilityHidden(true)
    }
}

struct RadarTab: View {
    @EnvironmentObject var radar: RadarManager
    @EnvironmentObject var trip: TripManager
    var openSettings: () -> Void
    var openTacho: () -> Void

    private var big: String {
        if radar.isLost { return "Bez spojení" }
        return radar.isConnected ? "OK" : "Nehlídá"
    }
    private var bigColor: Color {
        if radar.isLost { return TH.orange }
        if radar.isConnected { return TH.green }
        return radar.isWarn ? TH.warn : TH.muted
    }
    private var sub: String {
        if radar.isLost { return "Radar nehlídá, zkouším obnovit" }
        if radar.isConnected { return "Za tebou nic nejede" }
        return radar.isWarn ? "Radar se odpojil" : "Radar není připojen"
    }
    private var stateText: String {
        if radar.isLost { return "Bez dat" }
        if radar.diffRadar { return "Jiný radar" }
        return "Připojeno"
    }

    var body: some View {
        NavigationStack {
            List {
                if trip.active { TripBanner(action: openTacho) }
                Section {
                    VStack(spacing: 4) {
                        RadarArcs(color: radar.isLost ? .orange : (radar.isConnected ? .green : (radar.isWarn ? .red : .gray)),
                                  on: radar.isConnected && !radar.isLost)
                        Text(big)
                            .font(.system(size: 46, weight: .bold))
                            .lineLimit(1).minimumScaleFactor(0.6)
                            .foregroundColor(bigColor)
                        Text(sub).foregroundColor(TH.muted)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 14)
                }
                if radar.isConnected { connectedRows } else { disconnectedRows }
                Section {} footer: {
                    ExpiryView().frame(maxWidth: .infinity)
                }
            }
            .environment(\.defaultMinListRowHeight, 34)
            .navigationTitle("Radar")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button(action: openSettings) { Image(systemName: "gearshape") }
                        .accessibilityLabel("Nastavení")
                }
            }
        }
    }

    @ViewBuilder private var connectedRows: some View {
        Section {
            NavigationLink { RadarNameView() } label: {
                HStack {
                    RowLabel(title: radar.radarTitle, symbol: "dot.radiowaves.up.forward", color: Tile.blue)
                    Spacer()
                    Text(stateText).foregroundColor(radar.isLost || radar.diffRadar ? TH.orange : TH.green)
                }
            }
            modeRow
            brakeRow
            HStack {
                RowLabel(title: "Baterie", symbol: "battery.75", color: Tile.green)
                Spacer()
                Text(radar.battery < 0 ? "–" : "\(radar.battery) %").foregroundColor(TH.muted)
            }
            Button(role: .destructive) { radar.disconnect() } label: { Text("Odpojit radar").foregroundColor(TH.warn) }
        } footer: {
            if !radar.brakeNote.isEmpty { Text(radar.brakeNote) }
            if radar.diffRadar { Text("Tohle není „\(radar.radarCustom)“, ale \(radar.radarHw).") }
        }
    }

    @ViewBuilder private var modeRow: some View {
        let label = RowLabel(title: "Režim světla", symbol: "lightbulb.fill", color: Tile.orange)
        if !radar.modeBusy.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                HStack { label; Spacer(); ProgressView() }
                Text(radar.modeSteps > 0 ? "\(radar.modeBusy), krok \(radar.modeStep) z \(radar.modeSteps)" : radar.modeBusy)
                    .font(.footnote).foregroundColor(TH.muted)
            }
        } else if radar.lightMode >= 0 && radar.modesKnown {
            Picker(selection: Binding(get: { radar.lightMode }, set: { radar.selectMode($0) })) {
                ForEach(radar.modeList, id: \.self) { m in Text(RadarManager.lightName(m)).tag(m) }
            } label: { label }
            .pickerStyle(.menu)
        } else if radar.lightMode >= 0 {
            Button { radar.requestModes() } label: {
                HStack {
                    label
                    Spacer()
                    Text(RadarManager.lightName(radar.lightMode)).foregroundColor(TH.muted)
                }
            }
        } else {
            HStack { label; Spacer(); Text("–").foregroundColor(TH.muted) }
        }
    }

    // samostatný řádek: s dalším ovládacím prvkem ve stejném řádku nešlo přepnout režim
    @ViewBuilder private var brakeRow: some View {
        let m = radar.lightMode
        if m >= 0 && m <= 6 && radar.brakeMask >= 0 {
            HStack {
                Text(radar.brakeBusy ? "Ukládám…" : "Brzdové světlo")
                    .font(.subheadline)
                    .padding(.leading, 42)
                Spacer()
                Toggle("Brzdové světlo", isOn: Binding(
                    get: { ((radar.brakeBusy ? radar.brakeWant : radar.brakeMask) >> m) & 1 == 1 },
                    set: { radar.setBrake(m, $0) }))
                    .labelsHidden()
                    .scaleEffect(0.8, anchor: .trailing)
                    .disabled(radar.brakeBusy || !radar.modeBusy.isEmpty)
            }
            .frame(height: 30)
            .listRowInsets(EdgeInsets(top: 2, leading: 16, bottom: 2, trailing: 16))
        }
    }

    @ViewBuilder private var disconnectedRows: some View {
        let scanning = radar.status.hasPrefix("Hledám")
        Section {
            if radar.hasLast {
                Button { radar.reconnectLast() } label: {
                    Text(radar.status.hasPrefix("Připojuji") ? "Připojuji…" : "Připojit " + radar.radarShort)
                }
                .buttonStyle(PillStyle.primary)
                Button { radar.startScan() } label: { Text(scanning ? "Hledám radar…" : "Hledat jiný radar") }
                    .buttonStyle(PillStyle.gray)
            } else {
                Button { radar.startScan() } label: { Text(scanning ? "Hledám radar…" : "Hledat radar") }
                    .buttonStyle(PillStyle.primary)
            }
        } footer: {
            Text(radar.status + (radar.hasLast ? "\nNaposledy připojený: " + radar.radarLine : ""))
        }
        .listRowSeparator(.hidden)
        .listRowBackground(Color.clear)
        .listRowInsets(EdgeInsets(top: 5, leading: 0, bottom: 5, trailing: 0))
        if !radar.found.isEmpty {
            Section("Nalezené radary") {
                ForEach(radar.found, id: \.identifier) { p in
                    Button { radar.connect(p) } label: {
                        RowLabel(title: p.name ?? "zařízení", symbol: "dot.radiowaves.up.forward", color: Tile.blue)
                    }
                }
            }
        }
    }
}

/// Řádek "Jízda běží" na záložkách mimo Tacho a Mapu.
struct TripBanner: View {
    @EnvironmentObject var trip: TripManager
    var action: () -> Void
    var body: some View {
        Section {
            Button(action: action) {
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    HStack {
                        RowLabel(title: "Jízda běží", symbol: "bicycle", color: Tile.green)
                        Spacer()
                        Text("\(trip.kmText) km · \(trip.timeText)").monospacedDigit().foregroundColor(TH.muted)
                    }
                }
            }
        }
    }
}

/// Celá červená obrazovka, když se blíží auto.
struct AlertScreen: View {
    @EnvironmentObject var radar: RadarManager

    @State private var motion = CarMotion()

    /// Poslední auto projelo kolem; vzdálené, které se jen ztratilo, zůstává červené a vybledne.
    private var gone: Bool { radar.carCount == 0 }
    private var passing: Bool { gone && radar.passedNear }
    private var color: Color { passing ? Color(red: 27 / 255, green: 94 / 255, blue: 32 / 255) : TH.alert }

    /// Závěr má odstupňované časy, návrat do červené je rychlý.
    private func step(_ d: Double, _ delay: Double) -> Animation {
        gone ? Animation.easeInOut(duration: d).delay(delay) : Animation.easeOut(duration: 0.25)
    }

    private func cell(_ t: String, _ v: String, _ u: String) -> some View {
        VStack(spacing: 3) {
            Text(t).font(.subheadline)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(v).font(.system(size: 32, weight: .bold))
                Text(u).font(.system(size: 17, weight: .semibold))
            }
            .lineLimit(1).minimumScaleFactor(0.6)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 4)
    }

    private var line: some View { Rectangle().fill(Color.white.opacity(0.25)).frame(width: 1, height: 50) }

    @ViewBuilder private var cells: some View {
        let sp = radar.shownSpeed < 0 ? "–" : "\(radar.shownSpeed)"
        VStack(spacing: 8) {
            HStack(spacing: 0) {
                if radar.shownCount == 1 {
                    cell("Vzdálenost", radar.shownDist < 0 ? "–" : "\(radar.shownDist)", "m")
                    line
                    cell("Rychlost", sp, "km/h")
                    line
                    cell("Dorazí za", radar.shownEta < 0 ? "–" : "\(radar.shownEta)", "s")
                } else {
                    cell("Aut v dohledu", "\(radar.shownCount)", "")
                    line
                    cell("Nejbližší", radar.shownDists.first.map { "\($0)" } ?? "–", "m")
                    line
                    cell("Nejbližší jede", sp, "km/h")
                }
            }
        }
        .padding(.vertical, 18)
        .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(Color(red: 110 / 255, green: 0, blue: 10 / 255).opacity(0.55)))
    }

    private func carLayer(_ t: Double, _ w: CGFloat, _ h: CGFloat) -> some View {
        let cars = motion.frame(radar.shownDists, t, live: !gone)
        // nejbližší se kreslí poslední, ať je navrchu
        return ZStack {
            ForEach(Array(cars.reversed())) { c in carTile(c, w, h) }
        }
    }

    private func carTile(_ c: CarMotion.Shown, _ w: CGFloat, _ h: CGFloat) -> some View {
        let far: CGFloat = 70
        let wide: CGFloat = min(170, w / 2 - 4)
        let room: CGFloat = max(0, h - 152)
        let base: CGFloat = 60 + room * CGFloat(max(0, min(1, c.m / 140)))
        // projeté auto odjede nahoru za jezdce, ztracené v dálce vybledne
        let away: CGFloat = c.near ? CGFloat(CarMotion.ramp(c.gone, 0, 0.6)) : 0
        let top: CGFloat = base - (base + 100) * away
        let hw: CGFloat = far + (wide - far) * (top + 38) / h
        let fade: Double = CarMotion.ramp(c.age, 0, 0.25) * (c.near ? 1 : 1 - CarMotion.ramp(c.gone, 0, 0.5))
        let y: CGFloat = passing ? -60 : top + 38
        let label: Bool = c.gone == 0 && room * CGFloat(min(c.gap, 1000) / 140) >= 24
        return ZStack {
            RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Color.white).frame(width: 84, height: 76)
                .overlay(Image(systemName: "car.fill").font(.system(size: 40, weight: .bold)).foregroundColor(color))
                .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(color, lineWidth: 3))
                .scaleEffect(max(0.1, min(1, hw * 0.86 / 84)))
                .position(x: w / 2 - hw / 2, y: y)
                .opacity(gone && !passing ? 0 : fade)
                .animation(step(0.6, 0), value: gone)
            // popisky, které by se překrývaly, se vynechají
            if label {
                Text("\(c.label) m").font(.title3.bold()).monospacedDigit().foregroundColor(.white)
                    .position(x: w / 2 + hw / 2, y: max(86, top + 38))
                    .opacity(gone ? 0 : fade)
                    .animation(step(0.35, 0), value: gone)
            }
        }
    }

    /// Dva pruhy: jezdec vpravo, auto vlevo a s přiblížením se perspektivně zmenšuje.
    private var road: some View {
        GeometryReader { g in
            let w = g.size.width, h = max(1, g.size.height)
            let far: CGFloat = 70, wide = min(170, w / 2 - 4)
            let half = { (y: CGFloat) -> CGFloat in far + (wide - far) * y / h }
            ZStack {
                Path { p in
                    p.move(to: CGPoint(x: w / 2 - far, y: 0))
                    p.addLine(to: CGPoint(x: w / 2 + far, y: 0))
                    p.addLine(to: CGPoint(x: w / 2 + wide, y: h))
                    p.addLine(to: CGPoint(x: w / 2 - wide, y: h))
                    p.closeSubpath()
                }
                .fill(Color.white.opacity(0.13))
                Path { p in
                    p.move(to: CGPoint(x: w / 2, y: 8))
                    p.addLine(to: CGPoint(x: w / 2, y: h - 10))
                }
                .stroke(Color.white.opacity(0.55), style: StrokeStyle(lineWidth: 5, lineCap: .round, dash: [20, 22]))
                Circle().fill(Color.white).frame(width: 54, height: 54)
                    .overlay(Image(systemName: "location.north.fill").font(.system(size: 25, weight: .bold)).foregroundColor(color))
                    .position(x: w / 2 + half(36) / 2, y: 36)
                TimelineView(.animation(minimumInterval: nil, paused: gone)) { ctx in
                    carLayer(ctx.date.timeIntervalSinceReferenceDate, w, h)
                }
            }
        }
        .clipped()
        .accessibilityHidden(true)
    }

    private var passedSign: some View {
        VStack(spacing: 22) {
            Circle().fill(Color.white).frame(width: 150, height: 150)
                .overlay(Image(systemName: "checkmark").font(.system(size: 76, weight: .bold)).foregroundColor(color))
            Text("Projelo").font(.system(size: 52, weight: .heavy)).lineLimit(1).minimumScaleFactor(0.6)
        }
        .scaleEffect(passing ? 1 : 0.85)
        .opacity(passing ? 1 : 0)
        .animation(step(0.35, 0.6), value: gone)
    }

    var body: some View {
        ZStack {
            color.ignoresSafeArea()
                .animation(step(0.6, 0.15), value: gone)
            VStack(spacing: 14) {
                VStack(spacing: 2) {
                    Text("AUTO!").font(.system(size: 64, weight: .heavy))
                    Text(radar.shownCount > 1 ? "Vzadu se blíží vozidla" : "Vzadu se blíží vozidlo").font(.title3.weight(.medium))
                }
                .opacity(passing ? 0 : 1)
                .animation(step(0.35, 0), value: gone)
                road
                    .opacity(passing ? 0 : 1)
                    .animation(step(0.35, 0.45), value: gone)
                cells
                    .opacity(gone ? 0 : 1)
                    .animation(step(0.35, 0), value: gone)
            }
            .padding(.horizontal, 16)
            .padding(.top, 20)
            .padding(.bottom, 18)
            passedSign
        }
        .foregroundColor(.white)
        .toolbarColorScheme(.dark, for: .tabBar)
    }
}
