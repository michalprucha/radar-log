import SwiftUI

/// Hláška o počítání trasy nahoře nad mapou. Ukáže se až po chvíli, ať u rychlého výpočtu neproblikne.
struct CalcCard: View {
    var color = Color(red: 0, green: 70 / 255, blue: 138 / 255)
    var sub: String? = nil
    var delay: UInt64 = 500_000_000
    @State private var shown = false
    @State private var slow = false

    var body: some View {
        HStack(spacing: 16) {
            ProgressView().tint(.white).scaleEffect(1.5).frame(width: 36, height: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(slow ? "Pořád počítám…" : "Počítám trasu…").font(.title3.bold())
                if let s = slow ? "Slabý signál, chvíli to potrvá" : sub {
                    Text(s).font(.subheadline).fixedSize(horizontal: false, vertical: true)
                }
            }
            Spacer(minLength: 0)
        }
        .foregroundColor(.white)
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 28, style: .continuous).fill(color))
        .shadow(color: .black.opacity(0.3), radius: 8, y: 4)
        .opacity(shown ? 1 : 0)
        .allowsHitTesting(shown)
        .task {
            try? await Task.sleep(nanoseconds: delay)
            if Task.isCancelled { return }
            shown = true
            try? await Task.sleep(nanoseconds: 10_000_000_000 - delay)
            if Task.isCancelled { return }
            slow = true
        }
    }
}
