import SwiftUI
import ActivityKit

/// Data Live aktivity (společná pro aplikaci i rozšíření).
@available(iOS 16.2, *)
struct RadarAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var mode: Int       // 0 nehlídá, 1 OK, 2 auto, 3 bez dat
        var count: Int
        var dist: Int       // m, -1 neznámá
        var speed: Int      // km/h, -1 neznámá
    }
    var name: String
}

@available(iOS 16.2, *)
extension RadarAttributes.ContentState {
    /// Zastaralý stav (aplikace neběží) se nikdy nesmí tvářit jako OK.
    func shown(_ stale: Bool) -> RadarAttributes.ContentState {
        stale ? RadarAttributes.ContentState(mode: 3, count: 0, dist: -1, speed: -1) : self
    }
    var title: String {
        switch mode {
        case 1: return "OK"
        case 2: return count > 1 ? "Auta za tebou (\(count))" : "Auto za tebou"
        case 3: return "Bez spojení"
        default: return "Nehlídá"
        }
    }
    var sub: String {
        switch mode {
        case 1: return "Za tebou nic nejede"
        case 2: return speed > 0 ? "Blíží se \(speed) km/h" : "Blíží se zezadu"
        case 3: return "Radar teď nehlídá"
        default: return "Radar není připojen"
        }
    }
    var short: String {
        switch mode {
        case 1: return "OK"
        case 2: return dist >= 0 ? "\(dist) m" : "\(count)×"
        default: return "–"
        }
    }
    var symbol: String { mode == 2 ? "car.fill" : (mode == 1 ? "checkmark.circle.fill" : "wifi.slash") }
    var color: Color { mode == 2 ? .red : (mode == 1 ? .green : .orange) }
}

/// Karta na zamčené obrazovce.
@available(iOS 16.2, *)
struct RadarLiveCard: View {
    let s: RadarAttributes.ContentState
    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: s.symbol).font(.system(size: 32, weight: .bold))
                .foregroundColor(s.mode == 2 ? .white : s.color).frame(width: 44)
            VStack(alignment: .leading, spacing: 2) {
                Text(s.title).font(.title2.bold()).lineLimit(1).minimumScaleFactor(0.7)
                Text(s.sub).font(.subheadline).opacity(0.85).lineLimit(1)
            }
            Spacer(minLength: 4)
            if s.mode == 2 && s.dist >= 0 {
                Text("\(s.dist) m").font(.system(size: 34, weight: .heavy)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
            }
        }
        .foregroundColor(.white)
        .padding(.horizontal, 18).padding(.vertical, 16)
    }
}
