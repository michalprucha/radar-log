import Foundation
import SwiftUI

/// Zkušební porovnání: plán zamčený na startu navigace proti tomu, jak jízda opravdu jde.
final class Compare: ObservableObject {
    static let shared = Compare()

    struct State: Codable {
        var plan: Double? = nil      // s v pohybu
        var v0 = 0.0                 // tempo, ze kterého plán vznikl (km/h po rovině)
        var moved = 0.0
        var left = 0.0               // zbytek po rovině při poslední poloze
        var samples: [Double] = []   // náskok v minutách po 30 s jízdy
        var diff = 0.0               // náskok v s, záporný = ztráta
        var done = false
    }

    @Published var s: State = {
        guard let d = UserDefaults.standard.data(forKey: "cmp_state"),
              let v = try? JSONDecoder().decode(State.self, from: d) else { return State() }
        return v
    }()
    private var lastAt = Date.distantPast
    private var version = -1
    private var nextSample = 0.0
    private var step = 30.0

    func reset() {
        s = State(); version = -1; lastAt = .distantPast; nextSample = 0; step = 30
        UserDefaults.standard.removeObject(forKey: "cmp_state")
    }

    /// Po každé poloze, až po Nav.update. tripStart = začátek běžící jízdy, k té se výsledek uloží.
    func tick(_ nav: NavManager, pace: Double?, speed: Double, tripStart: Date?) {
        if !nav.active || s.done { return }
        let now = Date()
        let dt = now.timeIntervalSince(lastAt)
        lastAt = now
        if dt < 30 && speed >= 3 { s.moved += dt }
        let changed = version >= 0 && version != nav.version
        version = nav.version
        guard let v = pace, v > 0 else { return }
        let left = nav.flatLeftM
        // po přepočtu se plán posune o rozdíl trasy, objížďka není ztráta
        if changed, let p = s.plan, s.v0 > 0 { s.plan = p + (left - s.left) / (s.v0 / 3.6) }
        s.left = left
        if s.plan == nil { s.v0 = v; s.plan = s.moved + left / (v / 3.6) }
        s.diff = (s.plan ?? 0) - (s.moved + (nav.finished ? 0 : left / (v / 3.6)))
        if s.moved >= nextSample {
            s.samples.append(s.diff / 60)
            if s.samples.count > 240 { s.samples = s.samples.enumerated().filter { $0.offset % 2 == 0 }.map { $0.element }; step *= 2 }
            nextSample = s.moved + step
        }
        if nav.finished && s.moved > 60 {
            s.done = true
            s.samples.append(s.diff / 60)
            if let t = tripStart { Self.keep(s, t) }
        }
        if let d = try? JSONEncoder().encode(s) { UserDefaults.standard.set(d, forKey: "cmp_state") }
    }

    private static func key(_ t: Date) -> String { String(Int(t.timeIntervalSince1970)) }
    private static func all() -> [String: State] {
        guard let d = UserDefaults.standard.data(forKey: "cmp_hist"),
              let a = try? JSONDecoder().decode([String: State].self, from: d) else { return [:] }
        return a
    }
    private static func keep(_ st: State, _ t: Date) {
        var a = all()
        a[key(t)] = st
        if let d = try? JSONEncoder().encode(a) { UserDefaults.standard.set(d, forKey: "cmp_hist") }
    }
    static func saved(_ t: Date) -> State? { all()[key(t)] }

    static func hm(_ sec: Double) -> String {
        let m = Int((sec / 60).rounded())
        return String(format: "%d:%02d", m / 60, m % 60)
    }
}

private struct Experimental<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label("Zkušební funkce", systemImage: "testtube.2").font(.caption).foregroundColor(TH.muted)
            content
        }
        .padding(8)
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Color.gray.opacity(0.7), style: StrokeStyle(lineWidth: 1.5, dash: [5, 4])))
    }
}

/// Proužek během jízdy, ukáže se až od minuty rozdílu.
struct CompareStrip: View {
    let s: Compare.State
    var body: some View {
        if let p = s.plan, abs(s.diff) >= 60 {
            let ahead = s.diff > 0
            let c: Color = ahead ? .green : Color(red: 0.78, green: 0.52, blue: 0.1)
            Experimental {
                HStack {
                    Label("\(ahead ? "Náskok" : "Ztráta") \(Int((abs(s.diff) / 60).rounded())) min", systemImage: ahead ? "arrow.up" : "arrow.down")
                    Spacer()
                    Text("plán \(Compare.hm(p)) → \(Compare.hm(p - s.diff))")
                }
                .font(.subheadline.weight(.semibold)).foregroundColor(c)
                .padding(10)
                .background(RoundedRectangle(cornerRadius: 8).fill(c.opacity(0.16)))
            }
        }
    }
}

/// Shrnutí po dojezdu s průběhem náskoku.
struct CompareSummary: View {
    let s: Compare.State

    private func col(_ v: String, _ n: String, _ c: Color) -> some View {
        VStack(spacing: 1) {
            Text(v).font(.title2.bold()).monospacedDigit().foregroundColor(c)
            Text(n).font(.caption).foregroundColor(TH.muted)
        }
        .frame(maxWidth: .infinity)
    }

    var body: some View {
        if let p = s.plan {
            Experimental {
                HStack {
                    col(Compare.hm(p), "odhad na startu", .primary)
                    col(Compare.hm(s.moved), "skutečnost", s.moved <= p ? .green : Color(red: 0.78, green: 0.52, blue: 0.1))
                }
                Canvas { g, size in
                    let top = max(1, s.samples.map { abs($0) }.max() ?? 1)
                    let mid = size.height / 2
                    var zero = Path()
                    zero.move(to: CGPoint(x: 0, y: mid)); zero.addLine(to: CGPoint(x: size.width, y: mid))
                    g.stroke(zero, with: .color(.gray), style: StrokeStyle(lineWidth: 1, dash: [4, 4]))
                    var line = Path()
                    for (i, v) in s.samples.enumerated() {
                        let pt = CGPoint(x: size.width * CGFloat(i) / CGFloat(max(1, s.samples.count - 1)), y: mid - CGFloat(v / top) * (mid - 3))
                        if i == 0 { line.move(to: pt) } else { line.addLine(to: pt) }
                    }
                    g.stroke(line, with: .color(.green), lineWidth: 2.5)
                }
                .frame(height: 70)
                Text("Nahoře náskok, dole ztráta").font(.caption2).foregroundColor(TH.muted)
            }
        }
    }
}
