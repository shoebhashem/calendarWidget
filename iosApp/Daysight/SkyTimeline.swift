import Observation
import Shared
import SwiftUI

/// Moves the timeline from outside of it.
@MainActor @Observable
final class TimelineController {
    /// True once the current time is out of view.
    fileprivate(set) var away = false
    @ObservationIgnored fileprivate weak var view: TimelineScrollView?

    func showNow() { view?.showNow(animated: true) }
    func show(_ entryId: String) { view?.show(entryId) }
}

/// The scrolling sky. Nothing but the sky is drawn above [contentTop], so text fits there.
struct SkyTimeline: UIViewRepresentable {
    let timeline: AppTimeline
    let controller: TimelineController
    let contentTop: Double
    let onSelect: (String) -> Void

    func makeUIView(context: Context) -> TimelineScrollView {
        let view = TimelineScrollView()
        controller.view = view
        view.awayChanged = { [controller] in controller.away = $0 }
        return view
    }

    func updateUIView(_ view: TimelineScrollView, context: Context) {
        view.onSelect = onSelect
        view.show(timeline, contentTop: contentTop)
    }
}

/// Shows the timeline in tiles that are drawn in the background, just before they come into view.
final class TimelineScrollView: UIScrollView, UIScrollViewDelegate {
    /// Where the current time stands when the timeline is at rest, as a share of its width.
    private static let rest = 0.2
    /// The hills are drawn in steps of 6 points, so tiles of this width fit together.
    private static let tileWidth = 240.0

    var onSelect: (String) -> Void = { _ in }
    var awayChanged: (Bool) -> Void = { _ in }

    private final class Tile {
        let view = UIImageView()
        /// What the picture shows, or will show once it is drawn.
        var version = 0
    }

    private let queue = DispatchQueue(label: "timeline", qos: .userInitiated)
    private var tiles: [Int: Tile] = [:]
    private var timeline: AppTimeline?
    private var contentTop = 0.0
    private var version = 0
    private var drawnSize = CGSize.zero
    private var away = false
    /// Whether the timeline moves along with the time, which it does until it is scrolled.
    private var following = true

    init() {
        super.init(frame: .zero)
        delegate = self
        showsHorizontalScrollIndicator = false
        showsVerticalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        alwaysBounceVertical = false
        scrollsToTop = false
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tapped)))
        isAccessibilityElement = true
        accessibilityLabel = tr("timeline_description")
        accessibilityCustomActions = [
            UIAccessibilityCustomAction(name: tr("timeline_forward")) { [weak self] _ in self?.moveDays(1) ?? false },
            UIAccessibilityCustomAction(name: tr("timeline_back")) { [weak self] _ in self?.moveDays(-1) ?? false },
        ]
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Not made from a storyboard") }

    private var restingPlace: Double { (timeline?.now ?? 0) - bounds.width * Self.rest }

    func show(_ next: AppTimeline, contentTop: Double) {
        guard next !== timeline || contentTop != self.contentTop else { return }
        let shift = timeline.map { next.shift(earlier: $0) } ?? 0
        timeline = next
        self.contentTop = contentTop
        version += 1
        if shift != 0 {
            // Positions count from today's midnight.
            removeTiles()
            contentOffset.x -= shift
        }
        setNeedsLayout()
        measure()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.size != drawnSize {
            drawnSize = bounds.size
            version += 1
            tiles.values.forEach { $0.view.frame.size.height = bounds.height }
            measure()
        }
        drawVisible()
    }

    private func measure() {
        guard let timeline, bounds.width > 0 else { return }
        contentSize = CGSize(width: max(timeline.width, timeline.now + bounds.width), height: bounds.height)
        // The past is over, so it doesn't scroll there.
        contentInset.left = -restingPlace
        if following { contentOffset.x = restingPlace }
    }

    private func removeTiles() {
        tiles.values.forEach { $0.view.removeFromSuperview() }
        tiles = [:]
    }

    private func drawVisible() {
        guard timeline != nil, bounds.width > 0 else { return }
        let first = Int((contentOffset.x / Self.tileWidth).rounded(.down)) - 1
        let last = Int(((contentOffset.x + bounds.width) / Self.tileWidth).rounded(.down)) + 1
        for (index, tile) in tiles where !(first...last).contains(index) {
            tile.view.removeFromSuperview()
            tiles[index] = nil
        }
        // From the middle, because that is seen first.
        for index in (first...last).sorted(by: { abs($0 - (first + last) / 2) < abs($1 - (first + last) / 2) }) {
            draw(index)
        }
    }

    private func draw(_ index: Int) {
        guard let timeline else { return }
        let tile = tiles[index] ?? Tile()
        guard tile.version != version else { return }
        if tiles[index] == nil {
            tiles[index] = tile
            tile.view.frame = CGRect(x: Double(index) * Self.tileWidth, y: 0, width: Self.tileWidth, height: bounds.height)
            insertSubview(tile.view, at: 0)
        }
        tile.version = version
        let (wanted, height, top, scale) = (version, bounds.height, contentTop, min(traitCollection.displayScale, 3))
        queue.async { [weak self, weak tile] in
            let needed = DispatchQueue.main.sync { tile?.version == wanted && tile?.view.superview != nil }
            guard needed else { return }
            let image = timeline.image(
                left: Double(index) * Self.tileWidth, width: Self.tileWidth, height: height, contentTop: top, scale: max(scale, 1)
            )
            DispatchQueue.main.async {
                // Keeps the older picture until the newer one is there.
                if self != nil, tile?.version == wanted { tile?.view.image = image }
            }
        }
    }

    // Moving

    func showNow(animated: Bool) {
        following = true
        setContentOffset(CGPoint(x: restingPlace, y: 0), animated: animated)
    }

    func show(_ entryId: String) {
        guard let position = timeline?.position(entryId: entryId)?.doubleValue else { return }
        scroll(to: position - bounds.width * 0.3)
    }

    private func moveDays(_ days: Int32) -> Bool {
        guard let timeline else { return false }
        scroll(to: timeline.morning(position: contentOffset.x + bounds.width * Self.rest, days: days))
        return true
    }

    private func scroll(to target: Double) {
        following = false
        let end = max(contentSize.width - bounds.width, restingPlace)
        setContentOffset(CGPoint(x: min(max(target, restingPlace), end), y: 0), animated: true)
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        let isAway = abs(contentOffset.x - restingPlace) > bounds.width * 0.75
        guard isAway != away else { return }
        away = isAway
        // It can also scroll while SwiftUI is updating, when its state must not change.
        DispatchQueue.main.async { self.awayChanged(isAway) }
    }

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        following = false
    }

    func scrollViewDidEndDecelerating(_ scrollView: UIScrollView) {
        following = abs(contentOffset.x - restingPlace) < 1
    }

    @objc private func tapped(_ recognizer: UITapGestureRecognizer) {
        let place = recognizer.location(in: self)
        if let entry = timeline?.entryAt(x: place.x, y: place.y, height: bounds.height, contentTop: contentTop) { onSelect(entry) }
    }
}
