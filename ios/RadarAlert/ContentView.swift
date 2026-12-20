import SwiftUI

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

struct ContentView: View {
    @EnvironmentObject var radar: RadarManager
    @State private var showSettings = false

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
        if radar.alert || connected { return "Připojeno" }
        return warn ? "Nehlídá!" : "Nepřipojeno"
    }
    private var chipColor: Color {
        if radar.alert { return .white }
        if lost { return orangeColor }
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

                    if !connected {
                        ForEach(radar.found, id: \.identifier) { p in
                            Button(p.name ?? "zařízení") { radar.connect(p) }
                                .buttonStyle(OutlineStyle(color: fg, border: line))
                                .padding(.bottom, 6)
                        }
                    }

                    HStack(spacing: 6) {
                        pill("Baterie", radar.battery < 0 ? "–" : "\(radar.battery) %", fg, 1)
                        pill("Spojení", !connected ? "–" : (radar.noData ? "Bez dat" : "OK"),
                             !connected || radar.alert ? fg : (radar.noData ? orangeColor : greenColor), 1)
                        pill("Režim radaru", RadarManager.lightName(radar.lightMode), fg, 2)
                    }
                    .padding(.top, 6)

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
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .sheet(isPresented: $showSettings) {
            SettingsView(versionText: versionText)
                .environmentObject(radar)
        }
        .onChange(of: radar.alert) { a in if a { showSettings = false } }
    }
}

struct SettingsView: View {
    @EnvironmentObject var radar: RadarManager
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
                Section("Radar") {
                    Button("Hledat radar") { radar.startScan(); dismiss() }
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
