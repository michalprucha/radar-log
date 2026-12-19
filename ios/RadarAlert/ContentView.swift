import SwiftUI

struct ContentView: View {
    @EnvironmentObject var radar: RadarManager
    @State private var showSounds = false

    private func toneRow(_ title: String, _ sel: Binding<Int>) -> some View {
        HStack {
            Text(title)
                .font(.footnote)
                .foregroundColor(.white)
                .frame(width: 76, alignment: .leading)
            Picker(title, selection: sel) {
                ForEach(0..<RadarManager.toneNames.count, id: \.self) { i in
                    Text(RadarManager.toneNames[i]).tag(i)
                }
            }
            .pickerStyle(.menu)
            .tint(.white)
            Spacer()
            Button("Vyzkoušet") { radar.testSound(sel.wrappedValue) }
                .buttonStyle(.bordered)
                .tint(.white)
        }
    }

    private var versionText: String {
        let d = Bundle.main.infoDictionary
        let v = d?["CFBundleShortVersionString"] as? String ?? "?"
        let b = d?["CFBundleVersion"] as? String ?? "?"
        return "Verze \(v) (build \(b))"
    }

    var body: some View {
        ZStack {
            (radar.alert ? Color.red : Color(red: 0.06, green: 0.09, blue: 0.11))
                .ignoresSafeArea()
            VStack(spacing: 14) {
                Text(radar.status)
                    .font(.subheadline)
                    .foregroundColor(.white.opacity(0.8))
                Text(versionText)
                    .font(.caption)
                    .foregroundColor(.white.opacity(0.6))
                Spacer()
                Text(radar.alert ? "AUTO!" : "Čisto")
                    .font(.system(size: 56, weight: .bold))
                    .foregroundColor(.white)
                Text("Pakety z radaru: \(radar.packets)")
                    .font(.system(size: 13, design: .monospaced))
                    .foregroundColor(.white.opacity(0.8))
                Text(radar.lastPacket)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundColor(.white.opacity(0.6))
                Spacer()
                ForEach(radar.found, id: \.identifier) { p in
                    Button(p.name ?? "zařízení") { radar.connect(p) }
                        .buttonStyle(.borderedProminent)
                        .tint(.green)
                }
                HStack(spacing: 10) {
                    Button("Hledat radar") { radar.startScan() }
                        .buttonStyle(.borderedProminent)
                    Button("Odpojit") { radar.disconnect() }
                        .buttonStyle(.bordered)
                        .tint(.white)
                }
                Button("Kopírovat záznam") { radar.copyLog() }
                    .buttonStyle(.bordered)
                    .tint(.white)
                DisclosureGroup("Zvuky", isExpanded: $showSounds) {
                    VStack(spacing: 4) {
                        toneRow("Auto", $radar.tone)
                        toneRow("Připojení", $radar.toneConnect)
                        toneRow("Odpojení", $radar.toneDisconnect)
                    }
                }
                .foregroundColor(.white)
                .tint(.white)
                ScrollView {
                    Text(radar.logLines.suffix(30).joined(separator: "\n"))
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundColor(.white.opacity(0.8))
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .frame(height: 90)
            }
            .padding()
        }
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
    }
}
