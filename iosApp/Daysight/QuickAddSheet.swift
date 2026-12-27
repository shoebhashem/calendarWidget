import Shared
import SwiftUI

/// A field that understands "Dentist Thursday 14:00", and shows right away what it understood.
/// The day and time can also be tapped, so nothing needs to be written but a title.
struct QuickAddSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colors) private var colors
    @FocusState private var focused: Bool
    @State private var input = ""
    // Tapped choices; a day or time written later on takes their place again.
    @State private var tappedDate: Date?
    @State private var tappedTime: Date?
    @State private var calendarKey: String?
    @State private var picking: Picking?
    @State private var saving = false
    @State private var failed = false
    @State private var height = 380.0

    private enum Picking { case date, time }

    private var calendars: [CalendarItem] { model.state?.calendarsForNewEvents ?? [] }
    private var calendar: CalendarItem? { calendars.first { $0.key == calendarKey } ?? calendars.first }

    private func read(_ text: String) -> QuickAddForm {
        QuickAddForm(
            input: text, tappedDate: tappedDate, tappedTime: tappedTime, calendarKey: calendar?.key, themeName: model.theme.name, now: Date()
        )
    }

    var body: some View {
        let form = read(input)
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                field(form)
                chips(form)
                if let picking { picker(picking, form) }
                preview(form)
                target(form)
                HStack {
                    Button(tr("quick_add_more")) { model.openForm(input) }
                    Spacer()
                    Button(tr("save")) { save(form) }.buttonStyle(MainButton()).disabled(!form.canSave || saving)
                }
            }
            .padding(EdgeInsets(top: 24, leading: 20, bottom: 14, trailing: 20))
            .onGeometryChange(for: Double.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(colors.background)
        .onAppear { focused = true }
    }

    private func field(_ form: QuickAddForm) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            TextField(tr("quick_add_hint"), text: $input)
                .type(.title)
                .focused($focused)
                .submitLabel(.done)
                .onSubmit { save(form) }
                .padding(14)
                .background(colors.field, in: RoundedRectangle(cornerRadius: 16))
                .onChange(of: input) { before, after in
                    failed = false
                    let (old, new) = (read(before), read(after))
                    if old.writtenDate != new.writtenDate { tappedDate = nil }
                    if old.writtenTime != new.writtenTime { tappedTime = nil }
                }
            if failed {
                Text(tr("quick_add_failed")).type(.small).foregroundStyle(.red)
            } else {
                Note(tr("quick_add_help"))
            }
        }
    }

    private func chips(_ form: QuickAddForm) -> some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(form.chips, id: \.label) { chip in
                    Chip(label: tr(chip.label), selected: chip.selected) {
                        tappedDate = chip.date
                        picking = nil
                    }
                }
                Chip(label: tr("pick_day"), selected: form.dateKnown && !form.chips.contains { $0.selected }) { pick(.date) }
                if !form.birthday {
                    Chip(label: tr("add_time"), selected: form.hasTime) {
                        if !form.hasTime { tappedTime = form.date }
                        pick(.time)
                    }
                }
            }
        }
        .scrollIndicators(.hidden)
        .scrollClipDisabled()
    }

    private func pick(_ what: Picking) {
        picking = picking == what ? nil : what
        // The keyboard would cover it.
        if picking != nil { focused = false }
    }

    @ViewBuilder private func picker(_ picking: Picking, _ form: QuickAddForm) -> some View {
        switch picking {
        case .date:
            DatePicker("", selection: Binding(get: { form.date }, set: { tappedDate = $0; self.picking = nil }), displayedComponents: .date)
                .datePickerStyle(.graphical)
                .labelsHidden()
        case .time:
            DatePicker("", selection: Binding(get: { form.date }, set: { tappedTime = $0 }), displayedComponents: .hourAndMinute)
                .datePickerStyle(.wheel)
                .labelsHidden()
                .frame(maxWidth: .infinity)
                .frame(height: 160)
                .clipped()
        }
    }

    /// The date as it will look in the list, with the countdown it will have.
    private func preview(_ form: QuickAddForm) -> some View {
        HStack(spacing: 12) {
            CountdownTile(entry: form.preview)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Icon(form.preview.icon, size: 19)
                    Text(form.title.isEmpty ? tr("field_title") : form.title).type(.subtitle, weight: 700).lineLimit(1)
                }
                .foregroundStyle(form.title.isEmpty ? colors.muted : colors.text)
                HStack(spacing: 0) {
                    Button(form.birthday && !form.dateKnown ? tr("pick_day") : form.preview.shortDay) { pick(.date) }
                    Text(verbatim: "  ·  ")
                    Button(form.preview.time ?? "") {
                        if !form.hasTime { tappedTime = form.date }
                        pick(.time)
                    }
                    .disabled(form.birthday)
                }
                .buttonStyle(.plain)
                .type(.body, weight: 600)
                .foregroundStyle(colors.primary)
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .background(colors.card, in: RoundedRectangle(cornerRadius: 18))
    }

    /// The calendar that it goes to.
    @ViewBuilder private func target(_ form: QuickAddForm) -> some View {
        if form.birthday {
            EmptyView()
        } else if model.state?.calendarAccess == false {
            VStack(alignment: .leading, spacing: 8) {
                Note(tr("quick_add_needs_calendar"))
                Button(tr("permission_allow")) { model.allowCalendar() }
            }
        } else if let calendar {
            Menu {
                ForEach(calendars, id: \.key) { option in
                    Button { calendarKey = option.key } label: {
                        Text(option.name)
                        Text(option.account)
                    }
                }
            } label: {
                HStack(spacing: 8) {
                    Circle().fill(Color(calendar.color)).frame(width: 12, height: 12)
                    Text(tr("quick_add_calendar", calendar.name)).type(.small, weight: 600).lineLimit(1)
                    if calendars.count > 1 { Icon("ic_down", size: 14) }
                }
                .foregroundStyle(colors.muted)
            }
            .disabled(calendars.count < 2)
        } else {
            Note(tr("no_writable_calendar"))
        }
    }

    private func save(_ form: QuickAddForm) {
        guard form.canSave, !saving else { return }
        saving = true
        failed = false
        Task {
            // Stays "saving" once it is saved, so a second tap can't add it twice.
            if await model.save({ try await form.save() }) {
                UINotificationFeedbackGenerator().notificationOccurred(.success)
            } else {
                saving = false
                failed = true
            }
        }
    }
}
