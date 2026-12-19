import SwiftUI

struct ContentView: View {
    @EnvironmentObject var radar: RadarManager

    var body: some View {
        ZStack {
            (radar.alert ? Color.red : Color(red: 0.06, green: 0.09, blue: 0.11))
                .ignoresSafeArea()
            VStack(spacing: 14) {
                Text(radar.status)
                    .font(.subheadline)
                    .foregroundColor(.white.opacity(0.8))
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
                ScrollView {
                    Text(radar.logLines.suffix(30).joined(separator: "\n"))
                        .font(.system(size: 11, design: .monospaced))
                        .foregroundColor(.white.opacity(0.8))
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .frame(height: 130)
            }
            .padding()
        }
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
    }
}
