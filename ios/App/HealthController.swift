import UIKit
import WebKit
import UniformTypeIdentifiers
import WidgetKit

final class HealthController: UIViewController, WKNavigationDelegate, WKScriptMessageHandlerWithReply, UIDocumentPickerDelegate {
    private var web: WKWebView!
    private let sensors = Sensors()
    private let alerts = WalkingAlerts()
    private var plan: PlanBridge!
    private var importReply: ((Any?, String?) -> Void)?
    private var exportURL: URL?
    private let entry = Bundle.main.url(forResource: "health", withExtension: "html", subdirectory: "UI")!

    override func viewDidLoad() {
        super.viewDidLoad()
        let config = WKWebViewConfiguration()
        config.userContentController.addScriptMessageHandler(self, contentWorld: .page, name: "healthHost")
        web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = self
        web.isOpaque = false
        view.backgroundColor = UIColor(red: 0.06, green: 0.05, blue: 0.08, alpha: 1)
        web.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(web)
        NSLayoutConstraint.activate([
            web.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
            web.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor),
            web.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: view.trailingAnchor)
        ])
        plan = PlanBridge(appName: "YHWH Health", presenter: self) { [weak self] detail in
            self?.web.callAsyncJavaScript("window.dispatchEvent(new CustomEvent('plan-result', {detail}));",
                arguments: ["detail": detail], in: nil, in: .page, completionHandler: nil)
        }
        web.loadFileURL(entry, allowingReadAccessTo: Bundle.main.resourceURL!)
        NotificationCenter.default.addObserver(self, selector: #selector(foreground), name: UIApplication.didBecomeActiveNotification, object: nil)
    }

    @objc private func foreground() {
        web?.evaluateJavaScript("window.dispatchEvent(new Event('health-resume'))")
    }

    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        let allowed = action.targetFrame?.isMainFrame == true && action.request.url?.standardizedFileURL == entry.standardizedFileURL
        decisionHandler(allowed ? .allow : .cancel)
    }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage,
                               replyHandler: @escaping (Any?, String?) -> Void) {
        guard message.frameInfo.isMainFrame, message.frameInfo.request.url?.standardizedFileURL == entry.standardizedFileURL,
              let body = message.body as? [String: Any], let action = body["action"] as? String else {
            replyHandler(nil, "Unknown page or action."); return
        }
        Task { @MainActor in
            do {
                switch action {
                case "plan":
                    guard let op = body["op"] as? String, let payload = body["payload"] as? String, payload.utf8.count <= 180_000 else { throw invalid() }
                    plan.command(op, payload: payload)
                    replyHandler(true, nil)
                case "snapshot":
                    guard let count = body["steps"] as? Int, let goal = body["goal"] as? Int, count >= 0,
                          (1...100000).contains(goal), let day = body["day"] as? String, day == WalkSnapshot.dateKey(Date()) else { throw invalid() }
                    if WalkSnapshot(day: day, steps: count, goal: goal).saveIfChanged() { WidgetCenter.shared.reloadTimelines(ofKind:"WalkWidget") }
                    replyHandler(true, nil)
                case "walkAlerts":
                    try await alerts.configure(body["enabled"] as? Bool == true, request: body["request"] as? Bool == true)
                    replyHandler(true, nil)
                case "healthAuthorize":
                    try await sensors.authorize()
                    replyHandler(true, nil)
                case "phone", "healthSteps", "healthSleep":
                    guard let a = body["start"] as? Double, let b = body["end"] as? Double,
                          a.isFinite, b.isFinite, a >= 0, b > a, b - a <= 370 * 86400000 else { throw invalid() }
                    let from = Date(timeIntervalSince1970: a / 1000), to = Date(timeIntervalSince1970: b / 1000)
                    if action == "phone" { replyHandler(try await sensors.phoneSteps(from: from, to: to), nil) }
                    else if action == "healthSleep" { replyHandler(try await sensors.sleepSessions(from: from, to: to), nil) }
                    else { replyHandler(try await sensors.healthSteps(from: from, to: to, hourly: body["hourly"] as? Bool ?? false), nil) }
                case "export":
                    guard let contents = body["contents"] as? String, contents.utf8.count <= 32 * 1024 * 1024,
                          let filename = body["filename"] as? String, ["yhwh-health.json","yhwh-health-tools.json","yhwh-tool.txt"].contains(filename),
                          presentedViewController == nil else { throw invalid() }
                    let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
                    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                    let url = directory.appendingPathComponent(filename)
                    do { try Data(contents.utf8).write(to: url, options: [.atomic, .completeFileProtection]) }
                    catch { try? FileManager.default.removeItem(at: directory); throw error }
                    exportURL = url
                    let picker = UIDocumentPickerViewController(forExporting: [url], asCopy: true)
                    picker.delegate = self
                    present(picker, animated: true)
                    replyHandler(true, nil)
                case "import":
                    guard presentedViewController == nil, importReply == nil else { throw invalid() }
                    importReply = replyHandler
                    let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.json, .plainText], asCopy: true)
                    picker.delegate = self
                    present(picker, animated: true)
                case "page":
                    guard presentedViewController == nil, let title = body["title"] as? String,
                          let html = body["html"] as? String, html.utf8.count <= 192_000 else { throw invalid() }
                    present(UINavigationController(rootViewController: FeaturePage(title: String(title.prefix(90)), html: html)), animated: true)
                    replyHandler(true, nil)
                case "share":
                    guard let text = body["text"] as? String, text.utf8.count <= 24000, presentedViewController == nil else { throw invalid() }
                    let chooser = UIActivityViewController(activityItems: [text], applicationActivities: nil)
                    chooser.popoverPresentationController?.sourceView = view
                    chooser.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.maxY, width: 1, height: 1)
                    present(chooser, animated: true)
                    replyHandler(true, nil)
                default: throw invalid()
                }
            } catch { replyHandler(nil, error.localizedDescription) }
        }
    }

    private func invalid() -> NSError {
        NSError(domain: "YHWH.Health", code: 1, userInfo: [NSLocalizedDescriptionKey: "This request could not be opened."])
    }

    private func clearExport() {
        if let exportURL { try? FileManager.default.removeItem(at: exportURL.deletingLastPathComponent()) }
        exportURL = nil
    }

    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
        clearExport()
        importReply?(nil, "Import cancelled.")
        importReply = nil
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        clearExport()
        guard let reply = importReply else { return }
        importReply = nil
        guard let url = urls.first else { reply(nil, "Import cancelled."); return }
        do {
            defer { try? FileManager.default.removeItem(at: url) }
            let bytes = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? Int.max
            guard bytes <= 32 * 1024 * 1024 else { throw invalid() }
            reply(try String(contentsOf: url, encoding: .utf8), nil)
        } catch { reply(nil, error.localizedDescription) }
    }
}
