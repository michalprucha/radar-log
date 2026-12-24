import SwiftUI
import UniformTypeIdentifiers

struct RoutesView: View {
    var onClose: () -> Void
    var onNavigate: (Plan) -> Void
    var onEdit: (Plan) -> Void
    @State private var plans: [Plan] = Plans.list()
    @State private var delete: Plan? = nil
    @State private var importing = false
    @State private var share: URL? = nil
    @State private var msg: String? = nil

    private func km(_ m: Double) -> String { String(format: "%.1f", m / 1000).replacingOccurrences(of: ".", with: ",") }

    private func export(_ p: Plan) { if let r = Plans.load(p) { share = gpxFileURL(p.name, r.pts) } }

    private func row(_ p: Plan) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(p.name).font(.headline)
                Text("\(km(p.lengthM)) km · ↑ \(Int(p.ascentM.rounded())) m").font(.subheadline).foregroundColor(TH.muted)
            }
            Spacer(minLength: 4)
            Button("Jet") { onNavigate(p) }
                .font(.headline).foregroundColor(.white)
                .padding(.horizontal, 16).padding(.vertical, 8)
                .background(Capsule().fill(TH.fill))
                .buttonStyle(.borderless)
                .accessibilityLabel("Navigovat")
            Menu {
                Button { onEdit(p) } label: { Label("Upravit", systemImage: "pencil") }
                Button { export(p) } label: { Label("Exportovat GPX", systemImage: "square.and.arrow.up") }
                Button(role: .destructive) { delete = p } label: { Label("Smazat", systemImage: "trash") }
            } label: {
                Image(systemName: "ellipsis.circle").font(.title2).foregroundColor(TH.tint).frame(width: 36, height: 40)
            }
            .accessibilityLabel("Další možnosti")
        }
        .padding(.vertical, 4)
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            Button("Smazat") { delete = p }.tint(.red)
        }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    if plans.isEmpty {
                        Text("Zatím nemáš žádné uložené trasy. V plánovači je ulož tlačítkem Uložit, nebo sem naimportuj GPX.")
                            .foregroundColor(TH.muted)
                    }
                    ForEach(plans) { p in row(p) }
                } footer: {
                    if let m = msg { Text(m) }
                }
                Section {
                    Button { importing = true } label: { Label("Importovat GPX", systemImage: "square.and.arrow.down") }
                }
            }
            .navigationTitle("Moje trasy")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Hotovo") { onClose() } } }
        }
        .tint(TH.tint)
        .alert("Smazat trasu?", isPresented: Binding(get: { delete != nil }, set: { if !$0 { delete = nil } })) {
            Button("Smazat", role: .destructive) { if let d = delete { Plans.delete(d); plans = Plans.list() }; delete = nil }
            Button("Zrušit", role: .cancel) { delete = nil }
        } message: { Text(delete?.name ?? "") }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.xml, .data, .item], allowsMultipleSelection: false) { res in
            guard case .success(let urls) = res, let u = urls.first else { return }
            let ok = u.startAccessingSecurityScopedResource()
            defer { if ok { u.stopAccessingSecurityScopedResource() } }
            guard let d = try? Data(contentsOf: u), let (nm, pts) = Plans.parseGpx(d) else { msg = "Soubor se nepodařilo přečíst jako GPX."; return }
            Plans.save(name: nm, pts: pts, cls: [Int](repeating: 3, count: pts.count), profile: "gravel", fallback: "trekking")
            plans = Plans.list()
            msg = "Importováno: \(nm)"
        }
        .sheet(item: Binding(get: { share.map { ShareItem(url: $0) } }, set: { if $0 == nil { share = nil } })) { s in
            ShareSheet(url: s.url)
        }
    }
}
