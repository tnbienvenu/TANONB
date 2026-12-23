// Toutes les données de ces tests sont SIMULÉES (fixtures), aucun matériel réel.
import XCTest
@testable import OptiCore

final class OptiCoreTests: XCTestCase {
    func fixture(_ name: String) throws -> Data {
        let url = try XCTUnwrap(Bundle.module.url(forResource: "Fixtures/\(name)", withExtension: nil))
        return try Data(contentsOf: url)
    }

    /// Un MacBook Air M3 conforme à l'annonce, tous contrôles manuels réussis.
    func nominalSnapshot() throws -> Snapshot {
        var s = Snapshot()
        s.hardware = Parsers.hardware(try fixture("hardware_m3.json"))
        s.battery = Parsers.power(try fixture("power_m3.json"))
        s.disks = try XCTUnwrap(Parsers.nvmeDisks(try fixture("nvme_512.json")))
        s.enrollment = Parsers.enrollment("Enrolled via DEP: No\nMDM enrollment: No\n")
        s.profiles = ProfilesInfo(count: 0, containsMDM: false)
        s.fileVaultOn = true
        s.sipEnabled = true
        s.secureBoot = "Full Security"
        return s
    }

    var allPassed: [CheckID: ManualEntry] {
        Dictionary(uniqueKeysWithValues: CheckID.allCases.filter { $0.proof == .declarative }
            .map { ($0, ManualEntry(status: .ok)) })
    }

    func results(_ s: Snapshot, expected: ExpectedSpecs = .airM3Listing,
                 manual: [CheckID: ManualEntry]? = nil, diag: String = "ADP000") -> [CheckResult] {
        Evaluator.evaluate(snapshot: s, expected: expected, manual: manual ?? allPassed, diagnosticInput: diag)
    }

    func status(_ r: [CheckResult], _ id: CheckID) -> CheckStatus? { r.first { $0.id == id }?.status }

    // MARK: parseurs

    func testHardwareParser() throws {
        let h = try XCTUnwrap(Parsers.hardware(try fixture("hardware_m3.json")))
        XCTAssertEqual(h.modelIdentifier, "Mac15,12")
        XCTAssertEqual(h.chip, "Apple M3")
        XCTAssertEqual(h.memoryBytes, 24 * 1_073_741_824)
        XCTAssertEqual(h.cores, "8:4:4")
        XCTAssertEqual(h.activationLockEnabled, false)
    }

    func testPowerAndRegistry() throws {
        var b = try XCTUnwrap(Parsers.power(try fixture("power_m3.json")))
        XCTAssertEqual(b.cycleCount, 49)
        XCTAssertEqual(b.maxCapacityPercent, 97)
        XCTAssertEqual(b.chargePercent, 62)
        XCTAssertEqual(b.chargerWatts, 30)
        Parsers.mergeRegistry(["CycleCount": 49, "DesignCapacity": 4563, "NominalChargeCapacity": 4500,
                               "Temperature": 3012], into: &b)
        XCTAssertEqual(b.temperatureCelsius, 30.12)
        XCTAssertEqual(b.rawCapacityRatioPercent, 99)
    }

    func testMalformedAndMissingData() {
        XCTAssertNil(Parsers.hardware(Data("pas du json".utf8)))
        XCTAssertNil(Parsers.power(Data("{}".utf8)))
        XCTAssertNil(Parsers.nvmeDisks(Data()))
        XCTAssertNil(Parsers.diskutilInfo(Data("Could not find disk".utf8)))
        XCTAssertEqual(Parsers.power(Data(#"{"SPPowerDataType":[]}"#.utf8))?.hasBattery, false)
        let partial = Parsers.hardware(Data(#"{"SPHardwareDataType":[{}]}"#.utf8))
        XCTAssertNil(partial?.memoryBytes)
        XCTAssertNil(partial?.activationLockEnabled)
    }

    func testVariableFormats() {
        XCTAssertEqual(Parsers.memoryBytes("8 Go"), 8 * 1_073_741_824)
        XCTAssertNil(Parsers.memoryBytes("beaucoup"))
        XCTAssertEqual(Parsers.int("95%"), 95)
        XCTAssertEqual(Parsers.int(NSNumber(value: 95)), 95)
        XCTAssertEqual(Parsers.fileVault("FileVault is Off.\n"), false)
        XCTAssertNil(Parsers.fileVault("Error: not authorized"))
        XCTAssertEqual(Parsers.sip("System Integrity Protection status: enabled.\n"), true)
        XCTAssertNil(Parsers.sip("System Integrity Protection status: unknown (Custom Configuration)."))
    }

    func testEnrollmentFormats() {
        XCTAssertEqual(Parsers.enrollment("Enrolled via DEP: Yes\nMDM enrollment: Yes (User Approved)"),
                       Enrollment(dep: true, mdm: true))
        XCTAssertEqual(Parsers.enrollment("profiles: this command requires root privileges"), Enrollment())
    }

    func testProfilesParser() {
        let empty = Parsers.profiles(Data(#"{"SPConfigurationProfileDataType":[]}"#.utf8))
        XCTAssertEqual(empty, ProfilesInfo(count: 0, containsMDM: false))
        let json = #"{"SPConfigurationProfileDataType":[{"_name":"computer","_items":[{"_name":"Entreprise","_items":[{"_name":"com.apple.mdm"}]}]}]}"#
        XCTAssertEqual(Parsers.profiles(Data(json.utf8)), ProfilesInfo(count: 1, containsMDM: true))
    }

    // MARK: capacités et confidentialité

    func testNominalCapacity() {
        XCTAssertEqual(Capacity.nominal(forBytes: 500_277_792_768), 512)
        XCTAssertEqual(Capacity.nominal(forBytes: 251_000_193_024), 256)
        XCTAssertEqual(Capacity.nominal(forBytes: 1_000_555_581_440), 1000)
        XCTAssertNil(Capacity.nominal(forBytes: 64_000_000_000))
        XCTAssertEqual(Capacity.gio(500_277_792_768), "465,9 Gio")
    }

    func testSerialIsMaskedInReport() throws {
        let s = try nominalSnapshot()
        let report = Report(snapshot: s, expected: .airM3Listing, results: results(s), mode: .full)
        let json = String(decoding: try report.json(), as: UTF8.self)
        XCTAssertFalse(json.contains("SIMULE12345X"))
        XCTAssertEqual(report.device.maskedSerial, "•••••••••45X")
    }

    func testReportRoundTrip() throws {
        let s = try nominalSnapshot()
        let report = Report(snapshot: s, expected: .airM3Listing, results: results(s), mode: .quick,
                            date: Date(timeIntervalSince1970: 1_800_000_000))
        XCTAssertEqual(try Report.load(try report.json()), report)
    }

    func testResumeAfterReboot() throws {
        let s = try nominalSnapshot()
        let inputs = SessionInputs(manual: [.screen: ManualEntry(status: .ok, note: "rien à signaler")],
                                   diagnosticCodes: "ADP000")
        let report = Report(snapshot: s, expected: .airM3Listing, results: results(s), mode: .full, inputs: inputs)
        let loaded = try Report.load(try report.json())
        XCTAssertEqual(loaded.inputs?.entries[.screen]?.note, "rien à signaler")
        XCTAssertEqual(loaded.inputs?.diagnosticCodes, "ADP000")
        XCTAssertTrue(loaded.matchesDevice(s))
        var other = s
        other.hardware?.serial = "AUTRE9999999"
        XCTAssertFalse(loaded.matchesDevice(other))
        XCTAssertFalse(loaded.matchesDevice(Snapshot()))
    }

    // MARK: règles de verdict

    func testNominalIsFavorable() throws {
        let r = results(try nominalSnapshot())
        XCTAssertEqual(r.count, CheckID.allCases.count)
        XCTAssertEqual(Set(r.map(\.id)).count, CheckID.allCases.count)
        XCTAssertEqual(Verdict.compute(r.filter { $0.status != .unavailable }), .favorable)
    }

    func testUntestedCriticalIsIncomplete() throws {
        var manual = allPassed
        manual[.keyboard] = nil
        XCTAssertEqual(Verdict.compute(results(try nominalSnapshot(), manual: manual)), .incomplete)
        XCTAssertEqual(Verdict.compute([]), .incomplete)
    }

    func testMissingExpectationsIsIncomplete() throws {
        let r = results(try nominalSnapshot(), expected: ExpectedSpecs())
        XCTAssertEqual(status(r, .ram), .notRun)
        XCTAssertEqual(Verdict.compute(r), .incomplete)
    }

    func testHardwareMismatchIsUnfavorable() throws {
        for keyPath in [\ExpectedSpecs.ramGB, \ExpectedSpecs.ssdGB] {
            var e = ExpectedSpecs.airM3Listing
            e[keyPath: keyPath] = 8
            XCTAssertEqual(Verdict.compute(results(try nominalSnapshot(), expected: e)), .unfavorable)
        }
        var e = ExpectedSpecs.airM3Listing
        e.chip = "M3 Pro"
        XCTAssertEqual(status(results(try nominalSnapshot(), expected: e), .chip), .critical)
        e.chip = "m3"
        XCTAssertEqual(status(results(try nominalSnapshot(), expected: e), .chip), .ok)
    }

    func testActivationLockAndMDMBlock() throws {
        var s = try nominalSnapshot()
        s.hardware?.activationLockEnabled = true
        XCTAssertEqual(Verdict.compute(results(s)), .unfavorable)
        for enrollment in [Enrollment(dep: true, mdm: false), Enrollment(dep: false, mdm: true),
                           Enrollment(dep: nil, mdm: true)] {
            s = try nominalSnapshot()
            s.enrollment = enrollment
            XCTAssertEqual(Verdict.compute(results(s)), .unfavorable)
        }
    }

    func testContradictoryMDMSignals() throws {
        var s = try nominalSnapshot()
        s.profiles = ProfilesInfo(count: 1, containsMDM: true)
        XCTAssertEqual(status(results(s), .mdm), .critical)
    }

    func testAccessDeniedIsNeverGreen() throws {
        var s = try nominalSnapshot()
        s.enrollment = Enrollment()
        let r = results(s)
        XCTAssertEqual(status(r, .mdm), .unavailable)
        XCTAssertEqual(Verdict.compute(r), .incomplete)
    }

    func testActivationLockUnavailableNeedsSellerReset() throws {
        var s = try nominalSnapshot()
        s.hardware?.activationLockEnabled = nil
        XCTAssertEqual(status(results(s), .activationLock), .notApplicable)
        XCTAssertNotEqual(Verdict.compute(results(s)), .incomplete)
        var manual = allPassed
        manual[.sellerReset] = nil
        XCTAssertEqual(Verdict.compute(results(s, manual: manual)), .incomplete)
    }

    func testBatteryRules() throws {
        var s = try nominalSnapshot()
        s.battery?.maxCapacityPercent = 96
        XCTAssertEqual(status(results(s), .batteryHealth), .ok)
        s.battery?.maxCapacityPercent = 90
        XCTAssertEqual(status(results(s), .batteryHealth), .warning)
        s.battery?.maxCapacityPercent = 79
        XCTAssertEqual(status(results(s), .batteryHealth), .critical)
        s = try nominalSnapshot()
        s.battery?.condition = "Check Battery"
        XCTAssertEqual(status(results(s), .batteryHealth), .critical)
        s = try nominalSnapshot()
        s.battery?.registryCycleCount = 300
        XCTAssertEqual(status(results(s), .batteryCycles), .warning)
        s.battery = BatteryInfo()
        XCTAssertEqual(status(results(s), .batteryHealth), .unavailable)
        XCTAssertEqual(Verdict.compute(results(s)), .incomplete)
    }

    func testSmartFailing() throws {
        var s = try nominalSnapshot()
        s.disks[0].smartStatus = "Failing"
        XCTAssertEqual(Verdict.compute(results(s)), .unfavorable)
    }

    func testSecondaryFailureIsOnlyReserve() throws {
        var manual = allPassed
        manual[.bluetooth] = ManualEntry(status: .critical)
        let r = results(try nominalSnapshot(), manual: manual)
        XCTAssertEqual(status(r, .bluetooth), .warning)
        XCTAssertEqual(Verdict.compute(r), .reserves)
    }

    func testDiagnosticCodes() throws {
        XCTAssertEqual(DiagnosticResult("adp000").codes, ["ADP000"])
        XCTAssertEqual(DiagnosticResult("ADP000, PPT004 ; xx").invalid, ["XX"])
        let s = try nominalSnapshot()
        XCTAssertEqual(status(results(s, diag: ""), .appleDiagnostics), .notRun)
        XCTAssertEqual(status(results(s, diag: "PPT004"), .appleDiagnostics), .critical)
        XCTAssertEqual(status(results(s, diag: "n'importe quoi"), .appleDiagnostics), .notRun)
    }

    func testCatalogUnique() {
        XCTAssertEqual(Set(MacCatalog.models.map(\.id)).count, MacCatalog.models.count)
    }
}
