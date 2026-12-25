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
                    Image(systemName: s.symbol).font(.system(size: 30, weight: .bold)).foregroundColor(s.color)
                }
                DynamicIslandExpandedRegion(.center) {
                    VStack(spacing: 2) {
                        Text(s.title).font(.headline).lineLimit(1)
                        Text(s.sub).font(.caption).foregroundColor(.secondary).lineLimit(1)
                    }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(s.short).font(.title2.bold()).monospacedDigit().foregroundColor(s.color)
                }
            } compactLeading: {
                Image(systemName: s.symbol).foregroundColor(s.color)
            } compactTrailing: {
                Text(s.short).font(.headline).monospacedDigit().foregroundColor(s.color)
            } minimal: {
                Image(systemName: s.symbol).foregroundColor(s.color)
            }
        }
    }
}
