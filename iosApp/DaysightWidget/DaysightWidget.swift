import Shared
import SwiftUI
import WidgetKit

@main
struct DaysightWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "upcoming", provider: Provider()) { moment in
            WidgetView(moment: moment).containerBackground(for: .widget) { WidgetBackground(theme: moment.content?.theme) }
        }
        .configurationDisplayName("widget_name")
        .description("widget_description")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
        // The timeline goes all the way to the edges.
        .contentMarginsDisabled()
    }
}

struct Provider: TimelineProvider {
    /// iOS asks for the next ones after these, which happens only so many times a day.
    private static let moments = 4

    /// Shared by all widgets, and kept as long as iOS lets the process live.
    private static let source = WidgetSource()

    func placeholder(in context: Context) -> WidgetMoment {
        WidgetMoment(date: .now, layout: WidgetLayout(context.family, context.displaySize, list: nil))
    }

    func getSnapshot(in context: Context, completion: @escaping (WidgetMoment) -> Void) {
        Task { completion(await draw(at: .now, step: 0, in: context)) }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<WidgetMoment>) -> Void) {
        Task {
            if let drawn = WidgetMemory(context.family).lookingAheadFrom {
                completion(await lookAhead(from: drawn, in: context))
                return
            }
            var date = Date.now
            var moments: [WidgetMoment] = []
            for _ in 0..<Self.moments {
                let moment = await draw(at: date, step: 0, in: context)
                moments.append(moment)
                date = max(moment.content?.nextChange ?? date + 15 * 60, date + 60)
            }
            WidgetMemory(context.family).drawn = moments.map(\.date)
            completion(Timeline(entries: moments, policy: .after(date)))
            Self.source.cleanUp()
        }
    }

    /// After a tap on an arrow they are waiting. So this shows the same moment as before the tap, of which nearly
    /// everything is there already. Its pictures are then also exactly the same, so iOS only has to slide them.
    private func lookAhead(from drawn: Date, in context: Context) async -> Timeline<WidgetMoment> {
        let now = Date.now
        // The widget returns to now when they stop using it.
        let end = now + WidgetMemory.lookAhead
        let moments = [
            await draw(at: drawn, step: WidgetMemory(context.family).step, in: context, shownFrom: now),
            await draw(at: drawn, step: 0, in: context, shownFrom: end),
        ]
        return Timeline(entries: moments, policy: .after(max(moments[1].content?.nextChange ?? end, end + 60)))
    }

    /// With `shownFrom`, this moment was drawn before and is shown again.
    private func draw(at date: Date, step: Int, in context: Context, shownFrom: Date? = nil) async -> WidgetMoment {
        let memory = WidgetMemory(context.family)
        let layout = WidgetLayout(context.family, context.displaySize, list: memory.list)
        let filter = memory.filter
        let scale = await MainActor.run { min(UIScreen.main.scale, 3) }
        let size = layout.forDrawing(fontScale: UIFontMetrics(forTextStyle: .body).scaledValue(for: 1), scale: scale)
        do {
            let content = try await Self.source.content(
                at: date, filter: filter, step: Int32(step), size: size, again: shownFrom != nil
            )
            return WidgetMoment(date: shownFrom ?? date, layout: layout, filter: filter, content: content)
        } catch {
            NSLog("Drawing the widget failed: \(error)")
            return WidgetMoment(date: shownFrom ?? date, layout: layout, filter: filter)
        }
    }
}
