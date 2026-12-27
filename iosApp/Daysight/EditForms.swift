import Shared
import SwiftUI

/// The frame of a form that is saved or cancelled.
private struct FormSheet<Content: View>: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colors) private var colors
    let title: String
    let canSave: Bool
    let save: () -> Void
    @ViewBuilder let content: Content

    var body: some View {
        NavigationStack {
            Form { content.listRowBackground(colors.card) }
                .scrollContentBackground(.hidden)
                .background(colors.background)
                .navigationTitle(title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(tr("cancel")) { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) { Button(tr("save"), action: save).disabled(!canSave) }
                }
        }
    }
}

struct EventForm: View {
    @Environment(AppModel.self) private var model
    @State private var title: String
    @State private var location = ""
    @State private var calendarKey: String?
    @State private var allDay: Bool
    @State private var start: Date
    @State private var end: Date
    @State private var saving = false
    @State private var failed = false

    init(draft: FormDraft) {
        _title = State(initialValue: draft.title)
        _allDay = State(initialValue: draft.allDay)
        _start = State(initialValue: draft.start)
        _end = State(initialValue: draft.end)
    }

    private var calendars: [CalendarItem] { model.state?.calendarsForNewEvents ?? [] }
    private var key: String? { calendarKey ?? calendars.first?.key }
    private var endsBeforeStart: Bool {
        allDay ? Calendar.current.startOfDay(for: end) < Calendar.current.startOfDay(for: start) : end < start
    }

    var body: some View {
        let hasTitle = !title.trimmingCharacters(in: .whitespaces).isEmpty
        FormSheet(title: tr("new_event"), canSave: hasTitle && key != nil && !endsBeforeStart && !saving, save: save) {
            if model.state?.calendarAccess == false {
                Section {
                    Text(tr("quick_add_needs_calendar"))
                    Button(tr("permission_allow")) { model.allowCalendar() }
                }
            } else if key == nil {
                Text(tr("no_writable_calendar"))
            } else {
                fields
            }
        }
    }

    @ViewBuilder private var fields: some View {
        Section {
            TextField(tr("field_title"), text: $title)
            TextField(tr("field_location"), text: $location)
        }
        Section {
            Toggle(tr("all_day"), isOn: $allDay)
            let parts: DatePickerComponents = allDay ? .date : [.date, .hourAndMinute]
            // Moving the start keeps the length of the event.
            let movedStart = Binding(get: { start }, set: { end += $0.timeIntervalSince(start); start = $0 })
            DatePicker(tr("field_starts"), selection: movedStart, displayedComponents: parts)
            DatePicker(tr("field_ends"), selection: $end, displayedComponents: parts)
        } footer: {
            if endsBeforeStart { Text(tr("error_end_before_start")).foregroundStyle(.red) }
        }
        Section {
            Picker(tr("field_calendar"), selection: Binding(get: { key ?? "" }, set: { calendarKey = $0 })) {
                ForEach(calendars, id: \.key) { Text($0.name).tag($0.key) }
            }
        } footer: {
            if failed { Text(tr("error_save_event")).foregroundStyle(.red) }
        }
    }

    private func save() {
        guard let key else { return }
        saving = true
        failed = false
        Task {
            let saved = await model.save {
                try await Daysight.shared.addEvent(
                    calendarKey: key, title: title, location: location, start: start, end: end, allDay: allDay
                )
            }
            if !saved {
                saving = false
                failed = true
            }
        }
    }
}

struct BirthdayForm: View {
    @Environment(AppModel.self) private var model
    @State private var name: String
    @State private var day: String
    @State private var month: Int
    @State private var year: String
    private let id: String?

    init(birthday: Birthday?, draft: FormDraft?) {
        id = birthday?.id
        let writtenDay = birthday?.day ?? draft?.day ?? 0
        _name = State(initialValue: birthday?.name ?? draft?.title ?? "")
        _day = State(initialValue: writtenDay == 0 ? "" : "\(writtenDay)")
        _month = State(initialValue: Int(birthday?.month ?? draft?.month ?? 1))
        _year = State(initialValue: birthday.map { $0.birthYear.map { "\($0)" } ?? "" } ?? draft?.birthYear ?? "")
    }

    private var yearValid: Bool {
        guard !year.isEmpty else { return true }
        return Int(year).map { (1900...Calendar(identifier: .gregorian).component(.year, from: .now)).contains($0) } ?? false
    }

    var body: some View {
        let dayValid = Daysight.shared.isValidDay(day: day, month: Int32(month), birthYear: yearValid ? year : "")
        let hasName = !name.trimmingCharacters(in: .whitespaces).isEmpty
        FormSheet(title: tr(id == nil ? "new_birthday" : "edit_birthday"), canSave: hasName && dayValid && yearValid, save: save) {
            Section {
                // The backend accepts at most 120 characters.
                TextField(tr("field_name"), text: $name).textInputAutocapitalization(.words)
                    .onChange(of: name) { name = String(name.prefix(120)) }
            }
            Section {
                row("field_day", $day, digits: 2)
                Picker(tr("field_month"), selection: $month) {
                    ForEach(1...12, id: \.self) { Text(Calendar.current.standaloneMonthSymbols[$0 - 1].localizedCapitalized).tag($0) }
                }
            } footer: {
                if !day.isEmpty, !dayValid { Text(tr("error_day")).foregroundStyle(.red) }
            }
            Section {
                row("field_year", $year, digits: 4)
            } footer: {
                if year.count == 4, !yearValid { Text(tr("error_year")).foregroundStyle(.red) } else { Text(tr("year_help")) }
            }
        }
    }

    private func row(_ label: String, _ value: Binding<String>, digits: Int) -> some View {
        LabeledContent(tr(label)) {
            TextField("", text: value).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                .accessibilityLabel(tr(label))
                .onChange(of: value.wrappedValue) { value.wrappedValue = String(value.wrappedValue.filter(\.isNumber).prefix(digits)) }
        }
    }

    private func save() {
        model.sheet = nil
        model.saveBirthday(id: id, name: name, month: month, day: Int(day) ?? 1, birthYear: year)
    }
}
