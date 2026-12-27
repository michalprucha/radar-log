import Foundation
import CoreLocation

extension Notification.Name {
    static let radarAlertStarted = Notification.Name("radarAlertStarted")
}

struct TripRecord: Codable, Identifiable {
    var id = UUID()
    var date: Date
    var km: Double
    var moving: Double
    var maxKmh: Double
    var ascent: Double
    var warns: Int
    var avg: Double { moving > 0 ? km / (moving / 3600) : 0 }
}

final class TripManager: NSObject, ObservableObject, CLLocationManagerDelegate {
    private let ud = UserDefaults.standard
    private let lm = CLLocationManager()

    @Published var speed: Double = -1
    @Published var alt: Double? = nil
    private var altDate = Date.distantPast
    private var altF = AltFilter()
    private var climb = Climb()
    private var top = TopSpeed()
    private let baro = Baro()
    /// Výška jen když je čerstvá (jinak by zůstala viset stará nebo chybná hodnota).
    var altShown: Double? { Date().timeIntervalSince(altDate) < 30 ? alt : nil }
    @Published var lastFix = Date.distantPast
    // poloha a stopa jízdy jen v paměti (po ukončení jízdy se zahodí)
    var coord: CLLocationCoordinate2D? = nil
    var course: Double = -1
    var trail: [CLLocationCoordinate2D] = []
    @Published var trailN = 0
    @Published var auth: CLAuthorizationStatus = .notDetermined
    @Published var active = UserDefaults.standard.bool(forKey: "trip_active")
    @Published var km = UserDefaults.standard.double(forKey: "trip_km")
    @Published var movingSec = UserDefaults.standard.double(forKey: "trip_moving")
    @Published var maxKmh = UserDefaults.standard.double(forKey: "trip_max")
    @Published var ascent = UserDefaults.standard.double(forKey: "trip_ascent")
    @Published var warns = UserDefaults.standard.integer(forKey: "trip_warns")

    @Published var history: [TripRecord] = {
        guard let d = UserDefaults.standard.data(forKey: "trip_hist"),
              let a = try? JSONDecoder().decode([TripRecord].self, from: d) else { return [] }
        return a
    }()

    // trasa jízdy: body se hned zapisují na disk, po ukončení jízdy se uloží k záznamu
    private static var docs: URL { FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0] }
    private static var curFile: URL { docs.appendingPathComponent("trail_cur.csv") }
    static func routeURL(_ id: UUID) -> URL { docs.appendingPathComponent("trips").appendingPathComponent("\(id.uuidString).csv") }

    private func appendPoint(_ c: CLLocationCoordinate2D) {
        trail.append(c)
        trailN = trail.count
        let line = String(format: "%.6f,%.6f\n", c.latitude, c.longitude)
        guard let d = line.data(using: .utf8) else { return }
        if let h = try? FileHandle(forWritingTo: Self.curFile) {
            h.seekToEndOfFile()
            h.write(d)
            try? h.close()
        } else {
            try? d.write(to: Self.curFile)
        }
    }

    static func readRoute(_ url: URL) -> [CLLocationCoordinate2D] {
        guard let s = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        return s.split(separator: "\n").compactMap { l in
            let p = l.split(separator: ",")
            guard p.count == 2, let a = Double(p[0]), let b = Double(p[1]) else { return nil }
            return CLLocationCoordinate2D(latitude: a, longitude: b)
        }
    }

    func hasRoute(_ id: UUID) -> Bool {
        let a = try? FileManager.default.attributesOfItem(atPath: Self.routeURL(id).path)
        return ((a?[.size] as? Int) ?? 0) > 20
    }

    /// GPX soubor v dočasné složce pro sdílení.
    func gpxFile(_ t: TripRecord) -> URL? {
        let pts = Self.readRoute(Self.routeURL(t.id))
        guard pts.count >= 2 else { return nil }
        var s = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Radar na kolo\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>Jízda \(Self.dateText(t.date))</name><trkseg>\n"
        for p in pts { s += String(format: "<trkpt lat=\"%.6f\" lon=\"%.6f\"/>\n", p.latitude, p.longitude) }
        s += "</trkseg></trk>\n</gpx>\n"
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd_HHmm"
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("jizda_\(f.string(from: t.date)).gpx")
        do { try s.write(to: u, atomically: true, encoding: .utf8); return u } catch { return nil }
    }

    private func saveHistory() {
        if let d = try? JSONEncoder().encode(history) { ud.set(d, forKey: "trip_hist") }
    }

    func deleteTrip(_ id: UUID) {
        history.removeAll { $0.id == id }
        try? FileManager.default.removeItem(at: Self.routeURL(id))
        saveHistory()
    }

    private static func num(_ v: Double) -> String { String(format: "%.1f", v).replacingOccurrences(of: ".", with: ",") }
    static func dateText(_ d: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "cs_CZ")
        f.dateFormat = "d. M. yyyy HH:mm"
        return f.string(from: d)
    }

    var csv: String {
        var s = "datum;km;cas v pohybu;prumer km/h;max km/h;nastoupano m;varovani\n"
        for t in history {
            s += "\(Self.dateText(t.date));\(Self.num(t.km));\(Self.fmt(t.moving));\(Self.num(t.avg));\(Self.num(t.maxKmh));\(Int(t.ascent.rounded()));\(t.warns)\n"
        }
        return s
    }

    @Published var startView: Int = UserDefaults.standard.object(forKey: "startView") as? Int ?? 0 {
        didSet { ud.set(startView, forKey: "startView") }
    }
    @Published var tripBg: Bool = UserDefaults.standard.object(forKey: "tripBg") as? Bool ?? true {
        didSet { ud.set(tripBg, forKey: "tripBg"); update() }
    }
    @Published var autoPause: Bool = UserDefaults.standard.object(forKey: "autoPause") as? Bool ?? true {
        didSet { ud.set(autoPause, forKey: "autoPause") }
    }

    var displayWanted = false { didSet { update() } }
    /// Volá se při každé použitelné poloze (navigace).
    var onFix: ((CLLocationCoordinate2D) -> Void)?
    var appActive = true { didSet { update() } }

    private var running = false
    private var startDate = Date()
    private var lastLoc: CLLocation?
    private var saveAt = Date.distantPast

    override init() {
        super.init()
        lm.delegate = self
        auth = lm.authorizationStatus
        if active { trail = Self.readRoute(Self.curFile); trailN = trail.count }
        NotificationCenter.default.addObserver(forName: .radarAlertStarted, object: nil, queue: .main) { [weak self] _ in
            guard let s = self, s.active else { return }
            s.warns += 1
        }
    }

    var hasPerm: Bool { auth == .authorizedWhenInUse || auth == .authorizedAlways }
    var hasFix: Bool { speed >= 0 && Date().timeIntervalSince(lastFix) < 6 }

    func requestPermission() { lm.requestWhenInUseAuthorization() }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        auth = manager.authorizationStatus
        update()
    }

    /// Zkušební jízda: skutečná GPS se zahazuje (běží dál jen kvůli běhu na pozadí).
    var simulating = false {
        didSet {
            if simulating == oldValue { return }
            coord = nil
            course = -1
            speed = -1
            alt = nil
            altF.reset()
            lastFix = .distantPast
            lastLoc = nil
            update()
        }
    }

    func simFix(_ c: CLLocationCoordinate2D, course co: Double, kmh: Double) {
        coord = c
        course = co
        speed = kmh
        lastFix = Date()
        onFix?(c)
    }

    private func update() {
        let want = simulating || displayWanted || (active && (tripBg || appActive))
        if want && hasPerm {
            lm.desiredAccuracy = kCLLocationAccuracyBest
            lm.distanceFilter = kCLDistanceFilterNone
            lm.activityType = .fitness
            lm.pausesLocationUpdatesAutomatically = false
            let bgOK = (active && tripBg) || simulating
            lm.allowsBackgroundLocationUpdates = bgOK
            lm.showsBackgroundLocationIndicator = bgOK
            if !running {
                running = true
                lastLoc = nil
                lm.startUpdatingLocation()
            }
        } else if running {
            running = false
            lm.stopUpdatingLocation()
            lm.allowsBackgroundLocationUpdates = false
            speed = -1
            alt = nil
            altF.reset()
            climb.skip()
            top.reset()
            coord = nil
            course = -1
        }
        if running && active { baro.start() } else { baro.stop() }
    }

    func start() {
        simulating = false
        km = 0; movingSec = 0; maxKmh = 0; ascent = 0; warns = 0
        lastLoc = nil
        climb.reset()
        top.reset()
        startDate = Date()
        ud.set(startDate, forKey: "trip_start")
        active = true
        trail = []
        trailN = 0
        try? FileManager.default.removeItem(at: Self.curFile)
        save()
        update()
    }

    func stop() {
        if km >= 0.05 || movingSec >= 10 {
            let d = ud.object(forKey: "trip_start") as? Date ?? Date()
            let rec = TripRecord(date: d, km: km, moving: movingSec, maxKmh: maxKmh, ascent: ascent, warns: warns)
            history.insert(rec, at: 0)
            saveHistory()
            let dst = Self.routeURL(rec.id)
            try? FileManager.default.createDirectory(at: dst.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? FileManager.default.moveItem(at: Self.curFile, to: dst)
        } else {
            try? FileManager.default.removeItem(at: Self.curFile)
        }
        active = false
        trail = []
        trailN = 0
        save()
        update()
    }

    private func save() {
        ud.set(active, forKey: "trip_active")
        ud.set(km, forKey: "trip_km")
        ud.set(movingSec, forKey: "trip_moving")
        ud.set(maxKmh, forKey: "trip_max")
        ud.set(ascent, forKey: "trip_ascent")
        ud.set(warns, forKey: "trip_warns")
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        if simulating { return }
        for l in locations { process(l) }
    }

    private var posSaved = Date.distantPast
    private var altLogAt = Date.distantPast
    static var altLogFile: URL { docs.appendingPathComponent("vyska_log.csv") }

    /// Syrová data o výšce pro hledání chyb, bez polohy.
    private func logAlt(_ l: CLLocation, _ v: Double) {
        if Date().timeIntervalSince(altLogAt) < 2 { return }
        altLogAt = Date()
        let f = Self.altLogFile
        let size = (try? FileManager.default.attributesOfItem(atPath: f.path)[.size] as? Int) ?? 0
        if size == 0 || size > 1_000_000 {
            try? "cas;gps;elipsoid;presnost_vysky;presnost_polohy;rychlost;barometr;zobrazeno;nastoupano;jizda;prislusenstvi;simulace\n"
                .write(to: f, atomically: true, encoding: .utf8)
        }
        let n = { (x: Double?) in x.map { String(format: "%.1f", $0) } ?? "" }
        let src = l.sourceInformation
        let line = [ISO8601DateFormatter().string(from: l.timestamp), n(l.altitude), n(l.ellipsoidalAltitude),
                    n(l.verticalAccuracy), n(l.horizontalAccuracy), n(v), n(baro.alt), n(altShown), n(ascent),
                    active ? "1" : "0", src?.isProducedByAccessory == true ? "1" : "0",
                    src?.isSimulatedBySoftware == true ? "1" : "0"].joined(separator: ";") + "\n"
        if let h = try? FileHandle(forWritingTo: f) {
            defer { try? h.close() }
            _ = try? h.seekToEnd()
            try? h.write(contentsOf: Data(line.utf8))
        }
    }

    private func process(_ l: CLLocation) {
        guard l.horizontalAccuracy >= 0 else { return }
        // stará poloha z paměti (hned po startu GPS) se zahodí
        if abs(l.timestamp.timeIntervalSinceNow) > 5 { return }
        let acc = l.horizontalAccuracy
        let prev = lastLoc
        // rychlost: nejdřív od GPS, jinak dopočet z dvou přesných poloh s rozumným odstupem
        var v: Double = l.speed >= 0 ? l.speed * 3.6 : -1
        if v < 0, let p = prev, acc <= 50, p.horizontalAccuracy <= 50 {
            let dt = l.timestamp.timeIntervalSince(p.timestamp)
            if dt >= 0.5 && dt <= 5 { v = p.distance(from: l) / dt * 3.6 }
        }
        if v > 120 { v = -1 }
        if v >= 0 && v < 1.0 { v = 0 }
        speed = v
        if v >= 0 { lastFix = Date() }
        if acc <= 50 {
            coord = l.coordinate
            // pro otevření mapy dřív, než GPS chytne signál
            if Date().timeIntervalSince(posSaved) > 10 {
                posSaved = Date()
                UserDefaults.standard.set([l.coordinate.latitude, l.coordinate.longitude], forKey: "lastPos")
            }
            onFix?(l.coordinate)
            if l.course >= 0 && v >= 3 { course = l.course }
            if active && acc <= 25 {
                var far = true
                if let last = trail.last {
                    far = CLLocation(latitude: last.latitude, longitude: last.longitude).distance(from: l) >= 4
                }
                if far && trail.count < 20000 { appendPoint(l.coordinate) }
            }
        }
        // auto (CarPlay) posílá výšku klidně desetkrát větší, proto se výška z příslušenství neukazuje ani nepočítá
        if l.sourceInformation?.isProducedByAccessory == true {
            alt = nil
            altF.reset()
        } else if l.verticalAccuracy >= 0 && l.verticalAccuracy <= 20 {
            let r = altF.add(l.altitude)
            if r.used { alt = altF.alt; altDate = Date() }
            if r.jumped && baro.alt == nil { climb.skip() }
        }
        logAlt(l, v)
        if active && acc <= 25 {
            if let p = prev {
                let dt = l.timestamp.timeIntervalSince(p.timestamp)
                let d = l.distance(from: p)
                if dt > 0.001 && dt <= 20 {
                    let kmh = d / dt * 3.6
                    let mv = v >= 0 ? v : kmh
                    if kmh <= 120 && (!autoPause || mv >= 1.5) {
                        km += d / 1000
                        movingSec += dt
                    }
                } else if dt > 20 {
                    top.reset()
                    if let mv = Gap.moving(dist: d, dt: dt, autoPause: autoPause) {
                        km += d / 1000
                        movingSec += mv
                    }
                }
            }
            if l.speed >= 0 && v >= 0 { maxKmh = max(maxKmh, top.add(v)) } else { top.reset() }
            if v >= 0 {
                let b = baro.alt
                if let a = b ?? alt { ascent += climb.add(a, baro: b != nil, moving: v >= 1.5) }
            }
        }
        if acc <= 25 { lastLoc = l }
        if active && Date().timeIntervalSince(saveAt) > 10 {
            saveAt = Date()
            save()
        }
    }

    // pomocné texty
    var kmText: String { String(format: "%.1f", km).replacingOccurrences(of: ".", with: ",") }
    var timeText: String { Self.fmt(movingSec) }
    var avgKmh: Double { movingSec > 0 ? km / (movingSec / 3600) : 0 }
    static func fmt(_ sec: Double) -> String {
        let s = Int(sec)
        let h = s / 3600, m = (s % 3600) / 60, r = s % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, r) : String(format: "%02d:%02d", m, r)
    }
}
