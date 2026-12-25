import SwiftUI

struct TachoGauge: View {
    let speed: Double
    let has: Bool
    var body: some View {
        let v = min(max(has ? speed : 0, 0), 60)
        ZStack {
            Circle().trim(from: 0, to: 0.75)
                .stroke(Color(.systemFill), style: StrokeStyle(lineWidth: 18, lineCap: .round))
                .rotationEffect(.degrees(135))
            Circle().trim(from: 0, to: max(0.0001, 0.75 * v / 60))
                .stroke(TH.tint, style: StrokeStyle(lineWidth: 18, lineCap: .round))
                .rotationEffect(.degrees(135))
                .animation(.easeOut(duration: 0.9), value: v)
            ForEach(0..<7, id: \.self) { i in
                let a = (135 + 45 * Double(i)) * Double.pi / 180
                Text("\(i * 10)").font(.system(size: 13)).foregroundColor(TH.muted)
                    .offset(x: CGFloat(cos(a)) * 99, y: CGFloat(sin(a)) * 99)
            }
            VStack(spacing: -2) {
                Text(has ? "\(Int(speed.rounded()))" : "–")
                    .font(.system(size: 84, weight: .bold)).monospacedDigit()
                Text("km/h").foregroundColor(TH.muted)
            }
        }
        .frame(width: 252, height: 252)
    }
}

struct TachoTab: View {
    @EnvironmentObject var trip: TripManager
    var openSettings: () -> Void
    var tripTapped: () -> Void

    private func card(_ t: String, _ sym: String, _ c: Color, _ v: String, _ u: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Label(t, systemImage: sym).font(.subheadline.weight(.semibold)).foregroundColor(c)
                .lineLimit(1).minimumScaleFactor(0.7)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(v).font(.system(size: 28, weight: .bold)).monospacedDigit()
                Text(u).font(.system(size: 17, weight: .semibold)).foregroundColor(TH.muted)
            }
            .lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16).padding(.vertical, 13)
        .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(TH.panel))
    }

    private func note(_ has: Bool) -> String {
        if trip.active { return "Jízda běží" + (trip.tripBg ? " · GPS běží i na pozadí" : "") }
        return has ? "Jízda neběží · GPS jen pro rychloměr" : "Hledám GPS signál…"
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    let has = trip.hasFix
                    VStack(spacing: 10) {
                        VStack(spacing: 0) {
                            TachoGauge(speed: trip.speed, has: has)
                                .scaleEffect(0.85)
                                .frame(width: 214, height: 214)
                                .padding(.top, 14)
                            Text(note(has)).font(.footnote).foregroundColor(TH.muted)
                                .padding(.bottom, 12)
                        }
                        .frame(maxWidth: .infinity)
                        .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(TH.panel))
                        HStack(spacing: 10) {
                            card("Vzdálenost", "point.topleft.down.curvedto.point.bottomright.up", TH.tint, trip.kmText, "km")
                            card("Čas jízdy", "clock", TH.orange, trip.timeText, "")
                        }
                        HStack(spacing: 10) {
                            card("Průměr", "gauge.medium", TH.green, trip.avgKmh > 0 ? czNum(trip.avgKmh) : "–", "km/h")
                            card("Maximálka", "arrow.up.to.line", TH.green, trip.maxKmh > 0 ? "\(Int(trip.maxKmh.rounded()))" : "–", "km/h")
                        }
                        HStack(spacing: 10) {
                            card("Výška", "mountain.2", TH.violet, has ? (trip.altShown.map { "\(Int($0.rounded()))" } ?? "–") : "–", "m")
                            card("Nastoupáno", "arrow.up.right", TH.violet, "\(Int(trip.ascent.rounded()))", "m")
                        }
                        Button(trip.active ? "Ukončit jízdu" : "Začít jízdu", action: tripTapped)
                            .buttonStyle(trip.active ? PillStyle.stop : PillStyle(bg: Tile.green))
                            .padding(.top, 4)
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 16)
                }
            }
            .background(TH.bg.ignoresSafeArea())
            .navigationTitle("Tacho")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button(action: openSettings) { Image(systemName: "gearshape") }
                        .accessibilityLabel("Nastavení")
                }
            }
        }
    }
}
