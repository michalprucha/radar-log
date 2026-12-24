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

    private func small(_ t: String, _ c: Color, _ fn: @escaping () -> Void) -> some View {
        Button(action: fn) {
            Text(t).font(.system(size: 14, weight: .bold)).foregroundColor(c)
                .frame(maxWidth: .infinity).frame(height: 42)
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(TH.border, lineWidth: 1))
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Button(action: onClose) {
                    Text("Zavřít").font(.system(size: 14, weight: .bold)).foregroundColor(TH.text)
                        .padding(.horizontal, 16).padding(.vertical, 10)
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(TH.border, lineWidth: 1))
                }
                Spacer()
                Button { importing = true } label: {
                    Text("Importovat GPX").font(.system(size: 14, weight: .bold)).foregroundColor(TH.green)
                        .padding(.horizontal, 16).padding(.vertical, 10)
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(TH.border, lineWidth: 1))
                }
            }
            Text("Moje trasy").font(.system(size: 24, weight: .bold)).foregroundColor(TH.text).padding(.top, 14)
            if let m = msg { Text(m).font(.system(size: 13)).foregroundColor(TH.muted).padding(.top, 4) }
            if plans.isEmpty {
                Text("Zatím nemáš žádné uložené trasy. V plánovači je ulož tlačítkem Uložit, nebo sem naimportuj GPX.")
                    .font(.system(size: 14)).foregroundColor(TH.muted).padding(.top, 14)
                Spacer()
            } else {
                ScrollView {
                    VStack(spacing: 10) {
                        ForEach(plans) { p in
                            VStack(alignment: .leading, spacing: 8) {
                                Text(p.name).font(.system(size: 17, weight: .bold)).foregroundColor(TH.text)
                                Text("\(km(p.lengthM)) km · ↑ \(Int(p.ascentM.rounded())) m").font(.system(size: 13)).foregroundColor(TH.muted)
                                HStack(spacing: 8) {
                                    small("Navigovat", TH.green) { onNavigate(p) }
                                    small("Upravit", TH.text) { onEdit(p) }
                                }
                                HStack(spacing: 8) {
                                    small("GPX", TH.text) {
                                        if let r = Plans.load(p) { share = gpxFileURL(p.name, r.pts) }
                                    }
                                    small("Smazat", TH.warn) { delete = p }
                                }
                            }
                            .padding(14)
                            .background(RoundedRectangle(cornerRadius: 16).fill(TH.panel))
                            .overlay(RoundedRectangle(cornerRadius: 16).stroke(TH.border, lineWidth: 1))
                        }
                    }
                    .padding(.top, 14)
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(TH.bg.ignoresSafeArea())
        .preferredColorScheme(.dark)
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
