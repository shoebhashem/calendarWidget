import Shared
import SwiftUI

struct AppView: View {
    @Environment(\.colorScheme) private var scheme
    @Bindable var model: AppModel

    var body: some View {
        let colors = ThemeColors(model.theme, scheme)
        TabView(selection: $model.tab) {
            UpcomingScreen()
                .tabItem { Label(tr("nav_upcoming"), image: "ic_upcoming") }.tag(AppTab.upcoming)
            PeopleScreen()
                .tabItem { Label(tr("nav_people"), image: "ic_people") }.tag(AppTab.people)
            SettingsScreen()
                .tabItem { Label(tr("nav_settings"), image: "ic_settings") }.tag(AppTab.settings)
        }
        .sheet(item: $model.sheet) { sheet in
            Group {
                switch sheet {
                case .entry(let id): EntrySheet(id: id)
                case .quickAdd: QuickAddSheet()
                case .event(let draft): EventForm(draft: draft)
                case .birthday(let draft, let id): BirthdayForm(birthday: id.flatMap { model.state?.birthday(id: $0) }, draft: draft)
                }
            }
            .themed(colors, model)
        }
        .themed(colors, model)
    }
}

private extension View {
    func themed(_ colors: ThemeColors, _ model: AppModel) -> some View {
        tint(colors.primary).foregroundStyle(colors.text).type(.body).environment(model).environment(\.colors, colors)
    }
}

extension EnvironmentValues {
    @Entry var colors = ThemeColors(ThemeItem.companion.named(name: nil), .light)
}

/// The app's icon with its name.
struct AppLogo: View {
    var body: some View {
        HStack(spacing: 12) {
            Image("logo")
            Text(verbatim: "Daysight").type(.title, weight: 600)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Quieter text below or next to something.
struct Note: View {
    @Environment(\.colors) private var colors
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text).type(.small).foregroundStyle(colors.muted)
    }
}

/// The one thing to do on a screen or card.
struct MainButton: ButtonStyle {
    @Environment(\.colors) private var colors
    @Environment(\.isEnabled) private var enabled
    var wide = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .type(.body, weight: 600)
            .foregroundStyle(colors.onPrimary)
            .padding(.horizontal, 22)
            .padding(.vertical, 12)
            .frame(maxWidth: wide ? .infinity : nil)
            .background(colors.primary, in: Capsule())
            .opacity(!enabled ? 0.4 : configuration.isPressed ? 0.7 : 1)
    }
}

/// Less important than [MainButton].
struct QuietButton: ButtonStyle {
    @Environment(\.colors) private var colors
    var wide = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .type(.body, weight: 600)
            .foregroundStyle(colors.onChip)
            .padding(.horizontal, 22)
            .padding(.vertical, 12)
            .frame(maxWidth: wide ? .infinity : nil)
            .background(colors.chip, in: Capsule())
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

/// A choice in a row of them.
struct Chip: View {
    @Environment(\.colors) private var colors
    let label: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label).type(.small, weight: 600).lineLimit(1)
                .foregroundStyle(selected ? colors.onPrimary : colors.onChip)
                .padding(.horizontal, 15)
                .padding(.vertical, 9)
                .background(selected ? colors.primary : colors.chip, in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
