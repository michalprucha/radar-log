import SwiftUI
import CoreLocation

/// Malý náčrt trasy; body se čtou jednou a drží v paměti.
struct RouteThumb: View {
    let id: UUID
    @State private var pts: [CGPoint] = []
    private static var cache: [UUID: [CGPoint]] = [:]

    nonisolated private static func load(_ id: UUID) -> [CGPoint] {
        let r = TripManager.readRoute(TripManager.routeURL(id))
        guard r.count >= 2 else { return [] }
        let k = cos(r[0].latitude * .pi / 180)
        let step = max(1, r.count / 60)
        var p: [CGPoint] = []
        for i in stride(from: 0, to: r.count, by: step) { p.append(CGPoint(x: r[i].longitude * k, y: -r[i].latitude)) }
        p.append(CGPoint(x: r[r.count - 1].longitude * k, y: -r[r.count - 1].latitude))
        let x0 = p.map { $0.x }.min()!, x1 = p.map { $0.x }.max()!
        let y0 = p.map { $0.y }.min()!, y1 = p.map { $0.y }.max()!
        let s = max(x1 - x0, y1 - y0, 1e-6)
        return p.map { CGPoint(x: 0.5 + ($0.x - (x0 + x1) / 2) / s, y: 0.5 + ($0.y - (y0 + y1) / 2) / s) }
    }

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 14, style: .continuous).fill(TH.greenSoft.opacity(0.16))
            if pts.isEmpty {
                Image(systemName: "bicycle").foregroundColor(TH.muted)
            } else {
                Path { p in p.addLines(pts.map { CGPoint(x: 9 + $0.x * 38, y: 9 + $0.y * 38) }) }
                    .stroke(TH.tint, style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))
            }
        }
        .frame(width: 56, height: 56)
        .accessibilityHidden(true)
        .task(id: id) {
            if let c = RouteThumb.cache[id] { pts = c; return }
            let i = id
            let r = await Task.detached(priority: .utility) { RouteThumb.load(i) }.value
            RouteThumb.cache[i] = r
            pts = r
        }
    }
}

private struct MonthGroup: Identifiable {
    let id: String
    var items: [TripRecord]
}

private func czDate(_ d: Date, _ f: String) -> String {
    let df = DateFormatter()
    df.locale = Locale(identifier: "cs_CZ")
    df.dateFormat = f
    let s = df.string(from: d)
    return s.prefix(1).uppercased() + s.dropFirst()
}

private func dayText(_ d: Date) -> String {
    let c = Calendar.current
    if c.isDateInToday(d) { return "Dnes, " + czDate(d, "H:mm") }
    if c.isDateInYesterday(d) { return "Včera, " + czDate(d, "H:mm") }
    return czDate(d, "EEEE d. M., H:mm")
}

struct TripsTab: View {
    @EnvironmentObject var trip: TripManager
    var openTacho: () -> Void
    @State private var toDelete: UUID? = nil

    private var groups: [MonthGroup] {
        var out: [MonthGroup] = []
        let year = Calendar.current.component(.year, from: Date())
        for t in trip.history {
            let same = Calendar.current.component(.year, from: t.date) == year
            let k = czDate(t.date, same ? "LLLL" : "LLLL yyyy")
            if let i = out.firstIndex(where: { $0.id == k }) { out[i].items.append(t) }
            else { out.append(MonthGroup(id: k, items: [t])) }
        }
        return out
    }

    private func total(_ v: String, _ n: String) -> some View {
        VStack(spacing: 2) {
            Text(v).font(.system(size: 26, weight: .bold)).lineLimit(1).minimumScaleFactor(0.6)
            Text(n).font(.subheadline).foregroundColor(TH.muted)
        }
        .frame(maxWidth: .infinity)
    }

    private func row(_ t: TripRecord) -> some View {
        HStack(spacing: 12) {
            RouteThumb(id: t.id)
            VStack(alignment: .leading, spacing: 2) {
                Text("\(czNum(t.km)) km").font(.headline)
                Group {
                    Text(dayText(t.date))
                    Text("\(TripManager.fmt(t.moving)) · Ø \(czNum(t.avg)) km/h · \(t.warns)× varování")
                }
                .font(.subheadline).foregroundColor(TH.muted).lineLimit(1).minimumScaleFactor(0.8)
            }
        }
        .padding(.vertical, 2)
    }

    var body: some View {
        NavigationStack {
            List {
                if trip.active { TripBanner(action: openTacho) }
                if trip.history.isEmpty {
                    Section {
                        VStack(spacing: 10) {
                            Image(systemName: "bicycle").font(.system(size: 44)).foregroundColor(TH.muted)
                            Text("Zatím žádné jízdy").font(.title3.bold())
                            Text("Po ukončení jízdy se tu objeví souhrn.").foregroundColor(TH.muted)
                        }
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 30)
                    }
                } else {
                    Section {
                        HStack(spacing: 0) {
                            total("\(trip.history.count)", "jízd")
                            total(czNum(trip.history.reduce(0) { $0 + $1.km }), "km celkem")
                            total("\(trip.history.reduce(0) { $0 + $1.warns })", "varování")
                        }
                        .padding(.vertical, 6)
                    }
                    ForEach(groups) { g in
                        Section(g.id) {
                            ForEach(g.items) { t in
                                NavigationLink { TripDetail(trip0: t) } label: { row(t) }
                                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                                        Button("Smazat") { toDelete = t.id }.tint(.red)
                                    }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Jízdy")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    if !trip.history.isEmpty {
                        ShareLink(item: trip.csv, subject: Text("Jízdy z radaru")) { Image(systemName: "square.and.arrow.up") }
                            .accessibilityLabel("Exportovat jízdy (CSV)")
                    }
                }
            }
            .alert("Smazat jízdu?", isPresented: Binding(get: { toDelete != nil }, set: { if !$0 { toDelete = nil } })) {
                Button("Smazat", role: .destructive) { if let id = toDelete { trip.deleteTrip(id) }; toDelete = nil }
                Button("Zrušit", role: .cancel) { toDelete = nil }
            }
        }
    }
}

struct TripDetail: View {
    @EnvironmentObject var trip: TripManager
    @Environment(\.dismiss) private var dismiss
    let trip0: TripRecord
    @AppStorage("planCmp") private var planCmp = true
    @State private var gpx: URL? = nil
    @State private var ask = false

    private func line(_ t: String, _ v: String) -> some View {
        HStack { Text(t); Spacer(); Text(v).foregroundColor(TH.muted).monospacedDigit() }
    }

    var body: some View {
        VStack(spacing: 0) {
            if trip.hasRoute(trip0.id) {
                RouteMap(points: TripManager.readRoute(TripManager.routeURL(trip0.id)))
                    .frame(height: UIScreen.main.bounds.height * 0.4)
            }
            List {
                Section {
                    line("Vzdálenost", "\(czNum(trip0.km)) km")
                    line("Čas v pohybu", TripManager.fmt(trip0.moving))
                    line("Průměrná rychlost", "\(czNum(trip0.avg)) km/h")
                    line("Maximální rychlost", "\(Int(trip0.maxKmh.rounded())) km/h")
                    line("Nastoupáno", "\(Int(trip0.ascent.rounded())) m")
                    line("Varování před autem", "\(trip0.warns)×")
                }
                if planCmp, let c = Compare.saved(trip0.date) {
                    Section { CompareSummary(s: c) }
                }
                Section {
                    if let u = gpx { ShareLink(item: u) { Text("Exportovat GPX") } }
                    Button(role: .destructive) { ask = true } label: { Text("Smazat jízdu").foregroundColor(TH.warn) }
                }
            }
        }
        .background(TH.bg.ignoresSafeArea())
        .navigationTitle(dayText(trip0.date))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if gpx == nil && trip.hasRoute(trip0.id) { gpx = trip.gpxFile(trip0) } }
        .alert("Smazat jízdu?", isPresented: $ask) {
            Button("Smazat", role: .destructive) { dismiss(); trip.deleteTrip(trip0.id) }
            Button("Zrušit", role: .cancel) {}
        }
    }
}
