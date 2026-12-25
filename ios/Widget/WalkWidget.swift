import SwiftUI
import WidgetKit

private struct Entry: TimelineEntry { let date: Date; let snapshot: WalkSnapshot }
private struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Entry { Entry(date: Date(), snapshot: .init(day:"",steps:3251,goal:6000)) }
    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
        completion(Entry(date: Date(), snapshot: WalkSnapshot.load(at: Date())))
    }
    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        let now=Date(), midnight=Calendar.current.dateInterval(of: .day, for: now)!.end
        let steps=WalkSnapshot.load(at: now)
        let reset=WalkSnapshot(day: WalkSnapshot.dateKey(midnight), steps: 0, goal: steps.goal)
        completion(Timeline(entries:[Entry(date:now,snapshot:steps),Entry(date:midnight,snapshot:reset)],policy:.after(midnight)))
    }
}
private struct Tile: View {
    let entry: Entry
    let purple=Color(red:0.87,green:0.78,blue:0.97)
    var body: some View {
        let s = entry.snapshot
        VStack(alignment:.leading, spacing:6) {
            Label("Steps today",systemImage:"figure.walk").font(.caption)
            Text(s.steps, format:.number).font(.system(size:32,weight:.bold,design:.rounded)).minimumScaleFactor(0.6)
            ProgressView(value:Double(min(s.steps,s.goal)),total:Double(max(1,s.goal))).tint(purple)
            Text("Goal \(s.goal.formatted())").font(.caption2)
        }.foregroundColor(.white).frame(maxWidth:.infinity,maxHeight:.infinity,alignment:.leading)
    }
}
@main
struct WalkWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind:"WalkWidget", provider:Provider()) { entry in
            if #available(iOSApplicationExtension 17.0, *) {
                Tile(entry:entry).containerBackground(Color(red:0.11,green:0.09,blue:0.14), for:.widget)
            } else {
                Tile(entry:entry).padding().background(Color(red:0.11,green:0.09,blue:0.14))
            }
        }.configurationDisplayName("YHWH Health").description("Daily steps and progress toward your goal.")
         .supportedFamilies([.systemSmall,.systemMedium])
    }
}
