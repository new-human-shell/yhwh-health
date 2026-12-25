import CoreMotion
import HealthKit

enum SensorFailure: LocalizedError {
    case unavailable(String)
    var errorDescription: String? {
        if case .unavailable(let text) = self { return text }
        return nil
    }
}

final class Sensors {
    private let motion = CMPedometer()
    private let health = HKHealthStore()
    private let steps = HKQuantityType.quantityType(forIdentifier: .stepCount)!
    private let sleep = HKCategoryType.categoryType(forIdentifier: .sleepAnalysis)!

    func phoneSteps(from start: Date, to end: Date) async throws -> Int {
        guard CMPedometer.isStepCountingAvailable() else {
            throw SensorFailure.unavailable("This device has no available step counter.")
        }
        return try await withCheckedThrowingContinuation { continuation in
            motion.queryPedometerData(from: start, to: end) { data, error in
                if let error { continuation.resume(throwing: error) }
                else { continuation.resume(returning: data?.numberOfSteps.intValue ?? 0) }
            }
        }
    }

    func authorize() async throws {
        guard HKHealthStore.isHealthDataAvailable() else {
            throw SensorFailure.unavailable("Apple Health is unavailable on this device.")
        }
        try await health.requestAuthorization(toShare: [], read: [steps, sleep])
    }

    func healthSteps(from start: Date, to end: Date, hourly: Bool) async throws -> [[String: Any]] {
        let range = HKQuery.predicateForSamples(withStart: start, end: end)
        let interval = hourly ? DateComponents(hour: 1) : DateComponents(day: 1)
        return try await withCheckedThrowingContinuation { continuation in
            let query = HKStatisticsCollectionQuery(quantityType: steps, quantitySamplePredicate: range,
                options: .cumulativeSum, anchorDate: start, intervalComponents: interval)
            query.initialResultsHandler = { _, collection, error in
                if let error { continuation.resume(throwing: error); return }
                var rows = [[String: Any]]()
                collection?.enumerateStatistics(from: start, to: end.addingTimeInterval(-0.001)) { item, _ in
                    if let sum = item.sumQuantity() {
                        rows.append(["time": item.startDate.timeIntervalSince1970 * 1000,
                                     "count": Int(sum.doubleValue(for: .count()).rounded())])
                    }
                }
                continuation.resume(returning: rows)
            }
            health.execute(query)
        }
    }

    func sleepSessions(from start: Date, to end: Date) async throws -> [[String: Double]] {
        let range = HKQuery.predicateForSamples(withStart: start, end: end)
        let asleep: Set<Int> = [HKCategoryValueSleepAnalysis.asleepUnspecified.rawValue,
                                HKCategoryValueSleepAnalysis.asleepREM.rawValue,
                                HKCategoryValueSleepAnalysis.asleepCore.rawValue,
                                HKCategoryValueSleepAnalysis.asleepDeep.rawValue]
        return try await withCheckedThrowingContinuation { continuation in
            let sort = NSSortDescriptor(key: HKSampleSortIdentifierStartDate, ascending: true)
            let query = HKSampleQuery(sampleType: sleep, predicate: range, limit: HKObjectQueryNoLimit, sortDescriptors: [sort]) { _, samples, error in
                if let error { continuation.resume(throwing: error); return }
                var rows = [[String: Double]]()
                for case let sample as HKCategorySample in samples ?? [] where asleep.contains(sample.value) {
                    rows.append(["start": sample.startDate.timeIntervalSince1970 * 1000,
                                 "end": sample.endDate.timeIntervalSince1970 * 1000])
                }
                continuation.resume(returning: rows)
            }
            health.execute(query)
        }
    }
}
