import EventKitUI
import Shared
import SwiftUI

/// The countdown, the timeline and the list.
struct UpcomingScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colors) private var colors

    /// Height of the countdown on top of the sky.
    private static let headerHeight = 150.0

    var body: some View {
        GeometryReader { screen in
            let statusBar = screen.safeAreaInsets.top
            // Leaves room to see that there is a list below it, also on a small iPhone.
            let skyHeight = max(380, min(468, screen.size.height * 0.64)) + statusBar
            ScrollView {
                VStack(spacing: 0) {
                    sky(statusBar).frame(height: skyHeight)
                        .background(alignment: .top) {
                            // For when the list is pulled down.
                            Color(model.theme.night).frame(height: 1000).offset(y: -999)
                        }
                        .onGeometryChange(for: Bool.self) { $0.frame(in: .global).maxY > statusBar } action: { model.skyInView = $0 }
                    list.padding(.top, 14).padding(.bottom, 90)
                }
            }
            .ignoresSafeArea(edges: .top)
            .withoutTopEdgeEffect()
            .overlay(alignment: .bottomTrailing) { addButton }
            .overlay(alignment: .top) {
                // Keeps the list from running into the clock.
                if !model.skyInView { colors.background.frame(height: statusBar).ignoresSafeArea(edges: .top) }
            }
        }
        .background(colors.background)
        // The keyboard of a sheet is no reason to make the sky smaller.
        .ignoresSafeArea(.keyboard)
    }

    @ViewBuilder private func sky(_ statusBar: Double) -> some View {
        ZStack(alignment: .topLeading) {
            Color(model.theme.night)
            if let upcoming = model.upcoming {
                SkyTimeline(timeline: upcoming.timeline, controller: model.timeline, contentTop: statusBar + Self.headerHeight) {
                    model.sheet = .entry($0)
                }
                Group {
                    if let next = upcoming.next {
                        nextUp(next)
                    } else {
                        Text(tr("empty_title")).type(.headline, weight: 700).padding(.horizontal, 20).padding(.vertical, 14)
                    }
                }
                .foregroundStyle(.white)
                .padding(.top, statusBar)
                skyButtons.padding(.top, statusBar + 14).padding(.trailing, 14).frame(maxWidth: .infinity, alignment: .trailing)
            }
        }
    }

    private func nextUp(_ entry: EntryItem) -> some View {
        Button {
            model.timeline.show(entry.id)
        } label: {
            VStack(alignment: .leading, spacing: 1) {
                Text(entry.countdown).type(.countdown, weight: 800).tracking(-1.2)
                    .minimumScaleFactor(0.5)
                    .padding(.trailing, model.timeline.away || model.state?.hasPlace == false ? 150 : 0)
                HStack(spacing: 8) {
                    Icon(entry.icon)
                    Text(entry.title).type(.title, weight: 700)
                }
                Text(entry.dayAndDetails).type(.body).opacity(0.9)
            }
            .lineLimit(1)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 20)
            .padding(.vertical, 6)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        // The sky doesn't grow, so the text on it can only grow a little.
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .accessibilityHint(tr("show_on_timeline"))
    }

    /// Next to the countdown, where they cover no events.
    @ViewBuilder private var skyButtons: some View {
        Group {
            if model.timeline.away {
                skyButton("ic_prev", tr("now")) { model.timeline.showNow() }
            } else if model.state?.hasPlace == false {
                skyButton("ic_place", tr("add_weather")) { model.usePhoneLocation() }
            }
        }
        .animation(.default, value: model.timeline.away)
    }

    private func skyButton(_ icon: String, _ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Icon(icon, size: 16)
                Text(label).type(.label, weight: 700)
            }
            .foregroundStyle(Color(red: 0.09, green: 0.09, blue: 0.12))
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
            .background(.white, in: Capsule())
        }
        .buttonStyle(.plain)
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }

    // The list

    private var list: some View {
        LazyVStack(alignment: .leading, spacing: 0) {
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(EntryFilter.entries, id: \.name) { filter in
                        Chip(label: tr(filter.label), selected: filter == model.filter) { model.filter = filter }
                    }
                }
                .padding(.horizontal, 20)
            }
            .scrollIndicators(.hidden)
            if model.state?.calendarAccess == false { permissionCard }
            if let upcoming = model.upcoming {
                if upcoming.isEmpty { emptyState }
                ForEach(upcoming.months, id: \.title) { month in
                    Text(month.title).type(.subtitle, weight: 700)
                        .padding(EdgeInsets(top: 22, leading: 20, bottom: 6, trailing: 20))
                        .accessibilityAddTraits(.isHeader)
                    ForEach(month.entries, id: \.id) { entry in
                        Button { model.sheet = .entry(entry.id) } label: { EntryRow(entry: entry) }.buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var permissionCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(tr("permission_title")).type(.title, weight: 600)
            Note(tr("permission_body"))
            Button(tr("permission_allow")) { model.allowCalendar() }.buttonStyle(MainButton()).padding(.top, 8)
        }
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(colors.card, in: RoundedRectangle(cornerRadius: 24))
        .padding(EdgeInsets(top: 16, leading: 20, bottom: 8, trailing: 20))
    }

    private var emptyState: some View {
        VStack(alignment: .leading, spacing: 8) {
            if model.filter == .all {
                Text(tr("empty_title")).type(.title, weight: 600)
                Note(tr("empty_body"))
            } else {
                Note(tr("empty_filter"))
            }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 28)
    }

    private var addButton: some View {
        Button { model.sheet = .quickAdd } label: {
            Icon("ic_add", size: 28).foregroundStyle(colors.onPrimary).frame(width: 60, height: 60)
                .background(colors.primary, in: Circle())
                .shadow(color: .black.opacity(0.25), radius: 8, y: 3)
        }
        .buttonStyle(.plain)
        .padding(18)
        .accessibilityLabel(tr("add"))
    }
}

private extension View {
    /// The sky goes up to the top of the screen, so nothing should be blurred there.
    @ViewBuilder func withoutTopEdgeEffect() -> some View {
        if #available(iOS 26, *) {
            scrollEdgeEffectHidden(true, for: .top)
        } else {
            self
        }
    }
}

private struct EntryRow: View {
    @Environment(\.colors) private var colors
    let entry: EntryItem

    var body: some View {
        HStack(spacing: 14) {
            CountdownTile(entry: entry)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Icon(entry.icon, size: 19)
                    Text(entry.title).type(.subtitle, weight: 700).lineLimit(1)
                }
                Text(entry.dayAndDetails).type(.small).foregroundStyle(colors.muted).lineLimit(2)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 9)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

/// Everything about one date.
struct EntrySheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colors) private var colors
    @State private var confirmDelete = false
    @State private var phoneEvent: PhoneEventItem?
    @State private var height = 320.0
    let id: String

    var body: some View {
        ScrollView {
            if let entry = model.state?.entry(id: id, now: model.now) {
                content(entry).onGeometryChange(for: Double.self) { $0.size.height } action: { height = $0 }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height), .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(colors.background)
        .sheet(item: $phoneEvent, onDismiss: { Task { await model.reload() } }) { PhoneEventView(event: $0.event).ignoresSafeArea() }
    }

    private func content(_ entry: EntryItem) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Icon(entry.icon).foregroundStyle(.white).frame(width: 42, height: 42)
                .background(Color(entry.color), in: RoundedRectangle(cornerRadius: 13))
            Text(entry.countdown).type(.subtitle, weight: 700).foregroundStyle(colors.primary).padding(.top, 10)
            Text(entry.title).type(.headline, weight: 700).padding(.bottom, 8)
            Text(entry.fullDay)
            if let time = entry.time { Text(time) }
            if let location = entry.location { Text(location) }
            if !entry.source.isEmpty { Note(entry.source).padding(.top, 6) }
            VStack(spacing: 10) {
                if entry.onPhone {
                    Button(tr("open_in_calendar")) { phoneEvent = Daysight.shared.phoneEvent(entryId: entry.id).map(PhoneEventItem.init) }
                        .buttonStyle(MainButton(wide: true))
                }
                if let birthday = entry.birthdayId {
                    Button(tr("edit")) { model.sheet = .birthday(nil, id: birthday) }.buttonStyle(MainButton(wide: true))
                }
                Button(tr("show_on_timeline")) { model.showOnTimeline(entry.id) }.buttonStyle(QuietButton(wide: true))
                if let birthday = entry.birthdayId {
                    Button(tr("delete"), role: .destructive) { confirmDelete = true }.padding(.top, 6)
                        .confirmationDialog(tr("delete_birthday_question", entry.title), isPresented: $confirmDelete, titleVisibility: .visible) {
                            Button(tr("delete"), role: .destructive) { model.deleteBirthday(birthday) }
                        }
                }
            }
            .padding(.top, 20)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(EdgeInsets(top: 30, leading: 24, bottom: 16, trailing: 24))
    }
}

private struct PhoneEventItem: Identifiable {
    let event: EKEvent
    var id: ObjectIdentifier { ObjectIdentifier(event) }
}

/// The iPhone's own screen for an event, where it can also be changed.
private struct PhoneEventView: UIViewControllerRepresentable {
    @Environment(\.dismiss) private var dismiss
    let event: EKEvent

    final class Coordinator: NSObject, EKEventViewDelegate {
        var close: () -> Void = {}

        func eventViewController(_ controller: EKEventViewController, didCompleteWith action: EKEventViewAction) { close() }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> UINavigationController {
        let controller = EKEventViewController()
        controller.event = event
        controller.allowsEditing = true
        controller.delegate = context.coordinator
        context.coordinator.close = { dismiss() }
        return UINavigationController(rootViewController: controller)
    }

    func updateUIViewController(_ controller: UINavigationController, context: Context) {}
}
