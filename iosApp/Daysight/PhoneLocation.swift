import CoreLocation

/// The iPhone's approximate location, only read while the app is open.
@MainActor
final class PhoneLocation: NSObject, @preconcurrency CLLocationManagerDelegate {
    private static let fresh: TimeInterval = 60 * 60

    private let manager = CLLocationManager()
    private var waiting: [CheckedContinuation<CLLocationCoordinate2D?, Never>] = []

    override init() {
        super.init()
        manager.desiredAccuracy = kCLLocationAccuracyReduced
        manager.delegate = self
    }

    var denied: Bool { [.denied, .restricted].contains(manager.authorizationStatus) }

    /// Asks for permission the first time. Nil when it isn't allowed, or when the location can't be found.
    func current() async -> CLLocationCoordinate2D? {
        if let last = manager.location, Date().timeIntervalSince(last.timestamp) < Self.fresh, !denied { return last.coordinate }
        return await withCheckedContinuation { continuation in
            waiting.append(continuation)
            if waiting.count == 1 { ask() }
        }
    }

    private func ask() {
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .denied, .restricted: finish(nil)
        default: manager.requestLocation()
        }
    }

    private func finish(_ place: CLLocationCoordinate2D?) {
        let answered = waiting
        waiting = []
        answered.forEach { $0.resume(returning: place) }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        if !waiting.isEmpty, manager.authorizationStatus != .notDetermined { ask() }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        finish(locations.last?.coordinate)
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        finish(manager.location?.coordinate)
    }
}
