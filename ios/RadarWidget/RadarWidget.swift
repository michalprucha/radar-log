import SwiftUI
import WidgetKit
import ActivityKit

@main
struct RadarWidgetBundle: WidgetBundle {
    var body: some Widget { RadarLiveActivity() }
}

struct RadarLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RadarAttributes.self) { ctx in
            let s = ctx.state.shown(ctx.isStale)
            RadarLiveCard(s: s)
                .activityBackgroundTint(s.mode == 2 ? Color(red: 0.77, green: 0, blue: 0.06) : Color.black.opacity(0.75))
                .activitySystemActionForegroundColor(.white)
        } dynamicIsland: { ctx in
            let s = ctx.state.shown(ctx.isStale)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image(systemName: s.islandSymbol).font(.system(size: 30, weight: .bold)).foregroundColor(s.islandColor)
                }
                DynamicIslandExpandedRegion(.center) {
                    VStack(spacing: 2) {
                        Text(s.mode == 2 || s.nav == 0 ? s.title : (s.nav == 1 ? s.turnText : s.navLine)).font(.headline).lineLimit(1)
                        Text(s.mode == 2 ? (s.nav > 0 ? s.navLine : s.sub) : (s.nav > 0 ? "do cíle \(s.toGo) km" : (s.trip ? "Jízda · \(s.time)" : s.sub)))
                            .font(.caption).foregroundColor(.secondary).lineLimit(1)
                    }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(s.islandShort).font(.title2.bold()).monospacedDigit().foregroundColor(s.islandColor)
                }
            } compactLeading: {
                Image(systemName: s.islandSymbol).foregroundColor(s.islandColor)
            } compactTrailing: {
                Text(s.islandShort).font(.headline).monospacedDigit().foregroundColor(s.islandColor)
            } minimal: {
                Image(systemName: s.islandSymbol).foregroundColor(s.islandColor)
            }
        }
    }
}
