import AuthenticationServices

/// Signs in on a web page that opens over the app.
@MainActor
final class SignIn: NSObject, ASWebAuthenticationPresentationContextProviding {
    private var session: ASWebAuthenticationSession?

    /// The link that the page returned to, or nil when the user closed it.
    func run(_ page: URL) async throws -> URL? {
        defer { session = nil }
        do {
            return try await withCheckedThrowingContinuation { waiting in
                let session = ASWebAuthenticationSession(url: page, callbackURLScheme: AppLink.scheme) { url, error in
                    if let url {
                        waiting.resume(returning: url)
                    } else {
                        waiting.resume(throwing: error ?? URLError(.badServerResponse))
                    }
                }
                session.presentationContextProvider = self
                self.session = session
                // When it can't start, it still calls back with an error.
                session.start()
            }
        } catch ASWebAuthenticationSessionError.canceledLogin {
            return nil
        }
    }

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.compactMap(\.keyWindow).first ?? ASPresentationAnchor()
    }
}
