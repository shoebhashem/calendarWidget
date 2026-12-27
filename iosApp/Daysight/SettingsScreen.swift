import Shared
import SwiftUI

struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colors) private var colors
    @Environment(\.openURL) private var openURL
    @State private var calendarLink = ""

    var body: some View {
        NavigationStack {
            List {
                Group {
                    Section(tr("settings_theme")) { themes }
                    PlaceSection()
                    Section(tr("settings_widget")) {
                        Text(tr("settings_widget_body"))
                        Note(tr("settings_widget_manual"))
                    }
                    calendars
                    externalCalendar
                    AccountSection()
                    Section { PrivacyLink() }
                }
                .listRowBackground(colors.card)
            }
            .scrollContentBackground(.hidden)
            .background(colors.background)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .principal) { AppLogo() } }
        }
    }

    /// Each theme shown as its own day, from night to noon.
    private var themes: some View {
        HStack(spacing: 10) {
            ForEach(ThemeItem.companion.all, id: \.name) { theme in
                let chosen = theme.name == model.theme.name
                Button { model.setTheme(theme) } label: {
                    VStack(spacing: 6) {
                        ZStack(alignment: .bottom) {
                            LinearGradient(colors: theme.sky.map { Color($0) }, startPoint: .top, endPoint: .bottom)
                            Circle().fill(Color(theme.sun)).frame(width: 24, height: 24).padding(.bottom, 19)
                            Color(theme.land).frame(height: 22)
                        }
                        .frame(height: 76)
                        .clipShape(RoundedRectangle(cornerRadius: 18))
                        .overlay {
                            if chosen { RoundedRectangle(cornerRadius: 18).strokeBorder(colors.primary, lineWidth: 3) }
                        }
                        Text(tr(theme.label)).type(.label, weight: chosen ? 700 : 500).lineLimit(1).minimumScaleFactor(0.7)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(chosen ? .isSelected : [])
            }
        }
        .padding(.vertical, 6)
    }

    private var calendars: some View {
        Section {
            if model.state?.calendarAccess == false {
                Text(tr("permission_body"))
                Button(tr("permission_allow")) { model.allowCalendar() }
            }
            ForEach(model.state?.calendars ?? [], id: \.key) { calendar in
                Toggle(isOn: Binding(get: { calendar.enabled }, set: { model.setCalendar(calendar.key, enabled: $0) })) {
                    HStack(spacing: 14) {
                        Circle().fill(Color(calendar.color)).frame(width: 12, height: 12)
                        VStack(alignment: .leading) {
                            Text(calendar.name)
                            if calendar.account != calendar.name, !calendar.account.isEmpty { Note(calendar.account) }
                        }
                    }
                }
            }
        } header: {
            Text(tr("settings_calendars"))
        } footer: {
            if model.state?.calendarAccess == true { Text(tr("settings_calendars_body")) }
        }
    }

    /// The iPhone's own calendar can subscribe to a link, and its events then show up here too.
    private var externalCalendar: some View {
        Section {
            Text(tr("settings_external_body"))
            TextField(tr("field_link"), text: $calendarLink)
                .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button(tr("subscribe")) { subscription.map { openURL($0) } }.disabled(subscription == nil)
        } header: {
            Text(tr("settings_external"))
        } footer: {
            if !calendarLink.isEmpty, subscription == nil { Text(tr("error_link")).foregroundStyle(.red) }
        }
    }

    private var subscription: URL? {
        let link = calendarLink.trimmingCharacters(in: .whitespaces)
        guard let start = ["webcal://", "https://", "http://"].first(where: { link.lowercased().hasPrefix($0) }) else { return nil }
        let address = link.dropFirst(start.count)
        return address.isEmpty || address.contains(" ") ? nil : URL(string: "webcal://\(address)")
    }
}

/// Where the timeline's sun and weather are for.
private struct PlaceSection: View {
    @Environment(AppModel.self) private var model
    @State private var name = ""
    @State private var found: [Place]?
    @State private var failed = false

    var body: some View {
        Section {
            Text(status)
            if model.state?.usesPhoneLocation != true {
                Button(tr("place_use_phone")) { model.usePhoneLocation() }.disabled(model.locating)
            }
            HStack {
                TextField(tr("field_town"), text: $name).submitLabel(.search).onSubmit(search)
                    .onChange(of: name) {
                        found = nil
                        failed = false
                    }
                Button(action: search) { Icon("ic_search", size: 20) }.buttonStyle(.borderless).accessibilityLabel(tr("search"))
            }
            ForEach(found ?? [], id: \.self) { place in
                Button(place.name) {
                    model.setPlace(place)
                    name = ""
                }
            }
            if failed {
                Text(tr("error_network")).foregroundStyle(.red)
            } else if found?.isEmpty == true {
                Text(tr("place_not_found"))
            }
        } header: {
            Text(tr("settings_place"))
        } footer: {
            Link(tr("weather_source"), destination: URL(string: "https://open-meteo.com/")!).font(.footnote)
        }
    }

    private var status: String {
        if model.locating { return tr("place_locating") }
        if model.locationFailed { return tr("place_failed") }
        guard let state = model.state, state.hasPlace else { return tr("place_none") }
        return state.usesPhoneLocation ? tr("place_phone") : state.placeName ?? ""
    }

    private func search() {
        let wanted = name.trimmingCharacters(in: .whitespaces)
        guard !wanted.isEmpty else { return }
        Task {
            failed = false
            do {
                let places = try await Daysight.shared.searchPlaces(name: wanted)
                if name.trimmingCharacters(in: .whitespaces) == wanted { found = places }
            } catch {
                NSLog("Search failed: \(error)")
                failed = true
            }
        }
    }
}

private struct AccountSection: View {
    @Environment(AppModel.self) private var model
    @State private var name = ""
    @State private var confirmDelete = false

    var body: some View {
        Section(tr("settings_account")) {
            if let account = model.account {
                AccountStatus()
                if !account.email.isEmpty { Text(account.email) }
                HStack {
                    TextField(tr("field_display_name"), text: $name)
                        .onChange(of: name) { name = String(name.prefix(80)) }
                    let trimmed = name.trimmingCharacters(in: .whitespaces)
                    Button(tr("save")) { model.updateAccount { try await Daysight.shared.setDisplayName(name: trimmed) } }
                        .buttonStyle(.borderless)
                        .disabled(trimmed.isEmpty || trimmed == account.displayName || model.busy)
                }
                .onChange(of: account.displayName, initial: true) { name = account.displayName }
                Note(tr("field_display_name"))
                Button(tr("sign_out")) { model.updateAccount { try await Daysight.shared.signOut() } }
                Button(tr("delete_account"), role: .destructive) { confirmDelete = true }
                    .confirmationDialog(tr("delete_account_question"), isPresented: $confirmDelete, titleVisibility: .visible) {
                        Button(tr("delete_account"), role: .destructive) {
                            model.updateAccount { try await Daysight.shared.deleteAccount() }
                        }
                    } message: {
                        Text(tr("delete_account_body"))
                    }
            } else {
                Text(tr("settings_signed_out"))
                Note(tr("sign_in_optional"))
            }
        }
    }
}
