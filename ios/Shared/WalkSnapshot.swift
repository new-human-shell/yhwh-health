import Foundation

struct WalkSnapshot: Codable, Equatable {
    var day: String
    var steps: Int
    var goal: Int
    static let group = "group.org.ld0.yhwh-health"
    private static let key = "walk.widget"

    static func dateKey(_ date: Date) -> String {
        let c = Calendar(identifier: .gregorian).dateComponents(in: .current, from: date)
        return String(format: "%04d-%02d-%02d", c.year ?? 0,c.month ?? 0,c.day ?? 0)
    }
    static func load(at date: Date) -> WalkSnapshot {
        let today = dateKey(date)
        let saved = UserDefaults(suiteName: group)?.data(forKey: key).flatMap { try? JSONDecoder().decode(Self.self, from: $0) }
        if let saved, saved.day == today { return saved }
        return WalkSnapshot(day: today, steps: 0, goal: saved?.goal ?? 6000)
    }
    func saveIfChanged() -> Bool {
        guard let store = UserDefaults(suiteName: Self.group), let data = try? JSONEncoder().encode(self) else { return false }
        if let previous=store.data(forKey: Self.key), (try? JSONDecoder().decode(Self.self,from: previous)) == self { return false }
        store.set(data, forKey: Self.key)
        return true
    }
}
