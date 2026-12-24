import SwiftUI

/// Vzhled aplikace: 0 tmavý (výchozí), 1 světlý, 2 podle telefonu.
func applyLook(_ v: Int) {
    let s: UIUserInterfaceStyle = v == 1 ? .light : (v == 2 ? .unspecified : .dark)
    for sc in UIApplication.shared.connectedScenes {
        guard let ws = sc as? UIWindowScene else { continue }
        for w in ws.windows { w.overrideUserInterfaceStyle = s }
    }
}

private func dyn(_ l: (Double, Double, Double), _ d: (Double, Double, Double)) -> Color {
    Color(UIColor { t in
        let c = t.userInterfaceStyle == .dark ? d : l
        return UIColor(red: c.0 / 255, green: c.1 / 255, blue: c.2 / 255, alpha: 1)
    })
}

enum TH {
    static let bg = Color(.systemGroupedBackground)
    static let panel = Color(.secondarySystemGroupedBackground)
    static let text = Color.primary
    static let muted = dyn((106, 106, 112), (161, 161, 168))
    static let border = Color(.separator)
    static let tint = dyn((0, 113, 227), (77, 163, 255))
    static let fill = dyn((0, 113, 227), (10, 106, 224))        // plné modré tlačítko s bílým textem
    static let green = dyn((30, 123, 52), (48, 209, 88))
    static let greenSoft = dyn((52, 199, 89), (48, 209, 88))
    static let orange = dyn((178, 80, 0), (255, 159, 10))
    static let warn = dyn((215, 0, 21), (255, 105, 97))
    static let red = Color(red: 215 / 255, green: 0, blue: 21 / 255)
    static let alert = Color(red: 197 / 255, green: 0, blue: 15 / 255)
    static let violet = dyn((137, 68, 171), (191, 130, 230))
}

extension View {
    /// Průsvitné sklo: iOS 26 pravé, starší systém rozmazaný materiál.
    @ViewBuilder func glass<S: Shape>(_ s: S) -> some View {
        if #available(iOS 26.0, *) {
            self.glassEffect(.regular, in: s)
        } else {
            self.background(s.fill(.regularMaterial)).shadow(color: .black.opacity(0.18), radius: 10, y: 4)
        }
    }

    /// Panel nad mapou: sklo s podkladem, aby byl text čitelný i na slunci.
    @ViewBuilder func glassPanel(_ r: CGFloat = 30) -> some View {
        let s = RoundedRectangle(cornerRadius: r, style: .continuous)
        if #available(iOS 26.0, *) {
            self.background(s.fill(Color(.systemBackground).opacity(0.72))).glassEffect(.regular, in: s)
        } else {
            self.background(s.fill(.thickMaterial)).shadow(color: .black.opacity(0.2), radius: 12, y: 4)
        }
    }
}

/// Velké tlačítko ve tvaru kapsle.
struct PillStyle: ButtonStyle {
    var bg: Color
    var fg: Color = .white
    var height: CGFloat = 52
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .lineLimit(1)
            .minimumScaleFactor(0.75)
            .foregroundColor(fg)
            .padding(.horizontal, 10)
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .background(Capsule().fill(bg))
            .contentShape(Capsule())
            .opacity(configuration.isPressed ? 0.6 : 1)
    }
}

extension PillStyle {
    static var primary: PillStyle { PillStyle(bg: TH.fill) }
    static var gray: PillStyle { PillStyle(bg: Color(.tertiarySystemFill), fg: .primary) }
    static var go: PillStyle { PillStyle(bg: TH.greenSoft.opacity(0.22), fg: TH.green) }
    static var stop: PillStyle { PillStyle(bg: TH.red) }
}

/// Kulaté skleněné tlačítko nad mapou.
struct RoundButton: View {
    let symbol: String
    let label: String
    var color: Color = .primary
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 19, weight: .medium))
                .foregroundColor(color)
                .frame(width: 48, height: 48)
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .glass(Circle())
        .accessibilityLabel(label)
    }
}

/// Barevná ikonka v řádku jako v Nastavení iPhonu.
struct IconTile: View {
    let symbol: String
    let color: Color
    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 16, weight: .semibold))
            .foregroundColor(.white)
            .frame(width: 30, height: 30)
            .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(color))
    }
}

struct RowLabel: View {
    let title: String
    let symbol: String
    let color: Color
    var body: some View {
        HStack(spacing: 12) {
            IconTile(symbol: symbol, color: color)
            Text(title).foregroundColor(.primary)
        }
    }
}

enum Tile {
    static let blue = Color(red: 0, green: 113 / 255, blue: 227 / 255)
    static let orange = Color(red: 201 / 255, green: 52 / 255, blue: 0)
    static let green = Color(red: 36 / 255, green: 138 / 255, blue: 61 / 255)
    static let red = Color(red: 215 / 255, green: 0, blue: 21 / 255)
    static let violet = Color(red: 88 / 255, green: 86 / 255, blue: 214 / 255)
    static let gray = Color(red: 106 / 255, green: 106 / 255, blue: 112 / 255)
}

func czNum(_ v: Double) -> String { String(format: "%.1f", v).replacingOccurrences(of: ".", with: ",") }

func appExpiry() -> Date? {
    guard let path = Bundle.main.path(forResource: "embedded", ofType: "mobileprovision"),
          let data = try? Data(contentsOf: URL(fileURLWithPath: path)),
          let text = String(data: data, encoding: .isoLatin1),
          let a = text.range(of: "<?xml"),
          let b = text.range(of: "</plist>") else { return nil }
    let xml = String(text[a.lowerBound..<b.upperBound])
    guard let xd = xml.data(using: .isoLatin1),
          let obj = try? PropertyListSerialization.propertyList(from: xd, options: [], format: nil),
          let dict = obj as? [String: Any] else { return nil }
    return dict["ExpirationDate"] as? Date
}

struct ExpiryView: View {
    var body: some View {
        if let exp = appExpiry() {
            TimelineView(.periodic(from: Date(), by: 60)) { ctx in
                let left = exp.timeIntervalSince(ctx.date)
                let low = left < 24 * 3600
                Text(left <= 0 ? "Platnost aplikace vypršela" : "Aplikace platí ještě \(Int(left) / 86400) d \(Int(left) % 86400 / 3600) h \(Int(left) % 3600 / 60) min")
                    .fontWeight(low ? .bold : .regular)
                    .foregroundColor(low ? TH.warn : TH.muted)
            }
        }
    }
}
