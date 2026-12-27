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

    func placeholder(in context: Context) -> WidgetMoment {
        WidgetMoment(date: .now, layout: WidgetLayout(context.family, context.displaySize, list: nil))
    }

    func getSnapshot(in context: Context, completion: @escaping (WidgetMoment) -> Void) {
        Task { completion(await draw(WidgetSource(), at: .now, step: 0, in: context)) }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<WidgetMoment>) -> Void) {
        Task {
            let started = Date()
            let source = WidgetSource()
            let step = WidgetMemory(context.family).step
            var date = Date.now
            var moments: [WidgetMoment] = []
            if step > 0 {
                moments.append(await draw(source, at: date, step: step, in: context))
                // The widget returns to now when they stop using it.
                date += WidgetMemory.lookAhead
            }
            // After a tap on an arrow they are waiting, so only what comes right after it is drawn too.
            for _ in 0..<(step > 0 ? 1 : Self.moments) {
                let moment = await draw(source, at: date, step: 0, in: context)
                moments.append(moment)
                date = max(moment.content?.nextChange ?? date + 15 * 60, date + 60)
            }
            NSLog("DSW made \(moments.map { "\($0.date) step \($0.content?.step ?? -1) list \($0.layout.list)" }) in \(Date().timeIntervalSince(started))")
            completion(Timeline(entries: moments, policy: .after(date)))
        }
    }

    private func draw(_ source: WidgetSource, at date: Date, step: Int, in context: Context) async -> WidgetMoment {
        let memory = WidgetMemory(context.family)
        let layout = WidgetLayout(context.family, context.displaySize, list: memory.list)
        let filter = memory.filter
        let scale = await MainActor.run { min(UIScreen.main.scale, 3) }
        let size = layout.forDrawing(fontScale: UIFontMetrics(forTextStyle: .body).scaledValue(for: 1), scale: scale)
        do {
            let content = try await source.content(at: date, filter: filter, step: Int32(step), size: size)
            return WidgetMoment(date: date, layout: layout, filter: filter, content: content)
        } catch {
            NSLog("Drawing the widget failed: \(error)")
            return WidgetMoment(date: date, layout: layout, filter: filter)
        }
    }
}
