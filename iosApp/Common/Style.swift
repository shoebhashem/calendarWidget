import Shared
import SwiftUI

/// The text for a key in Localizable.strings. The keys are the same as in Android's strings.xml.
func tr(_ key: String, _ value: String? = nil) -> String {
    let text = NSLocalizedString(key, comment: "")
    return value.map { text.replacingOccurrences(of: "%@", with: $0) } ?? text
}

/// The same sizes as on Android. They follow the text size that is set on the iPhone.
enum TextSize {
    case countdown, headline, title, subtitle, body, small, label

    var size: Double {
        switch self {
        case .countdown: 46
        case .headline: 26
        case .title: 22
        case .subtitle, .body: 17
        case .small: 15
        case .label: 14
        }
    }

    var style: UIFont.TextStyle {
        switch self {
        case .countdown: .largeTitle
        case .headline: .title1
        case .title: .title2
        case .subtitle: .headline
        case .body: .body
        case .small: .subheadline
        case .label: .footnote
        }
    }
}

/// The app's font. SwiftUI can't pick the weights of a font that has them all in one file.
struct Figtree: ViewModifier {
    // Makes the text follow when the size changes.
    @Environment(\.dynamicTypeSize) private var typeSize
    let size: Double
    let weight: Int32
    let style: UIFont.TextStyle

    func body(content: Content) -> some View {
        let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(typeSize))
        let font = UIFontMetrics(forTextStyle: style)
            .scaledFont(for: IosSkyCanvasKt.figtree(size: size, weight: weight), compatibleWith: traits)
        content.font(Font(font as CTFont))
    }
}

extension View {
    func type(_ size: TextSize, weight: Int32 = 500) -> some View {
        modifier(Figtree(size: size.size, weight: weight, style: size.style))
    }

    func figtree(_ size: Double, weight: Int32 = 500) -> some View {
        modifier(Figtree(size: size, weight: weight, style: .body))
    }
}

/// The theme's colours for light or dark mode.
struct ThemeColors {
    let palette: Palette

    init(_ theme: ThemeItem, _ scheme: ColorScheme) {
        palette = scheme == .dark ? theme.dark : theme.light
    }

    var primary: Color { Color(palette.primary) }
    var onPrimary: Color { Color(palette.onPrimary) }
    var background: Color { Color(palette.background) }
    var card: Color { Color(palette.card) }
    var field: Color { Color(palette.field) }
    var chip: Color { Color(palette.chip) }
    var onChip: Color { Color(palette.onChip) }
    var text: Color { Color(palette.text) }
    var muted: Color { Color(palette.muted) }
    var faded: Color { Color(palette.faded) }
}

/// One of the app's own icons, in the colour of the text around it.
struct Icon: View {
    let name: String
    let size: Double

    init(_ name: String, size: Double = 24) {
        self.name = name
        self.size = size
    }

    var body: some View {
        Image(name).resizable().frame(width: size, height: size).accessibilityHidden(true)
    }
}

/// How long is left, as the first and largest thing in a row.
struct CountdownTile: View {
    let entry: EntryItem
    var width = 64.0
    var height = 52.0
    var size = 23.0

    var body: some View {
        VStack(spacing: -2) {
            Text(entry.left).figtree(entry.unit == nil ? size * 0.66 : size, weight: 800)
            if let unit = entry.unit {
                Text(unit).figtree(size * 0.53, weight: 700)
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.6)
        .foregroundStyle(.white)
        .padding(.horizontal, 5)
        .frame(width: width, height: height)
        .background(Color(entry.color), in: RoundedRectangle(cornerRadius: height * 0.29))
    }
}

/// Links that the widget opens the app with. Sign-in returns to `calendarwidget://auth`.
enum AppLink {
    static let scheme = "calendarwidget"
    static let add = URL(string: "\(scheme)://add")!

    static func entry(_ id: String) -> URL {
        var parts = URLComponents()
        parts.scheme = scheme
        parts.host = "entry"
        parts.queryItems = [URLQueryItem(name: "id", value: id)]
        return parts.url!
    }

    static func entryId(in url: URL) -> String? {
        URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "id" }?.value
    }
}
