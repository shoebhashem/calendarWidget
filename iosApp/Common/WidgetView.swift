import AppIntents
import Shared
import SwiftUI
import WidgetKit

/// The widget at one moment.
struct WidgetMoment: TimelineEntry {
    let date: Date
    let layout: WidgetLayout
    var filter: EntryFilter = .all
    /// Nil while iOS shows a placeholder.
    var content: WidgetContent?
}

/// What fits in a widget of this size.
struct WidgetLayout {
    static let barHeight = 48.0
    static let rowHeight = 43.0

    let family: WidgetFamily
    let size: CGSize
    let list: Bool

    init(_ family: WidgetFamily, _ size: CGSize, list: Bool?) {
        self.family = family
        self.size = size
        self.list = family != .systemSmall && (list ?? (family == .systemLarge))
    }

    var small: Bool { family == .systemSmall }

    /// The medium widget is too low for both, so there the list takes the place of the timeline.
    var skyHeight: Double {
        switch family {
        case .systemLarge: size.height - Self.barHeight - (list ? 2 * Self.rowHeight + 4 : 0)
        default: list ? 0 : size.height
        }
    }

    /// The bar with the arrows below the timeline.
    var bar: Bool { skyHeight < size.height }
    var headerHeight: Double { family == .systemMedium ? 52 : 60 }

    var rows: Int {
        guard list else { return 0 }
        return Int((size.height - skyHeight - Self.barHeight) / Self.rowHeight)
    }

    func forDrawing(fontScale: Double, scale: Double) -> WidgetSize {
        WidgetSize(
            width: size.width, skyHeight: skyHeight, headerHeight: headerHeight, showsEvents: !small,
            rows: Int32(rows), fontScale: fontScale, scale: scale
        )
    }
}

/// Below the bar and the list. The sky has its own.
struct WidgetBackground: View {
    @Environment(\.colorScheme) private var scheme
    let theme: ThemeItem?

    var body: some View {
        ThemeColors(theme ?? ThemeItem.companion.named(name: nil), scheme).background
    }
}

struct WidgetView: View {
    @Environment(\.colorScheme) private var scheme
    let moment: WidgetMoment

    var body: some View {
        if let content = moment.content {
            WidgetBody(moment: moment, layout: moment.layout, content: content, colors: ThemeColors(content.theme, scheme))
                .frame(width: moment.layout.size.width, height: moment.layout.size.height)
                // The widget has a fixed size, so its text can only grow a little.
                .dynamicTypeSize(.xSmall ... .xLarge)
        }
    }
}

private struct WidgetBody: View {
    let moment: WidgetMoment
    let layout: WidgetLayout
    let content: WidgetContent
    let colors: ThemeColors

    private var family: String { layout.family.description }

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            VStack(spacing: 0) {
                if layout.skyHeight > 0 {
                    sky.frame(height: layout.skyHeight).clipped()
                }
                if layout.bar {
                    bar.frame(height: WidgetLayout.barHeight)
                }
                if layout.list {
                    rows
                    Spacer(minLength: 0)
                }
            }
            // In the corner that a thumb reaches most easily.
            AddButton(
                size: layout.small || layout.bar && !layout.list ? 40 : 46,
                color: layout.bar ? colors.primary : .white,
                icon: layout.bar ? colors.background : Color(content.theme.primary),
                opensWithLink: !layout.small
            )
            .padding(layout.bar && !layout.list ? 4 : 10)
        }
        .widgetURL(content.next.map { AppLink.entry($0.id) } ?? AppLink.add)
    }

    // The timeline

    private var sky: some View {
        ZStack(alignment: .topLeading) {
            Color(content.theme.night)
            ForEach(content.pieces, id: \.index) { piece in
                if let image = UIImage(data: piece.jpeg) {
                    Image(uiImage: image).resizable().inFullColor()
                        .frame(width: piece.width, height: layout.skyHeight)
                        .offset(x: piece.left)
                        .transition(.identity)
                }
            }
            .animation(.easeInOut(duration: 0.4), value: content.step)
            .accessibilityHidden(true)
            ForEach(content.cards, id: \.self) { card in
                Link(destination: AppLink.entry(card.entryId)) {
                    // Links only react where something is drawn.
                    Color.white.opacity(0.001)
                }
                .frame(width: card.width, height: card.height)
                .offset(x: card.left, y: card.top)
                .accessibilityLabel(card.label)
            }
            header.padding(EdgeInsets(top: 9, leading: 16, bottom: 0, trailing: 10))
            // TEMPORARY: plain timers to compare with.
            if let start = content.next?.startsSoon, start > moment.date, layout.family == .systemLarge {
                VStack(alignment: .leading, spacing: 0) {
                    Text(start, style: .timer)
                    Text(timerInterval: moment.date...start, countsDown: true)
                    Text(start, style: .timer).figtree(17, weight: 800)
                }
                .font(.system(size: 17)).foregroundStyle(.yellow).frame(width: 130, alignment: .leading).offset(x: 200, y: 6)
            }
        }
    }

    private var header: some View {
        HStack(alignment: .top, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                if let next = content.next {
                    countdown(next).figtree(layout.family == .systemLarge ? 28 : 24, weight: 800)
                    HStack(spacing: 5) {
                        Icon(next.icon, size: 16)
                        // The date is on the timeline, except where there is no room for that.
                        Text(layout.small ? next.title : "\(next.title) · \(next.shortDay)").figtree(14, weight: 700)
                    }
                } else {
                    Text(tr("widget_empty")).figtree(14)
                }
            }
            .lineLimit(content.next == nil ? 3 : 1)
            .foregroundStyle(.white)
            Spacer(minLength: 8)
            if layout.family == .systemMedium {
                // So low that the top is within reach too.
                Arrow(by: -1, content: content, family: family, size: 38, onSky: true, colors: colors)
                Spacer().frame(width: 22)
                Arrow(by: 1, content: content, family: family, size: 38, onSky: true, colors: colors)
                Spacer().frame(width: 12)
                Button(intent: ShowList(family: family, show: true)) {
                    RoundIcon("ic_down", size: 38, color: .white, background: .black.opacity(0.25))
                }
                .accessibilityLabel(tr("widget_show_list"))
            }
        }
        .buttonStyle(.plain)
    }

    /// Ticks by itself during the last day.
    @ViewBuilder private func countdown(_ entry: EntryItem) -> some View {
        if let start = entry.startsSoon, start > moment.date {
            Text(timerInterval: moment.date...start, countsDown: true).monospacedDigit().multilineTextAlignment(.leading)
        } else {
            Text(entry.countdown).minimumScaleFactor(0.7)
        }
    }

    // The bar and the list

    private var bar: some View {
        HStack(spacing: 0) {
            Group {
                if layout.list {
                    Button(intent: NextFilter(family: family)) {
                        Text(tr(moment.filter.label)).figtree(13, weight: 600).lineLimit(1)
                            .foregroundStyle(colors.onChip)
                            .padding(.horizontal, 14)
                            .frame(height: 32)
                            .background(colors.chip, in: Capsule())
                    }
                    .accessibilityLabel(tr("widget_filter_description", tr(moment.filter.label)))
                } else {
                    listButton("ic_down", "widget_show_list", show: true)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if layout.skyHeight > 0 {
                Arrow(by: -1, content: content, family: family, size: 44, onSky: false, colors: colors)
                // Keeps a thumb from hitting the wrong arrow.
                Spacer().frame(width: 40)
                Arrow(by: 1, content: content, family: family, size: 44, onSky: false, colors: colors)
            } else {
                Text(tr("widget_list_title")).figtree(15, weight: 700).foregroundStyle(colors.text)
            }
            Group {
                if layout.list {
                    listButton("ic_up", "widget_hide_list", show: false)
                } else {
                    Color.clear
                }
            }
            .frame(maxWidth: .infinity, alignment: .trailing)
        }
        .buttonStyle(.plain)
        .padding(.horizontal, 12)
    }

    private func listButton(_ icon: String, _ label: String, show: Bool) -> some View {
        Button(intent: ShowList(family: family, show: show)) {
            RoundIcon(icon, size: 42, color: colors.muted, background: .clear)
        }
        .accessibilityLabel(tr(label))
    }

    private var rows: some View {
        ForEach(content.rows, id: \.id) { entry in
            Link(destination: AppLink.entry(entry.id)) {
                HStack(spacing: 10) {
                    CountdownTile(entry: entry, width: 54, height: 38, size: 17)
                    VStack(alignment: .leading, spacing: 0) {
                        HStack(spacing: 5) {
                            Icon(entry.icon, size: 16)
                            Text(entry.title).figtree(15, weight: 700)
                        }
                        .foregroundStyle(colors.text)
                        Text(entry.dayAndDetails).figtree(12).minimumScaleFactor(0.85).foregroundStyle(colors.muted)
                    }
                    .lineLimit(1)
                    Spacer(minLength: 0)
                }
                .frame(height: WidgetLayout.rowHeight)
                // The add button lies over the right side of the last one.
                .padding(EdgeInsets(top: 0, leading: 14, bottom: 0, trailing: entry.id == content.rows.last?.id ? 60 : 14))
                .contentShape(Rectangle())
            }
        }
    }
}

/// Fades when it can't go further, but stays, so that the other arrow doesn't move below the thumb.
private struct Arrow: View {
    let by: Int
    let content: WidgetContent
    let family: String
    let size: Double
    let onSky: Bool
    let colors: ThemeColors

    var body: some View {
        let last = Int(content.lastStep)
        let possible = (0...last).contains(Int(content.step) + by)
        Button(intent: MoveTimeline(family: family, by: by, last: last)) {
            RoundIcon(
                by > 0 ? "ic_next" : "ic_prev", size: size,
                color: onSky ? .white.opacity(possible ? 1 : 0.4) : possible ? colors.onChip : colors.faded,
                background: !possible ? .clear : onSky ? .black.opacity(0.25) : colors.chip
            )
        }
        .accessibilityLabel(tr(by > 0 ? "widget_forward" : "widget_back"))
    }
}

/// Stands out from the other buttons, because it is the one that is used most.
private struct AddButton: View {
    let size: Double
    let color: Color
    let icon: Color
    let opensWithLink: Bool

    var body: some View {
        let button = RoundIcon("ic_add", size: size, iconSize: 25, color: icon, background: color)
        Group {
            if opensWithLink {
                Link(destination: AppLink.add) { button }
            } else {
                Button(intent: AddDate()) { button }.buttonStyle(.plain)
            }
        }
        .accessibilityLabel(tr("widget_add"))
    }
}

private struct RoundIcon: View {
    let name: String
    let size: Double
    let iconSize: Double
    let color: Color
    let background: Color

    init(_ name: String, size: Double, iconSize: Double = 20, color: Color, background: Color) {
        self.name = name
        self.size = size
        self.iconSize = iconSize
        self.color = color
        self.background = background
    }

    var body: some View {
        Icon(name, size: iconSize)
            .foregroundStyle(color)
            .frame(width: size, height: size)
            .background(background, in: Circle())
            .contentShape(Circle())
    }
}

extension EntryFilter {
    /// Its key in the translated strings.
    var label: String { "filter_" + name.lowercased() }
}

private extension Image {
    /// Keeps the sky's colours when the Home Screen is tinted.
    @ViewBuilder func inFullColor() -> some View {
        if #available(iOS 18, *) {
            widgetAccentedRenderingMode(.fullColor)
        } else {
            self
        }
    }
}
