import Shared
import SwiftUI

/// The account, connections and what is shared with whom.
struct PeopleScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colors) private var colors
    @State private var email = ""

    var body: some View {
        NavigationStack {
            if let account = model.account {
                connections(account)
                    .navigationTitle(tr("nav_people"))
                    .navigationDestination(for: String.self) { id in
                        if let connection = model.state?.connections.first(where: { $0.id == id }) {
                            ConnectionScreen(connection: connection)
                        }
                    }
            } else {
                signIn
            }
        }
    }

    private var signIn: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                AppLogo().padding(.bottom, 14)
                AccountStatus()
                Text(tr("people_intro_title")).type(.headline, weight: 600)
                Note(tr("people_intro_body")).padding(.bottom, 14)
                Button(tr("sign_in_apple")) { model.signIn(apple: true) }.buttonStyle(MainButton(wide: true))
                Button(tr("sign_in_google")) { model.signIn(apple: false) }.buttonStyle(QuietButton(wide: true))
                Note(tr("sign_in_optional")).padding(.top, 6)
                PrivacyLink()
            }
            .padding(24)
            .disabled(model.busy)
        }
        .background(colors.background)
    }

    private func connections(_ account: Account) -> some View {
        List {
            Group {
                AccountStatus()
                requests
                Section(tr("connections")) {
                    let connected = model.state?.connections ?? []
                    if connected.isEmpty { Note(tr("no_connections")) }
                    ForEach(connected, id: \.id) { connection in
                        NavigationLink(value: connection.id) {
                            VStack(alignment: .leading) {
                                Text(connection.name).type(.subtitle, weight: 600)
                                Note(tr(account.sharesWith(userId: connection.userId) ? "sharing_something" : "sharing_nothing"))
                            }
                        }
                    }
                }
                Section {
                    Text(tr("connect_body"))
                    TextField(tr("field_email"), text: $email)
                        .keyboardType(.emailAddress).textContentType(.emailAddress)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button(tr("send_request")) {
                        let address = email
                        email = ""
                        model.updateAccount { try await Daysight.shared.requestConnection(email: address) }
                    }
                    .disabled(!looksLikeEmail || model.busy)
                } header: {
                    Text(tr("connect_title"))
                } footer: {
                    if !account.email.isEmpty { Text(tr("your_address", account.email)) }
                }
                if let sent = model.state?.sentRequests, !sent.isEmpty {
                    Section {
                        ForEach(sent, id: \.self) { Text($0) }
                    } header: {
                        Text(tr("sent_requests"))
                    } footer: {
                        Text(tr("sent_request_body"))
                    }
                }
            }
            .listRowBackground(colors.card)
        }
        .scrollContentBackground(.hidden)
        .background(colors.background)
        .refreshable { model.updateAccount() }
    }

    @ViewBuilder private var requests: some View {
        if let requests = model.state?.requests, !requests.isEmpty {
            Section(tr("requests")) {
                ForEach(requests, id: \.id) { connection in
                    VStack(alignment: .leading, spacing: 4) {
                        Text(connection.name).type(.subtitle, weight: 600)
                        if let email = connection.email, email != connection.name { Note(email) }
                        Note(tr("wants_to_connect"))
                        HStack(spacing: 16) {
                            Button(tr("accept")) {
                                model.updateAccount { try await Daysight.shared.acceptConnection(id: connection.id) }
                            }
                            .buttonStyle(MainButton())
                            Button(tr("decline")) {
                                model.updateAccount { try await Daysight.shared.removeConnection(id: connection.id) }
                            }
                            .buttonStyle(.borderless)
                        }
                        .disabled(model.busy)
                        .padding(.top, 4)
                    }
                }
            }
        }
    }

    private var looksLikeEmail: Bool {
        let parts = email.trimmingCharacters(in: .whitespaces).split(separator: "@", omittingEmptySubsequences: false)
        return parts.count == 2 && parts.allSatisfy { !$0.isEmpty && !$0.contains(" ") }
    }
}

/// Whether something is going on with the server, or went wrong.
struct AccountStatus: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.busy {
            ProgressView().frame(maxWidth: .infinity)
        } else if model.accountFailed {
            VStack(alignment: .leading, spacing: 8) {
                Text(tr("error_network")).foregroundStyle(.red)
                Button(tr("retry")) { model.updateAccount() }.buttonStyle(.borderless)
            }
        }
    }
}

struct PrivacyLink: View {
    var body: some View {
        Link(tr("privacy_policy"), destination: URL(string: tr("privacy_policy_link"))!)
    }
}

/// What one connection sees.
private struct ConnectionScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colors) private var colors
    @Environment(\.dismiss) private var dismiss
    @State private var confirmRemove = false
    let connection: Connection

    var body: some View {
        List {
            Group {
                AccountStatus()
                Section {
                    let shared = Binding(get: { level(nil) != .none }, set: { set(nil, $0 ? .full : .none) })
                    Toggle(isOn: shared) {
                        Text(tr("share_birthdays"))
                        Text(tr("share_birthdays_body"))
                    }
                } header: {
                    Text(tr("share_intro")).textCase(nil).padding(.bottom, 8)
                }
                Section(tr("share_calendars")) {
                    let calendars = (model.state?.calendars ?? []).filter(\.enabled)
                    if calendars.isEmpty { Note(tr("share_no_calendars")) }
                    ForEach(calendars, id: \.key) { calendar in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(calendar.name)
                            Picker(calendar.name, selection: Binding(get: { level(calendar.key).name }, set: { name in
                                if let level = ShareLevel.entries.first(where: { $0.name == name }) { set(calendar.key, level) }
                            })) {
                                Text(tr("share_none")).tag(ShareLevel.none.name)
                                Text(tr("share_busy")).tag(ShareLevel.busyFree.name)
                                Text(tr("share_full")).tag(ShareLevel.full.name)
                            }
                            .pickerStyle(.segmented)
                        }
                    }
                }
                Section {
                    Button(tr("remove_connection"), role: .destructive) { confirmRemove = true }
                        .confirmationDialog(
                            tr("remove_connection_question", connection.name), isPresented: $confirmRemove, titleVisibility: .visible
                        ) {
                            Button(tr("remove"), role: .destructive) {
                                dismiss()
                                model.updateAccount { try await Daysight.shared.removeConnection(id: connection.id) }
                            }
                        } message: {
                            Text(tr("remove_connection_body"))
                        }
                }
            }
            .listRowBackground(colors.card)
            .disabled(model.busy)
        }
        .scrollContentBackground(.hidden)
        .background(colors.background)
        .navigationTitle(tr("share_with", connection.name))
        .navigationBarTitleDisplayMode(.inline)
    }

    private func level(_ calendarKey: String?) -> ShareLevel {
        model.account?.level(viewerId: connection.userId, calendarKey: calendarKey) ?? ShareLevel.none
    }

    private func set(_ calendarKey: String?, _ level: ShareLevel) {
        model.updateAccount {
            try await Daysight.shared.setShareLevel(viewerId: connection.userId, calendarKey: calendarKey, level: level)
        }
    }
}
