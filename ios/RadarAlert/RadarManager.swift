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

    @Published var status = "Nepřipojeno"
    @Published var alert = false
    @Published var found: [CBPeripheral] = []
    @Published var logLines: [String] = []
    static let toneNames = ["Dvojitý tón", "Siréna", "Ostré pípání", "Hluboký bzučák",
                            "Krátké pípnutí", "Stoupající tón", "Klesající tón"]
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
    @Published var packets = 0
    @Published var battery = -1
    @Published var lightMode = -1
    @Published var noData = false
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
        watchTimer?.invalidate()
        watchTimer = nil
        noDataWarned = false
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
    private var lastNotif = Date.distantPast
    private var lastBeep = Date.distantPast
    private var players: [Int: AVAudioPlayer] = [:]
    private var lastHex = ""
    private var idleCount = 0
    private var userDisconnected = false
    private let savedKey = "radarUUID"
    private let holdSeconds: TimeInterval = 10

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

    private func play(_ k: Int, vibrate: Bool) {
        activateAudio()
        let p = player(for: k)
        p?.currentTime = 0
        p?.play()
        if vibrate { AudioServicesPlaySystemSound(kSystemSoundID_Vibrate) }
    }

    func testSound(_ k: Int) {
        play(k, vibrate: false)
    }

    private func makeTone(_ k: Int) -> Data {
        let rate = 44100
        let dur: Double = k == 1 ? 0.7 : (k == 2 ? 0.5 : (k == 4 ? 0.15 : (k == 5 || k == 6 ? 0.4 : 0.45)))
        let n = Int(Double(rate) * dur)
        var pcm = [Int16](repeating: 0, count: n)
        for i in 0..<n {
            let t = Double(i) / Double(rate)
            var v: Double
            switch k {
            case 1:
                v = sin(2.0 * Double.pi * (600.0 * t + 450.0 * t * t / dur))
            case 2:
                let seg = t.truncatingRemainder(dividingBy: 0.16)
                v = seg < 0.12 ? sin(2.0 * Double.pi * 2500.0 * t) : 0.0
            case 3:
                v = 0.7 * (sin(2.0 * Double.pi * 400.0 * t) > 0 ? 1.0 : -1.0)
            case 4:
                v = sin(2.0 * Double.pi * 1200.0 * t)
            case 5:
                v = sin(2.0 * Double.pi * (700.0 * t + 350.0 * t * t / dur))
            case 6:
                v = sin(2.0 * Double.pi * (1400.0 * t - 350.0 * t * t / dur))
            default:
                let f: Double = t < 0.22 ? 1000.0 : 1500.0
                v = sin(2.0 * Double.pi * f * t)
            }
            let env: Double = (i < 200 || i > n - 200) ? 0.5 : 1.0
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

    private func alarm() {
        play(tone, vibrate: true)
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
        status = "Záznam zkopírován"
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
        status = "Odpojeno"
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        logLines.removeAll()
        packets = 0
        log("připojeno k \(p.name ?? "?")")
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
        alert = false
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
        handle([UInt8](d))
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
        if b.count >= 4 && b[0] == 0x57 && b[1] == 0x0a {
            let m = Int(b[3])
            if m != lightMode {
                lightMode = m
                log("režim světla: " + RadarManager.lightName(m))
            }
        }
        let isStatus = b.count == 11 && b[0] == 0x57 && b[1] == 0x09 && b[3] == 0x30
        if isStatus && b[4] > 0 {
            let now = Date()
            lastHit = now
            if h != lastHex {
                log((alert ? "zmena    " : "DETEKCE  ") + h)
                lastHex = h
            }
            if !alert { alert = true }
            if now.timeIntervalSince(lastBeep) > (players[tone]?.duration ?? 0.45) + 0.4 {
                lastBeep = now
                alarm()
            }
            if now.timeIntervalSince(lastNotif) > 4 && UIApplication.shared.applicationState != .active {
                lastNotif = now
                fire()
            }
            return
        }
        if isStatus {
            idleCount += 1
            if idleCount % 80 == 1 { log("klid (celkem \(idleCount))") }
            if alert && Date().timeIntervalSince(lastHit) > holdSeconds {
                alert = false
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
