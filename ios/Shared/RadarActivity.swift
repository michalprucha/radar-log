import SwiftUI
import ActivityKit

/// Data Live aktivity (společná pro aplikaci i rozšíření).
@available(iOS 16.2, *)
struct RadarAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var mode: Int       // 0 nehlídá, 1 OK, 2 auto, 3 bez dat, 4 auto právě projelo
        var count: Int
        var dist: Int       // m, -1 neznámá
        var speed: Int      // km/h, -1 neznámá
        var nav = 0         // 0 bez navigace, 1 odbočka, 2 mimo trasu, 3 v cíli
        var turn = 0        // 0 cíl, +1..+3 doprava, -1..-3 doleva
        var turnDist = ""
        var turnText = ""
        var toGo = ""
        var trip = false
        var km = ""
        var time = ""
        var climb = ""
    }
    var name: String
}

@available(iOS 16.2, *)
extension RadarAttributes.ContentState {
    /// Zastaralý stav (aplikace neběží) se nikdy nesmí tvářit jako OK.
    func shown(_ stale: Bool) -> RadarAttributes.ContentState {
        stale ? RadarAttributes.ContentState(mode: 3, count: 0, dist: -1, speed: -1) : self
    }
    /// Auto nebo jeho projetí má přednost před navigací a jízdou.
    var hot: Bool { mode == 2 || mode == 4 }
    var title: String {
        switch mode {
        case 1: return "OK"
        case 2: return count > 1 ? "Auta za tebou (\(count))" : "Auto za tebou"
        case 3: return "Bez spojení"
        case 4: return "Projelo"
        default: return "Nehlídá"
        }
    }
    var sub: String {
        switch mode {
        case 1: return "Za tebou nic nejede"
        case 2: return speed > 0 ? "Blíží se \(speed) km/h" : "Blíží se zezadu"
        case 3: return "Radar teď nehlídá"
        case 4: return "Auto tě minulo"
        default: return "Radar není připojen"
        }
    }
    var short: String {
        switch mode {
        case 1: return "OK"
        case 2: return dist >= 0 ? "\(dist) m" : "\(count)×"
        case 4: return ""
        default: return "–"
        }
    }
    var symbol: String { mode == 2 ? "car.fill" : (mode == 1 || mode == 4 ? "checkmark.circle.fill" : "wifi.slash") }
    var color: Color { mode == 2 ? .red : (mode == 1 || mode == 4 ? .green : .orange) }

    var turnSymbol: String {
        if nav == 2 { return "exclamationmark.triangle.fill" }
        if nav == 3 || turn == 0 { return "flag.checkered" }
        if turn >= 100 { return "arrow.triangle.2.circlepath" }
        if turn == 4 { return "arrow.up" }
        if abs(turn) == 1 { return turn > 0 ? "arrow.up.right" : "arrow.up.left" }
        return turn > 0 ? "arrow.turn.up.right" : "arrow.turn.up.left"
    }
    var navLine: String {
        switch nav {
        case 1: return turnDist.isEmpty ? turnText : "za \(turnDist) \(turnText.lowercased())"
        case 2: return "Mimo trasu"
        case 3: return "Jsi v cíli"
        default: return ""
        }
    }
    /// Dynamic Island: auto má přednost před odbočkou, ta před ujetými kilometry.
    var islandSymbol: String { hot ? symbol : (nav > 0 ? turnSymbol : symbol) }
    var islandColor: Color { hot ? color : (nav == 2 ? .orange : (nav > 0 ? .white : color)) }
    var islandShort: String {
        if hot { return short }
        if nav == 1 { return turnDist }
        if nav == 0 && trip { return km + " km" }
        return nav > 0 ? "" : short
    }
}

/// Karta na zamčené obrazovce.
@available(iOS 16.2, *)
struct RadarLiveCard: View {
    let s: RadarAttributes.ContentState

    private var radarDot: some View {
        HStack(spacing: 5) {
            Circle().fill(s.color).frame(width: 9, height: 9)
            Text(s.mode == 1 ? "Radar" : (s.mode == 3 ? "Bez spojení" : "Bez radaru")).font(.caption.weight(.semibold))
        }
    }

    private func stat(_ v: String, _ n: String) -> some View {
        VStack(spacing: 0) {
            Text(v).font(.system(size: 20, weight: .bold)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
            Text(n).font(.caption2).opacity(0.7).lineLimit(1)
        }
        .frame(maxWidth: .infinity)
    }

    private var head: some View {
        HStack(spacing: 14) {
            Image(systemName: s.hot || s.nav == 0 ? s.symbol : s.turnSymbol).font(.system(size: 32, weight: .bold))
                .foregroundColor(s.hot ? .white : (s.nav == 0 ? s.color : (s.nav == 2 ? .orange : .white))).frame(width: 44)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.title2.bold()).lineLimit(1).minimumScaleFactor(0.7)
                Text(sub).font(.subheadline).opacity(0.85).lineLimit(1)
            }
            Spacer(minLength: 4)
            if s.mode == 2 && s.dist >= 0 {
                Text("\(s.dist) m").font(.system(size: 34, weight: .heavy)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
            } else if !s.hot && (s.nav > 0 || s.trip) {
                radarDot
            }
        }
    }

    private var title: String {
        if s.hot { return s.title }
        switch s.nav {
        case 1: return s.turnDist.isEmpty ? s.turnText : s.turnDist
        case 2: return "Mimo trasu"
        case 3: return "Jsi v cíli"
        default: return s.trip && s.mode == 0 ? "Jízda" : s.title
        }
    }
    private var sub: String {
        if s.hot { return s.nav > 0 ? s.navLine : s.sub }
        switch s.nav {
        case 1: return s.turnDist.isEmpty ? "Kruhový objezd" : s.turnText
        case 2: return "Vrať se na trasu nebo ji přepočítej"
        case 3: return "Navigace skončila"
        default: return s.trip && s.mode == 0 ? "Jízda běží" : s.sub
        }
    }

    var body: some View {
        VStack(spacing: 10) {
            head
            if !s.hot && (s.nav > 0 || s.trip) {
                HStack(spacing: 4) {
                    if s.trip { stat(s.km, "ujeto km") }
                    if s.nav > 0 { stat(s.toGo, "do cíle km") }
                    if s.trip { stat(s.time, "čas") }
                    if s.trip && s.nav == 0 { stat(s.climb, "nastoupáno m") }
                }
            }
        }
        .foregroundColor(.white)
        .padding(.horizontal, 18).padding(.vertical, 14)
    }
}
