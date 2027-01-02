import SwiftUI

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
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { text = radar.ownName }
    }
}

/// Výběr zvuku: klepnutím se vybere a hned přehraje.
struct ToneView: View {
    @EnvironmentObject var radar: RadarManager
    let title: String
    @Binding var sel: Int
    var volume: Float = 1
    var body: some View {
        List {
            Section(footer: Text("Klepnutím zvuk vybereš a přehraješ.")) {
                ForEach(0..<RadarManager.toneNames.count, id: \.self) { i in
                    Button { sel = i; radar.testSound(i, volume: volume) } label: {
                        HStack {
                            Text(RadarManager.toneNames[i]).foregroundColor(.primary)
                            Spacer()
                            if sel == i { Image(systemName: "checkmark").fontWeight(.semibold).foregroundColor(TH.tint) }
                        }
                    }
                }
            }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct SettingsView: View {
    @EnvironmentObject var radar: RadarManager
    @EnvironmentObject var trip: TripManager
    @Environment(\.dismiss) private var dismiss
    @AppStorage("look") private var look = 0
    @ObservedObject private var live = LiveRadar.shared
    private let repeatNames = ["Jen první auto", "Jen nové auto", "Průběžně"]
    private let holdVals = [5, 10, 20, 30]

    private var version: String {
        let d = Bundle.main.infoDictionary
        return "\(d?["CFBundleShortVersionString"] as? String ?? "?") (\(d?["CFBundleVersion"] as? String ?? "?"))"
    }

    private func tone(_ t: String, _ sym: String, _ c: Color, _ sel: Binding<Int>, volume: Float = 1) -> some View {
        NavigationLink { ToneView(title: t, sel: sel, volume: volume) } label: {
            HStack {
                RowLabel(title: t, symbol: sym, color: c)
                Spacer()
                Text(RadarManager.toneNames[min(max(sel.wrappedValue, 0), RadarManager.toneNames.count - 1)])
                    .foregroundColor(TH.muted).lineLimit(1)
            }
        }
    }

    @AppStorage("planCmp") private var planCmp = true
    @AppStorage("clearTone") private var clearTone = false
    @AppStorage("clearToneKind") private var clearKind = 17
    @AppStorage("clearVol") private var clearVol = 50
    @AppStorage("calmMs") private var calmMs = 1500
    @AppStorage("speedVol") private var speedVol = false
    var body: some View {
        NavigationStack {
            List {
                Section("Poplach") {
                    tone("Auto za tebou", "bell.fill", Tile.red, $radar.tone)
                    Picker(selection: $radar.repeatMode) {
                        ForEach(0..<3, id: \.self) { Text(repeatNames[$0]).tag($0) }
                    } label: { RowLabel(title: "Opakování", symbol: "repeat", color: Tile.orange) }
                    Toggle(isOn: $speedVol) { RowLabel(title: "Hlasitost podle rychlosti", symbol: "speedometer", color: Tile.orange) }
                    Picker(selection: $calmMs) {
                        Text("1 s").tag(1000)
                        Text("1,5 s").tag(1500)
                        Text("2 s").tag(2000)
                    } label: { RowLabel(title: "Obrazovka Projelo", symbol: "eye.slash.fill", color: Tile.blue) }
                    Picker(selection: $radar.holdSec) {
                        ForEach(holdVals, id: \.self) { Text("\($0) s").tag($0) }
                    } label: { RowLabel(title: "Pauza před novým zvukem", symbol: "timer", color: Tile.blue) }
                    tone("Připojení", "link", Tile.green, $radar.toneConnect)
                    tone("Odpojení", "xmark", Tile.gray, $radar.toneDisconnect)
                    Toggle(isOn: $clearTone) { RowLabel(title: "Tón po projetí", symbol: "arrow.down.right.circle.fill", color: Tile.green) }
                    if clearTone {
                        tone("Zvuk po projetí", "music.note", Tile.green, $clearKind, volume: Float(clearVol) / 100)
                        Picker(selection: $clearVol) {
                            ForEach([25, 50, 75, 100], id: \.self) { Text("\($0) %").tag($0) }
                        } label: { RowLabel(title: "Hlasitost po projetí", symbol: "speaker.wave.2.fill", color: Tile.green) }
                        .onChange(of: clearVol) { radar.testSound(clearKind, volume: Float($0) / 100) }
                    }
                }
                Section("Jízda") {
                    Picker(selection: $trip.startView) {
                        Text("Radar").tag(0)
                        Text("Tacho").tag(1)
                    } label: { RowLabel(title: "Po spuštění", symbol: "iphone", color: Tile.violet) }
                    Toggle(isOn: $trip.tripBg) { RowLabel(title: "Trasa na pozadí", symbol: "location.fill", color: Tile.blue) }
                    Toggle(isOn: $trip.autoPause) { RowLabel(title: "Automatická pauza", symbol: "pause.fill", color: Tile.orange) }
                }
                Section {
                    Toggle(isOn: $planCmp) { RowLabel(title: "Porovnání s plánem", symbol: "testtube.2", color: Tile.violet) }
                } footer: { Text("Zkušební, čísla nemusí sedět.") }
                HomeSettings()
                Section {
                    Picker(selection: $look) {
                        Text("Tmavý").tag(0)
                        Text("Světlý").tag(1)
                        Text("Podle telefonu").tag(2)
                    } label: { RowLabel(title: "Vzhled", symbol: "circle.lefthalf.filled", color: Tile.gray) }
                } header: { Text("Zobrazení") } footer: { Text("Tmavý šetří baterii, světlý bývá čitelnější na slunci.") }
                if LiveRadar.supported {
                    Section {
                        Toggle(isOn: $live.on) { RowLabel(title: "Živá aktivita", symbol: "lock.iphone", color: Tile.green) }
                    } footer: {
                        Text("Stav radaru a auto za tebou na zamčené obrazovce. Vzdálenost se může opozdit, spoléhej na zvuk." + (live.on && !live.note.isEmpty ? " \(live.note)" : ""))
                    }
                }
                Section("Radar") {
                    NavigationLink { RadarNameView() } label: {
                        HStack {
                            RowLabel(title: "Název radaru", symbol: "dot.radiowaves.up.forward", color: Tile.blue)
                            Spacer()
                            Text(radar.radarTitle).foregroundColor(TH.muted).lineLimit(1)
                        }
                    }
                    Button("Hledat radar") { radar.startScan(); dismiss() }
                    Button("Načíst režimy z radaru") { radar.requestModes(); dismiss() }
                        .disabled(radar.lightMode < 0 || !radar.modeBusy.isEmpty)
                }
                Section {
                    NavigationLink { LogView() } label: { RowLabel(title: "Záznam z radaru", symbol: "doc.text", color: Tile.gray) }
                    HStack { Text("Verze"); Spacer(); Text(version).foregroundColor(TH.muted) }
                } header: { Text("Aplikace") } footer: { ExpiryView() }
            }
            .navigationTitle("Nastavení")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Hotovo") { dismiss() } } }
        }
        .tint(TH.tint)
        .onChange(of: look) { applyLook($0) }
    }
}

struct LogView: View {
    @EnvironmentObject var radar: RadarManager
    @State private var copied = false
    @State private var replayError: String? = nil
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Čistí se při každém novém připojení. Pošli ho po jízdě, ať ho můžu rozebrat.")
                    .font(.footnote).foregroundColor(TH.muted)
                Button(copied ? "Zkopírováno" : "Kopírovat záznam") {
                    radar.copyLog()
                    copied = true
                    DispatchQueue.main.asyncAfter(deadline: .now() + 2) { copied = false }
                }
                    .buttonStyle(PillStyle.primary)
                if !radar.replaying {
                    Button("Přehrát testovací záznam") { replayError = radar.replayTest() }
                        .buttonStyle(PillStyle.gray)
                }
                Button(radar.replaying ? "Zastavit přehrávání" : "Přehrát záznam ze schránky") {
                    if radar.replaying { radar.stopReplay() }
                    else { replayError = radar.replay(UIPasteboard.general.string ?? "") }
                }
                .buttonStyle(PillStyle.gray)
                if let e = replayError { Text(e).font(.footnote).foregroundColor(TH.warn) }
                if FileManager.default.fileExists(atPath: TripManager.altLogFile.path) {
                    ShareLink("Poslat záznam výšky", item: TripManager.altLogFile)
                }
                Text(radar.logLines.suffix(60).joined(separator: "\n"))
                    .font(.system(size: 11, design: .monospaced))
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .textSelection(.enabled)
            }
            .padding(20)
        }
        .navigationTitle("Záznam z radaru")
        .navigationBarTitleDisplayMode(.inline)
    }
}
