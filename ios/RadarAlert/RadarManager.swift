import Foundation
import CoreBluetooth
import UserNotifications
import UIKit
import AVFoundation
import AudioToolbox

final class RadarManager: NSObject, ObservableObject, CBCentralManagerDelegate, CBPeripheralDelegate, UNUserNotificationCenterDelegate {
    static let svc = CBUUID(string: "8CE5CC01-0A4D-11E9-AB14-D663BD873D93")
    static let u02 = CBUUID(string: "8CE5CC02-0A4D-11E9-AB14-D663BD873D93")
    static let u03 = CBUUID(string: "8CE5CC03-0A4D-11E9-AB14-D663BD873D93")
    static let batSvc = CBUUID(string: "180F")
    static let batChar = CBUUID(string: "2A19")

    @Published var status = "Nepřipojeno" { didSet { watchConnecting() } }
    static let outOfRange = "Radar není v dosahu. Po zapnutí se připojí sám."
    private var connectingTimeout: DispatchWorkItem?

    // CoreBluetooth čeká na radar donekonečna, proto se po 30 s mění jen text, pokus běží dál
    private func watchConnecting() {
        connectingTimeout?.cancel()
        guard status == "Připojuji…" else { return }
        let w = DispatchWorkItem { [weak self] in self?.status = RadarManager.outOfRange }
        connectingTimeout = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 30, execute: w)
    }
    @Published var alert = false
    @Published private(set) var ending = false          // auta už zmizela, výstraha jen dobíhá
    @Published private(set) var passedNear = false      // poslední auto, které zmizelo, bylo do 20 m
    @Published var found: [CBPeripheral] = []
    @Published var logLines: [String] = []
    static let toneNames = ["Dvojitý tón", "Siréna", "Ostré pípání", "Hluboký bzučák",
                            "Krátké pípnutí", "Stoupající tón", "Klesající tón",
                            "Mírné pípání", "Rychlá čtyři pípnutí", "Střídavé pípání",
                            "Sonar", "Klakson", "Stoupající trojtón", "Zvonek",
                            "Pulzující bzučák", "Couvání", "Kulatý bzučák", "Auto pryč"]
    @Published var tone: Int = RadarManager.saved("tone", 0) {
        didSet { UserDefaults.standard.set(tone, forKey: "tone") }
    }
    @Published var toneConnect: Int = RadarManager.saved("toneConnect", 5) {
        didSet { UserDefaults.standard.set(toneConnect, forKey: "toneConnect") }
    }
    @Published var toneDisconnect: Int = RadarManager.saved("toneDisconnect", 6) {
        didSet { UserDefaults.standard.set(toneDisconnect, forKey: "toneDisconnect") }
    }
    static func saved(_ key: String, _ def: Int) -> Int {
        let v = UserDefaults.standard.object(forKey: key) as? Int ?? def
        return (v >= 0 && v < toneNames.count) ? v : def
    }
    @Published var repeatMode: Int = RadarManager.saved("repeatMode", 1) {
        didSet { UserDefaults.standard.set(repeatMode, forKey: "repeatMode") }
    }
    @Published var holdSec: Int = RadarManager.saved("holdSec", 10) {
        didSet { UserDefaults.standard.set(holdSec, forKey: "holdSec") }
    }
    @Published var packets = 0
    @Published var battery = -1
    @Published var lightMode = -1
    @Published var modeList: [Int] = (UserDefaults.standard.string(forKey: "mode_list") ?? "").split(separator: ",").compactMap { Int($0) }
    @Published var modeBusy = ""
    @Published var brakeMask = -1        // brzdové světlo po režimech (bit n = režim n), -1 neznámé
    @Published var brakeBusy = false
    @Published var brakeNote = ""
    private var brakeReading = false
    private(set) var brakeWant = 0
    private var brakeOld = 0
    private var brakeForm = 0
    private var brakeToken = 0
    @Published var radarHw: String = UserDefaults.standard.string(forKey: "hw_name") ?? ""
    @Published var radarCustom: String = UserDefaults.standard.string(forKey: "radar_custom") ?? ""
    @Published var radarCustomId: String = UserDefaults.standard.string(forKey: "radar_custom_id") ?? ""
    @Published var radarId: String = UserDefaults.standard.string(forKey: "radarUUID") ?? ""
    @Published var diffRadar = false
    @Published var diffPrompt = false
    @Published var modeStep = 0
    @Published var modeSteps = 0
    private var modeTarget = -1
    private var learnStart = -1
    private var learnList: [Int] = []
    private var modeToken = 0
    @Published var noData = false
    @Published var carCount = 0
    @Published var replaying = false
    private var replayTimer: Timer?
    @Published var carDist = -1
    @Published var carSpeed = -1
    @Published var carEta = -1
    private var lastUnits = -1
    // obrazovka zhasne hned po projetí, zvuk bere vracející se auto jako nové až po holdSec
    private var episode = false
    private(set) var episodes = 0
    private(set) var shownCount = 1
    private(set) var shownDist = -1
    private(set) var shownDists: [Int] = []
    private(set) var shownSpeed = -1
    private(set) var shownEta = -1
    @Published var carDists: [Int] = []      // všechna auta, nejbližší první

    /// b[4] má 2 bity na cíl, b[6...8] po 6 bitech vzdálenost (jednotka 3,125 m), jako ANT+ radar.
    private static func distances(_ b: [UInt8]) -> [Int] {
        var r: Int = Int(b[6])
        r |= Int(b[7]) << 8
        r |= Int(b[8]) << 16
        let mask: Int = Int(b[4])
        var out: [Int] = []
        for i in 0..<4 {
            let level: Int = (mask >> (2 * i)) & 3
            if level == 0 { continue }
            let units: Int = (r >> (6 * i)) & 63
            out.append(Int((Double(units) * 3.125).rounded()))
        }
        return out.sorted()
    }

    private func clearCars() {
        if carCount != 0 || carSpeed != -1 {
            passedNear = closest <= 20
            carCount = 0; carDists = []; carDist = -1; carSpeed = -1; carEta = -1; lastUnits = -1
        }
    }

    private func updateCars(_ b: [UInt8]) {
        let n = b[4].nonzeroBitCount
        if n == 0 { clearCars(); return }
        lastUnits = n == 1 ? Int(b[6]) : -1
        let sp = Int(b[9])
        var s = sp & 0x0f
        if s == 0 { s = (sp >> 4) & 0x0f }
        if s > 0 { carSpeed = Int((Double(s) * 11.5).rounded()) }
        if n == 1 {
            let u = Int(b[6])
            carDist = Self.distances(b).first ?? -1
            if s > 0 { carEta = Int((Double(u) / Double(s)).rounded()) }
        } else {
            carDist = -1
            carEta = -1
        }
        shownCount = n
        shownDist = carDist
        carDists = Self.distances(b)
        shownDists = carDists
        shownSpeed = carSpeed
        shownEta = carEta
        carCount = n
    }
    private var lastData = Date()
    private var lastRestart = Date.distantPast
    private var noDataWarned = false
    private var watchTimer: Timer?

    static func lightName(_ m: Int) -> String {
        switch m {
        case 0: return "Stálé světlo"
        case 1: return "Blikání"
        case 2: return "Pulzování"
        case 3: return "Režim peloton"
        case 4: return "Střídání (rotace)"
        case 5: return "Rychlé blikání"
        case 6: return "Samostatný radar"
        default: return m < 0 ? "–" : "Neznámý režim (kód \(m))"
        }
    }

    private func startWatch() {
        lastData = Date()
        watchTimer?.invalidate()
        watchTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            self?.watchTick()
        }
    }

    private func stopWatch() {
        clearCars()
        watchTimer?.invalidate()
        watchTimer = nil
        noDataWarned = false
        if !modeBusy.isEmpty { modeEnd() }
        brakeDone("Radar se odpojil.")
        brakeMask = -1
        noData = false
        lightMode = -1
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["nodata"])
    }

    private func watchTick() {
        let now = Date()
        let silent = now.timeIntervalSince(lastData)
        guard silent > 5 else { return }
        if !noData {
            noData = true
            log("bez dat 5 s")
        }
        if now.timeIntervalSince(lastRestart) > 10, let p = peripheral, let c = c02 {
            lastRestart = now
            log("restart proudu")
            p.writeValue(Data([0x57, 0x09, 0x00]), for: c, type: .withoutResponse)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) {
                p.writeValue(Data([0x57, 0x09, 0x01]), for: c, type: .withoutResponse)
            }
        }
        if silent > 20 && !noDataWarned {
            noDataWarned = true
            play(toneDisconnect, vibrate: true)
            let content = UNMutableNotificationContent()
            content.title = "Radar nehlídá"
            content.body = "Z radaru nechodí data."
            content.sound = nil
            let req = UNNotificationRequest(identifier: "nodata", content: content, trigger: nil)
            UNUserNotificationCenter.current().add(req, withCompletionHandler: nil)
        }
    }
    private var linked = false
    private var batteryChar: CBCharacteristic?
    private var batteryTimer: Timer?
    @Published var lastPacket = ""

    private var central: CBCentralManager!
    private var peripheral: CBPeripheral?
    private var c02: CBCharacteristic?
    private var c03: CBCharacteristic?
    private var lastHit = Date.distantPast
    private var closest = 999      // nejbližší auto od posledního tónu „auto pryč“
    private var lastNotif = Date.distantPast
    private var lastBeep = Date.distantPast
    private var players: [Int: AVAudioPlayer] = [:]
    private var lastHex = ""
    private var idleCount = 0
    private var userDisconnected = false
    private let savedKey = "radarUUID"
    private var holdSeconds: TimeInterval { TimeInterval(holdSec) }

    override init() {
        super.init()
        central = CBCentralManager(delegate: self, queue: nil,
                                   options: [CBCentralManagerOptionRestoreIdentifierKey: "radar-central"])
        let nc = UNUserNotificationCenter.current()
        nc.delegate = self
        nc.requestAuthorization(options: [.alert, .sound]) { _, _ in }
        activateAudio()
    }

    private func activateAudio() {
        let s = AVAudioSession.sharedInstance()
        try? s.setCategory(.playback, mode: .default, options: [.mixWithOthers])
        try? s.setActive(true)
    }

    private func player(for k: Int) -> AVAudioPlayer? {
        if let p = players[k] { return p }
        guard let p = try? AVAudioPlayer(data: makeTone(k)) else { return nil }
        p.volume = 1.0
        p.prepareToPlay()
        players[k] = p
        return p
    }

    private func play(_ k: Int, vibrate: Bool, volume: Float = 1) {
        activateAudio()
        let p = player(for: k)
        p?.currentTime = 0
        p?.volume = volume
        p?.play()
        if vibrate { AudioServicesPlaySystemSound(kSystemSoundID_Vibrate) }
    }

    var soundPlaying: Bool { players.values.contains { $0.isPlaying } }

    func testSound(_ k: Int, volume: Float = 1) {
        play(k, vibrate: false, volume: volume)
    }

    private static let durs: [Double] = [0.45, 0.7, 0.44, 0.45, 0.15, 0.4, 0.4,
                                         0.44, 0.43, 0.44, 0.7, 0.5, 0.42, 0.9,
                                         0.6, 0.64, 0.45, 0.66]

    private static func sn(_ x: Double) -> Double { sin(2.0 * Double.pi * x) }

    private static func beeps(_ t: Double, _ f: (Int) -> Double, _ on: Double, _ off: Double,
                              _ count: Int, _ fade: Double) -> Double {
        let k = Int(t / (on + off))
        let g = t - Double(k) * (on + off)
        if k >= count || g >= on { return 0 }
        let e = min(1.0, min(g / fade, (on - g) / fade))
        return e * sn(f(k) * t)
    }

    private static func square(_ t: Double, _ h: Int) -> Double {
        var v = 0.0
        var k = 1
        while k <= h { v += sn(400.0 * Double(k) * t) / Double(k); k += 2 }
        return v * 0.85
    }

    private static func triangle(_ t: Double) -> Double {
        var v = 0.0
        var sg = 1.0
        var k = 1
        while k <= 7 { v += sg * sn(400.0 * Double(k) * t) / Double(k * k); sg = -sg; k += 2 }
        return v * 1.1
    }

    private static func sample(_ k: Int, _ t: Double, _ dur: Double) -> Double {
        switch k {
        case 1: return sn(600.0 * t + 450.0 * t * t / dur)
        case 2: return beeps(t, { _ in 2500.0 }, 0.12, 0.04, 3, 0.006)
        case 3: return square(t, 5)
        case 4: return sn(1200.0 * t)
        case 5: return sn(700.0 * t + 350.0 * t * t / dur)
        case 6: return sn(1400.0 * t - 350.0 * t * t / dur)
        case 7: return beeps(t, { _ in 2000.0 }, 0.12, 0.04, 3, 0.008)
        case 8: return beeps(t, { _ in 2800.0 }, 0.07, 0.05, 4, 0.005)
        case 9: return beeps(t, { $0 % 2 == 1 ? 2800.0 : 2200.0 }, 0.12, 0.04, 3, 0.006)
        case 10:
            let g = t.truncatingRemainder(dividingBy: 0.32)
            return t < 0.64 ? sn(1800.0 * t) * exp(-g * 14.0) : 0.0
        case 11: return 0.5 * (sn(400.0 * t) + sn(500.0 * t))
        case 12:
            let i = min(Int(t / 0.14), 2)
            let g = t.truncatingRemainder(dividingBy: 0.14)
            let on = 0.11, f = 0.012
            if g >= on { return 0 }
            return min(1.0, min(g / f, (on - g) / f)) * sn([1200.0, 1600.0, 2000.0][i] * g)
        case 13: return exp(-t * 5.0) * (sn(2400.0 * t) + 0.6 * sn(3620.0 * t)) / 1.6
        case 14: return sn(800.0 * t) * (0.55 + 0.45 * sn(12.0 * t))
        case 15: return sn((Int(t / 0.08) % 2 == 1 ? 2300.0 : 1500.0) * t)
        case 16: return triangle(t)
        case 17:
            // klesající dvojtón: poslední auto zmizelo z radaru
            // ticho na začátku: výstup se probouzí a začátek tónu by se zadrhl
            let x = t - 0.25
            let first = x < 0.18
            let g = first ? x : x - 0.18
            let on = first ? 0.14 : 0.18
            if x < 0 || g >= on { return 0 }
            let env: Double = min(1.0, min(g, on - g) / 0.012)
            return env * sn((first ? 1200.0 : 800.0) * g)
        default:
            let ts = 0.22
            return t < ts ? sn(1000.0 * t) : sn(1000.0 * ts + 1500.0 * (t - ts))
        }
    }

    private func makeTone(_ k: Int) -> Data {
        let rate = 44100
        let dur: Double = (k >= 0 && k < RadarManager.durs.count) ? RadarManager.durs[k] : 0.45
        let n = Int(Double(rate) * dur)
        var pcm = [Int16](repeating: 0, count: n)
        for i in 0..<n {
            let t = Double(i) / Double(rate)
            let env = min(1.0, min(t, dur - t) / 0.006)
            let v = RadarManager.sample(k, t, dur)
            pcm[i] = Int16(max(-1.0, min(1.0, 0.95 * env * v)) * 32767.0)
        }
        var d = Data()
        func u32(_ v: UInt32) { var x = v.littleEndian; d.append(Data(bytes: &x, count: 4)) }
        func u16(_ v: UInt16) { var x = v.littleEndian; d.append(Data(bytes: &x, count: 2)) }
        d.append("RIFF".data(using: .ascii)!)
        u32(UInt32(36 + n * 2))
        d.append("WAVE".data(using: .ascii)!)
        d.append("fmt ".data(using: .ascii)!)
        u32(16); u16(1); u16(1); u32(UInt32(rate)); u32(UInt32(rate * 2)); u16(2); u16(16)
        d.append("data".data(using: .ascii)!)
        u32(UInt32(n * 2))
        pcm.withUnsafeBufferPointer { d.append(Data(buffer: $0)) }
        return d
    }

    /// Rychlost v km/h, nil bez čerstvé GPS polohy.
    var speedKmh: () -> Double? = { nil }

    /// Podle rychlosti: do 10 km/h poloviční, od 25 km/h plná; bez GPS plná.
    private var alarmVolume: Float {
        guard UserDefaults.standard.bool(forKey: "speedVol"), let v = speedKmh() else { return 1 }
        return Float(min(1, max(0.5, 0.5 + (v - 10) / 30)))
    }

    private func alarm() {
        play(tone, vibrate: true, volume: alarmVolume)
        if UIApplication.shared.applicationState == .active {
            UINotificationFeedbackGenerator().notificationOccurred(.warning)
        }
    }

    // MARK: log
    private func stamp() -> String {
        let f = DateFormatter()
        f.dateFormat = "HH:mm:ss.SSS"
        return f.string(from: Date())
    }
    func log(_ s: String) {
        logLines.append(stamp() + "  " + s)
        if logLines.count > 1500 { logLines.removeFirst(300) }
    }
    func copyLog() {
        UIPasteboard.general.string = logLines.joined(separator: "\n")
    }

    // MARK: název radaru (vlastní jméno je vázané na identifikátor radaru)
    var hasLast: Bool { !radarId.isEmpty }
    var ownName: String { (!radarCustom.isEmpty && radarCustomId == radarId) ? radarCustom : "" }
    var radarTitle: String { ownName.isEmpty ? "Magene L508" : ownName }
    var radarLine: String { radarHw.isEmpty ? radarTitle : radarTitle + " · " + radarHw }
    var radarShort: String { ownName.isEmpty ? (radarHw.isEmpty ? "radar" : radarHw) : ownName }

    func setCustomName(_ name: String) {
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if n.isEmpty || radarId.isEmpty { clearCustomName(); return }
        radarCustom = n
        radarCustomId = radarId
        UserDefaults.standard.set(n, forKey: "radar_custom")
        UserDefaults.standard.set(radarId, forKey: "radar_custom_id")
        diffRadar = false
        diffPrompt = false
    }

    func clearCustomName() {
        radarCustom = ""
        radarCustomId = ""
        UserDefaults.standard.removeObject(forKey: "radar_custom")
        UserDefaults.standard.removeObject(forKey: "radar_custom_id")
        diffRadar = false
        diffPrompt = false
    }

    func reconnectLast() { reconnectSaved() }

    private func noteConnected(_ p: CBPeripheral) {
        radarId = p.identifier.uuidString
        UserDefaults.standard.set(radarId, forKey: savedKey)
        if let n = p.name, !n.isEmpty {
            radarHw = n
            UserDefaults.standard.set(n, forKey: "hw_name")
        }
        diffRadar = !radarCustom.isEmpty && !radarCustomId.isEmpty && radarCustomId != radarId
        if diffRadar {
            log("jiný radar než pojmenovaný: " + radarHw)
            if UIApplication.shared.applicationState == .active {
                diffPrompt = true
            } else {
                let c = UNMutableNotificationContent()
                c.title = "Připojen jiný radar"
                c.body = "Připojen \(radarHw), ne \(radarCustom)"
                UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "diffradar", content: c, trigger: nil))
            }
        }
    }

    // MARK: connection
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        log("Bluetooth stav \(central.state.rawValue)")
        guard central.state == .poweredOn else {
            status = "Zapni Bluetooth"
            return
        }
        reconnectSaved()
    }

    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        if let list = dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral], let p = list.first {
            peripheral = p
            p.delegate = self
        }
    }

    private func reconnectSaved() {
        if let p = peripheral {
            userDisconnected = false
            if p.state == .disconnected { central.connect(p, options: nil) }
            status = "Připojuji…"
            return
        }
        guard let s = UserDefaults.standard.string(forKey: savedKey), let id = UUID(uuidString: s),
              let p = central.retrievePeripherals(withIdentifiers: [id]).first else {
            status = "Klepni na Hledat radar"
            return
        }
        connect(p)
    }

    func startScan() {
        if linked {
            log("hledání ignorováno, radar je připojen")
            return
        }
        guard central.state == .poweredOn else { status = "Zapni Bluetooth"; return }
        found = []
        status = "Hledám…"
        central.scanForPeripherals(withServices: nil, options: nil)
        DispatchQueue.main.asyncAfter(deadline: .now() + 15) { [weak self] in
            guard let self = self else { return }
            self.central.stopScan()
            if self.peripheral == nil { self.status = self.found.isEmpty ? "Radar nenalezen" : "Vyber radar" }
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData: [String: Any], rssi RSSI: NSNumber) {
        guard let name = p.name, !name.isEmpty else { return }
        if !found.contains(where: { $0.identifier == p.identifier }) {
            found.append(p)
            found.sort { ($0.name ?? "").contains("39048") && !($1.name ?? "").contains("39048") }
        }
    }

    func connect(_ p: CBPeripheral) {
        central.stopScan()
        found = []
        userDisconnected = false
        peripheral = p
        p.delegate = self
        UserDefaults.standard.set(p.identifier.uuidString, forKey: savedKey)
        radarId = p.identifier.uuidString
        if let n = p.name, !n.isEmpty { radarHw = n; UserDefaults.standard.set(n, forKey: "hw_name") }
        status = "Připojuji…"
        central.connect(p, options: nil)
    }

    func disconnect() {
        userDisconnected = true
        if let p = peripheral, let c = c02 {
            p.writeValue(Data([0x57, 0x09, 0x00]), for: c, type: .withoutResponse)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { [weak self] in
                if let p = self?.peripheral { self?.central.cancelPeripheralConnection(p) }
            }
        }
        alert = false
        episode = false
        status = "Odpojeno"
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        logLines.removeAll()
        packets = 0
        log("připojeno k \(p.name ?? "?")")
        noteConnected(p)
        play(toneConnect, vibrate: true)
        let nc = UNUserNotificationCenter.current()
        nc.removePendingNotificationRequests(withIdentifiers: ["disc-1", "disc-2"])
        nc.removeDeliveredNotifications(withIdentifiers: ["disc-0", "disc-1", "disc-2"])
        status = "Připojeno, zjišťuji služby…"
        p.delegate = self
        p.discoverServices([RadarManager.svc, RadarManager.batSvc])
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        log("připojení selhalo: \(error?.localizedDescription ?? "?")")
        if !userDisconnected { central.connect(p, options: nil) }
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
        log("odpojeno")
        diffRadar = false
        diffPrompt = false
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["diffradar"])
        alert = false
        episode = false
        linked = false
        c02 = nil
        c03 = nil
        batteryChar = nil
        batteryTimer?.invalidate()
        batteryTimer = nil
        battery = -1
        stopWatch()
        if userDisconnected {
            status = "Odpojeno"
            play(toneDisconnect, vibrate: true)
        } else {
            status = "Radar odpojen, nehlídá!"
            warnDisconnected()
            central.connect(p, options: nil)
        }
    }

    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard let s = p.services?.first(where: { $0.uuid == RadarManager.svc }) else {
            status = "Služba radaru nenalezena"
            log("služba 8CE5CC01 nenalezena")
            return
        }
        p.discoverCharacteristics(nil, for: s)
        if let b = p.services?.first(where: { $0.uuid == RadarManager.batSvc }) {
            p.discoverCharacteristics([RadarManager.batChar], for: b)
        }
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        if service.uuid == RadarManager.batSvc {
            for c in service.characteristics ?? [] where c.uuid == RadarManager.batChar {
                batteryChar = c
                p.readValue(for: c)
                batteryTimer?.invalidate()
                batteryTimer = Timer.scheduledTimer(withTimeInterval: 300, repeats: true) { [weak self] _ in
                    if let p = self?.peripheral, let c = self?.batteryChar { p.readValue(for: c) }
                }
            }
            return
        }
        for c in service.characteristics ?? [] {
            if c.uuid == RadarManager.u02 { c02 = c }
            if c.uuid == RadarManager.u03 { c03 = c }
        }
        guard let a = c02, let b = c03 else { return }
        p.setNotifyValue(true, for: a)
        p.setNotifyValue(true, for: b)
        status = "Spouštím radar…"
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
            self?.startRadar()
        }
    }

    // MARK: start sequence (zachyceno z Magene Utility)
    func startRadar() {
        guard let a = c02, let b = c03 else { return }
        let steps: [(CBCharacteristic, [UInt8])] = [
            (b, [0x51, 0x2b, 0x03, 0x00, 0xff, 0xff, 0xff]),
            (b, [0x51, 0x21, 0x04, 0x00, 0xff, 0xff, 0xff, 0x00]),
            (b, [0x51, 0x22, 0x03, 0x00, 0x00, 0x01, 0xff]),
            (b, [0x51, 0x22, 0x03, 0x00, 0x01, 0x33, 0xff]),
            (a, [0x57, 0x0b, 0x00]),
            (a, [0x57, 0x02]),
            (a, [0x57, 0x0c, 0x00]),
            (a, [0x57, 0x0d, 0x00]),
            (a, [0x57, 0x44, 0x00]),
            (a, [0x57, 0x00]),
            (a, [0x57, 0x0a, 0x00]),
            (a, [0x57, 0x09, 0x01])
        ]
        runSteps(steps, 0)
    }

    private func runSteps(_ steps: [(CBCharacteristic, [UInt8])], _ i: Int) {
        guard let p = peripheral else { return }
        if i >= steps.count {
            linked = true
            found = []
            status = "Radar běží"
            log("start odeslán")
            startWatch()
            return
        }
        let bytes = steps[i].1
        p.writeValue(Data(bytes), for: steps[i].0, type: .withoutResponse)
        log(">> " + hex(bytes))
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { [weak self] in
            self?.runSteps(steps, i + 1)
        }
    }

    // MARK: data
    private func hex(_ b: [UInt8]) -> String {
        b.map { String(format: "%02x", $0) }.joined(separator: " ")
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error: Error?) {
        guard let d = c.value else { return }
        if c.uuid == RadarManager.batChar {
            if let f = d.first {
                battery = Int(f)
                log("baterie radaru \(battery) %")
            }
            return
        }
        stopReplay(); handle([UInt8](d))
    }

    // radar drží seznam zapnutých režimů jako bitovou masku (57 0b 00 -> 57 0b 00 MM, bit n = režim n)
    func requestModes() {
        guard let p = peripheral, let c = c02 else { return }
        p.writeValue(Data([0x57, 0x0b, 0x00]), for: c, type: .withoutResponse)
        log(">> 57 0b 00 (zapnuté režimy)")
    }

    private func gotModeMask(_ mask: Int) {
        let list = (0...7).filter { (mask >> $0) & 1 == 1 }
        if list.isEmpty { return }
        modeList = list
        UserDefaults.standard.set(list.map(String.init).joined(separator: ","), forKey: "mode_list")
        log("zapnuté režimy (maska " + String(mask, radix: 16) + "): " + list.map { RadarManager.lightName($0) }.joined(separator: ", "))
    }

    // MARK: brzdové světlo
    // Zápis není zachycený z oficiální appky, je odhadnutý, proto se po každém zápisu hodnota přečte zpátky.
    func setBrake(_ mode: Int, _ on: Bool) {
        guard peripheral != nil, c02 != nil, brakeMask >= 0, !brakeBusy, modeBusy.isEmpty else { return }
        let want = on ? brakeMask | (1 << mode) : brakeMask & ~(1 << mode)
        if want == brakeMask { return }
        brakeBusy = true
        brakeNote = ""
        brakeWant = want
        brakeOld = brakeMask
        brakeForm = 0
        brakeSend()
    }

    private func brakeSend() {
        guard let p = peripheral, let c = c02 else { brakeDone("Radar se odpojil."); return }
        brakeReading = false
        brakeToken += 1
        let t = brakeToken
        let v = UInt8(brakeWant & 0xff)
        let cmd: [UInt8] = brakeForm == 0 ? [0x57, 0x0c, 0x01, v, 0, 0, 0] : [0x57, 0x0c, 0x01, v]
        p.writeValue(Data(cmd), for: c, type: .withoutResponse)
        log(">> " + hex(cmd) + " (brzdové světlo)")
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { [weak self] in
            guard let s = self, s.brakeToken == t, s.brakeBusy, let p = s.peripheral, let c = s.c02 else { return }
            s.brakeReading = true
            p.writeValue(Data([0x57, 0x0c, 0x00]), for: c, type: .withoutResponse)
            s.log(">> 57 0c 00")
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 4) { [weak self] in
            guard let s = self, s.brakeToken == t, s.brakeBusy else { return }
            s.brakeDone("Radar neodpověděl, stav ověř v oficiální appce.")
        }
    }

    private func brakeCheck() {
        brakeReading = false
        if brakeMask == brakeWant { brakeDone("") }
        else if brakeMask != brakeOld { brakeDone("Radar nastavil něco jiného, stav zkontroluj v oficiální appce.") }
        else if brakeForm == 0 { brakeForm = 1; brakeSend() }
        else { brakeDone("Radar příkaz nepřijal, nic se nezměnilo.") }
    }

    private func brakeDone(_ msg: String) {
        if !brakeBusy { return }
        brakeBusy = false
        brakeReading = false
        brakeToken += 1
        brakeNote = msg
        if !msg.isEmpty {
            DispatchQueue.main.asyncAfter(deadline: .now() + 8) { [weak self] in
                if self?.brakeNote == msg { self?.brakeNote = "" }
            }
        }
        log("brzdové světlo: \(msg.isEmpty ? "nastaveno" : msg) (maska \(String(brakeMask, radix: 16)))")
    }

    // MARK: přepínání režimu světla
    // Radar umí jen "další režim" (57 0a 01); konkrétní režim se nastavuje opakovaným krokem.
    var modesKnown: Bool { modeList.count >= 2 && modeList.contains(lightMode) }

    private func modeEnd() {
        modeToken += 1
        modeTarget = -1
        learnStart = -1
        modeBusy = ""
        modeStep = 0
        modeSteps = 0
    }

    private func stepNext() {
        guard let p = peripheral, let c = c02 else { modeEnd(); return }
        p.writeValue(Data([0x57, 0x0a, 0x01]), for: c, type: .withoutResponse)
        log(">> 57 0a 01 (další režim)")
        modeStep += 1
        modeToken += 1
        let t = modeToken
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) { [weak self] in
            guard let self = self, self.modeToken == t, !self.modeBusy.isEmpty else { return }
            self.log("režim: radar neodpověděl")
            self.modeEnd()
        }
    }

    func selectMode(_ t: Int) {
        guard modeBusy.isEmpty, peripheral != nil, lightMode >= 0, t != lightMode else { return }
        if let f = modeList.firstIndex(of: lightMode), let to = modeList.firstIndex(of: t) {
            modeSteps = (to - f + modeList.count) % modeList.count
        } else { modeSteps = 0 }
        modeTarget = t
        modeStep = 0
        modeBusy = "Přepínám na " + RadarManager.lightName(t)
        log("režim: přepínám na " + RadarManager.lightName(t))
        stepNext()
    }

    func learnModes() {
        guard modeBusy.isEmpty, peripheral != nil, lightMode >= 0 else { return }
        learnStart = lightMode
        learnList = [lightMode]
        modeStep = 0
        modeSteps = 0
        modeBusy = "Zjišťuji režimy…"
        log("režim: zjišťuji, které režimy radar má")
        stepNext()
    }

    private func modeReply(_ m: Int) {
        if modeBusy.isEmpty { return }
        modeToken += 1
        if learnStart >= 0 {
            if m == learnStart || learnList.contains(m) || modeStep >= 10 {
                modeList = learnList
                UserDefaults.standard.set(learnList.map(String.init).joined(separator: ","), forKey: "mode_list")
                log("režim: nalezeno " + learnList.map { RadarManager.lightName($0) }.joined(separator: ", "))
                modeEnd()
            } else {
                learnList.append(m)
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { [weak self] in
                    if let s = self, !s.modeBusy.isEmpty { s.stepNext() }
                }
            }
            return
        }
        if m == modeTarget {
            log("režim: hotovo, " + RadarManager.lightName(m))
            modeEnd()
        } else if modeStep >= 10 {
            log("režim: cíl nenalezen")
            modeEnd()
        } else {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { [weak self] in
                if let s = self, !s.modeBusy.isEmpty { s.stepNext() }
            }
        }
    }

    // MARK: přehrání záznamu
    /// Pošle rámce ze záznamu do stejného zpracování jako z radaru, se stejným časováním. Vrací chybu.
    func replayTest() -> String? {
        let u = Bundle.main.url(forResource: "test-radar", withExtension: "txt")
        return replay(u.flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? "")
    }

    func replay(_ text: String) -> String? {
        if linked { return "Nejdřív odpoj radar, pak záznam přehraju." }
        stopReplay()
        var ev: [(t: Double, f: [UInt8]?)] = []
        var shift = 0.0
        for line in text.split(whereSeparator: \.isNewline).map(String.init) {
            guard let tr = line.range(of: #"\d\d:\d\d:\d\d\.\d{3}"#, options: .regularExpression) else { continue }
            let f = line.range(of: #"57 09 00 30( [0-9a-fA-F]{2}){7}"#, options: .regularExpression)
                .map { line[$0].split(separator: " ").compactMap { UInt8($0, radix: 16) } }
            if f == nil && (ev.isEmpty || !(line.contains("klid") || line.contains("konec detekce"))) { continue }
            let p = line[tr].split(separator: ":").compactMap { Double($0) }
            if p.count != 3 { continue }
            var t = p[0] * 3600 + p[1] * 60 + p[2] - shift
            // dlouhé ticho mezi auty se zkrátí
            if let last = ev.last?.t, t - last > holdSeconds + 3 { shift += t - last - holdSeconds - 3; t = last + holdSeconds + 3 }
            ev.append((t, f))
        }
        guard let first = ev.first?.t, let end = ev.last?.t else { return "Ve schránce není žádný záznam z radaru." }
        let idle: [UInt8] = [0x57, 0x09, 0, 0x30, 0, 0, 0, 0, 0, 0, 0]
        let began = Date()
        var i = 0
        episode = false
        lastHex = ""
        replaying = true
        log("přehrávání záznamu")
        replayTimer = Timer.scheduledTimer(withTimeInterval: 0.125, repeats: true) { [weak self] _ in
            guard let self = self else { return }
            let t = first + Date().timeIntervalSince(began)
            while i + 1 < ev.count && ev[i + 1].t <= t { i += 1 }
            // za posledním rámcem před tichem auto nezůstává stát
            let keep = i + 1 < ev.count && ev[i + 1].t - ev[i].t <= 1 ? 1.0 : 0.3
            let f = t - ev[i].t > keep ? nil : ev[i].f
            self.handle(f ?? idle)
            if t > end + self.holdSeconds + 2 { self.stopReplay() }
        }
        return nil
    }

    func stopReplay() {
        guard replayTimer != nil else { return }
        replayTimer?.invalidate()
        replayTimer = nil
        replaying = false
        clearCars()
        alert = false
        episode = false
        lastHex = ""
        log("konec přehrávání")
    }

    private func handle(_ b: [UInt8]) {
        let h = hex(b)
        packets += 1
        lastPacket = h
        lastData = Date()
        if noData {
            noData = false
            noDataWarned = false
            UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["nodata"])
            log("data zpět")
        }
        if b.count >= 4 && b[0] == 0x57 && b[1] == 0x0b { gotModeMask(Int(b[3])) }
        // během zápisu platí jen odpověď na následné čtení, potvrzení zápisu by mohlo vypadat stejně
        if b.count >= 4 && b[0] == 0x57 && b[1] == 0x0c && (!brakeBusy || brakeReading) {
            brakeMask = Int(b[3])
            if brakeReading { brakeCheck() }
        }
        if b.count >= 4 && b[0] == 0x57 && b[1] == 0x0a {
            let m = Int(b[3])
            if m != lightMode {
                lightMode = m
                log("režim světla: " + RadarManager.lightName(m))
                modeReply(m)
            }
        }
        let isStatus = b.count == 11 && b[0] == 0x57 && b[1] == 0x09 && b[3] == 0x30
        let prevN = carCount
        let prevU = lastUnits
        if isStatus && b[4] > 0 && ending { ending = false }
        if isStatus { updateCars(b) }
        if isStatus && b[4] > 0 {
            let now = Date()
            lastHit = now
            closest = min(closest, carDists.first ?? 999)
            if h != lastHex {
                log((alert ? "zmena    " : "DETEKCE  ") + h)
                lastHex = h
            }
            let first = !episode
            if first {
                episode = true
                if !replaying {
                    episodes += 1
                    NotificationCenter.default.post(name: .radarAlertStarted, object: nil)
                }
            }
            if !alert { alert = true }
            let unitsNow = carCount == 1 ? Int(b[6]) : -1
            let isNew = first || carCount > prevN || (carCount == 1 && prevU >= 0 && unitsNow > prevU + 3)
            let gap: TimeInterval = first ? (players[tone]?.duration ?? 0.45) + 0.4 : 4
            let allow = first || repeatMode == 2 || (repeatMode == 1 && isNew)
            if allow && now.timeIntervalSince(lastBeep) > gap {
                lastBeep = now
                alarm()
            }
            if isNew && now.timeIntervalSince(lastNotif) > 4 && UIApplication.shared.applicationState != .active {
                lastNotif = now
                fire()
            }
            return
        }
        if isStatus {
            idleCount += 1
            if idleCount % 80 == 1 { log("klid (celkem \(idleCount))") }
            let quiet = Date().timeIntervalSince(lastHit)
            if alert && !ending && quiet > 0.6 { ending = true }
            // 0,95 s trvá animace odjezdu, klid se počítá až po ní
            let calm = Double(UserDefaults.standard.object(forKey: "calmMs") as? Int ?? 1500) / 1000
            if alert && quiet > (passedNear ? 0.95 + calm : 0.8) { alert = false }
            if closest <= 20 && quiet > 0.6 {
                closest = 999
                // po výpadku spojení už tón nedává smysl
                if quiet < 10 && UserDefaults.standard.bool(forKey: "clearTone") { let d = UserDefaults.standard
                    play(d.object(forKey: "clearToneKind") as? Int ?? 17, vibrate: false, volume: Float(d.object(forKey: "clearVol") as? Int ?? 50) / 100) }
            }
            if episode && quiet > holdSeconds {
                episode = false
                lastHex = ""
                log("konec detekce")
            }
            return
        }
        if !(b.count >= 2 && b[0] == 0x57 && b[1] == 0x09) {
            log(h)
        }
    }

    private func warnDisconnected() {
        play(toneDisconnect, vibrate: true)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { [weak self] in
            self?.play(self?.toneDisconnect ?? 6, vibrate: true)
        }
        postNotice(id: "disc-0", delay: nil)
        postNotice(id: "disc-1", delay: 60)
        postNotice(id: "disc-2", delay: 180)
    }

    private func postNotice(id: String, delay: TimeInterval?) {
        let content = UNMutableNotificationContent()
        content.title = "Radar odpojen"
        content.body = "Radar tě teď nehlídá."
        content.sound = nil
        var trigger: UNNotificationTrigger? = nil
        if let d = delay { trigger = UNTimeIntervalNotificationTrigger(timeInterval: d, repeats: false) }
        let req = UNNotificationRequest(identifier: id, content: content, trigger: trigger)
        UNUserNotificationCenter.current().add(req, withCompletionHandler: nil)
    }

    private func fire() {
        // běžící živá aktivita upozorní sama, dvě upozornění najednou by se překrývala
        if #available(iOS 16.2, *), LiveRadar.alerting { return }
        let content = UNMutableNotificationContent()
        content.title = "Auto za tebou!"
        content.body = "Radar zachytil přijíždějící vozidlo."
        content.sound = nil
        let req = UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(req, withCompletionHandler: nil)
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([])
    }
}
