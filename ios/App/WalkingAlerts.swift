import CoreMotion
import UIKit
import UserNotifications

/// Only live iPhone readings enter the detector; imported or retrospective intervals are ignored.
final class WalkingAlerts {
    private let pedometer = CMPedometer()
    private var events = [(Date,Int)]()
    private var lastTotal = 0
    private var started = false
    private var sessionSteps = 0
    private var active = false
    private var generation = 0
    private var finish: Timer?
    private let flag = "liveWalkAlerts"

    init() {
        NotificationCenter.default.addObserver(self, selector: #selector(foreground), name:UIApplication.didBecomeActiveNotification, object:nil)
        NotificationCenter.default.addObserver(self, selector: #selector(stop), name:UIApplication.willResignActiveNotification, object:nil)
    }
    func configure(_ enabled: Bool, request: Bool) async throws {
        if request && enabled {
            let accepted = try await UNUserNotificationCenter.current().requestAuthorization(options:[.alert,.sound])
            guard accepted else { throw SensorFailure.unavailable("Allow walking notifications in iPhone Settings.") }
        }
        UserDefaults.standard.set(enabled, forKey: flag)
        if enabled { foreground() } else { stop() }
    }
    @objc private func foreground() {
        guard UserDefaults.standard.bool(forKey:flag), !active, CMPedometer.isStepCountingAvailable(),
              UIApplication.shared.applicationState == .active else { return }
        active = true
        let stamp = generation
        pedometer.startUpdates(from:Date()) { [weak self] data, _ in
            guard let data else { return }
            DispatchQueue.main.async { if self?.generation == stamp { self?.record(data) } }
        }
    }
    @objc private func stop() {
        generation += 1
        active=false
        pedometer.stopUpdates()
        finish?.invalidate(); finish=nil
        started=false;events=[];sessionSteps=0;lastTotal=0
    }
    private func record(_ data: CMPedometerData) {
        let now=data.endDate, count=data.numberOfSteps.intValue, delta=count-lastTotal
        lastTotal=count
        guard active, delta>0, abs(now.timeIntervalSinceNow)<45 else { return }
        if !started, let prev=events.last, now.timeIntervalSince(prev.0)>45 {events=[]}
        events.append((now,delta))
        events.removeAll {now.timeIntervalSince($0.0)>120}
        if started { sessionSteps+=delta }
        else if let first=events.first, now.timeIntervalSince(first.0)>=45 {
            let steps=events.reduce(0){$0+$1.1}
            if steps>=60 {started=true;sessionSteps=steps;notify("Walk started", "Counting your steps.")}
        }
        finish?.invalidate()
        if started {
            finish=Timer.scheduledTimer(withTimeInterval:180,repeats:false){ [weak self] _ in
                guard let self, self.started, self.active else {return}
                self.notify("Walk finished", "\(self.sessionSteps.formatted()) steps")
                self.started=false;self.sessionSteps=0;self.events=[]
            }
        }
    }
    private func notify(_ title: String,_ body:String){
        let content=UNMutableNotificationContent();content.title=title;content.body=body;content.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier:UUID().uuidString,content:content,trigger:nil))
    }
}
