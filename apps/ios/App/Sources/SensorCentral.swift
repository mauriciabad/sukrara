// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    @preconcurrency import CoreBluetooth
    import Foundation
    import SukraraKotlin

    /// Core Bluetooth for a sensor of another brand. It only carries: which one, what is asked of it and what its words mean is
    /// Android's (`BrandSensor.kt`). A manager, a queue and a restore id of its own, so nothing here waits for the Libre 3's link
    /// (`BluetoothRadio`) or makes it wait.
    nonisolated final class SensorCentral: NSObject, CoreBrandRadio, @unchecked Sendable {
        static let restoreIdentifier = "app.mauri.sukrara.other-sensor"
        /// An advertising sensor is linked by its maker's app a moment later: so long iOS is asked again.
        private static let linkTakes = 8

        private let log: @Sendable (String) -> Void
        /// Keeps the app awake while it is linked and until the next connect waits, for only that wakes it again.
        private let hold: @Sendable () -> @Sendable () -> Void
        private let queue = DispatchQueue(label: "app.mauri.sukrara.other-sensor")

        // everything below on `queue` alone
        private var central: CBCentralManager?
        private var link: CoreBrandSensor?
        private var sensor: CBPeripheral?
        private var services: [CBUUID] = []
        /// What iOS gave back after it had ended the app; used only once Bluetooth is on (LoopKit/G7SensorKit #134).
        private var restored: [CBPeripheral] = []
        private var known: [UUID: CBPeripheral] = [:]
        private var characteristics: [CBUUID: CBCharacteristic] = [:]
        private var missing = 0
        private var reads: Set<CBUUID> = []
        private var search: (services: [CBUUID], held: Bool)?
        private var asksAgain = 0
        private var awake: (@Sendable () -> Void)?

        init(log: @escaping @Sendable (String) -> Void, hold: @escaping @Sendable () -> @Sendable () -> Void) {
            (self.log, self.hold) = (log, hold)
        }

        /// Opens Bluetooth: iOS asks the person for it here, the first time. At the app's start when there is such a sensor, for iOS
        /// gives its events only to a manager that is there at once.
        func open(for link: CoreBrandSensor) {
            nonisolated(unsafe) let link = link
            queue.async {
                self.link = link
                if let central = self.central { return self.changed(central) }
                self.central = CBCentralManager(
                    delegate: self, queue: self.queue,
                    options: [
                        CBCentralManagerOptionRestoreIdentifierKey: Self.restoreIdentifier,
                        CBCentralManagerOptionShowPowerAlertKey: false,
                    ])
            }
        }

        private func changed(_ central: CBCentralManager) {
            let state: CoreBrandRadioState =
                switch central.state {
                case .poweredOn: .on
                case .poweredOff, .unsupported: .off
                case .unauthorized: .refused
                case .unknown, .resetting: .unknown
                @unknown default: .unknown
                }
            if state != .on {
                (sensor, search) = (nil, nil)
                (known, characteristics) = ([:], [:])
                if central.state != .unknown { restored = [] }
                rest()
            }
            link?.radio(state: state)
        }

        private var isOn: Bool { central?.state == .poweredOn }

        private func rest() {
            awake?()
            awake = nil
        }

        // MARK: What the engine wants

        func search(services: [String], held: Bool) {
            queue.async {
                guard let central = self.central, self.isOn else { return }
                let services = services.map { CBUUID(string: $0) }
                self.search = (services, held)
                // nobody waits for those of before a restart
                self.restored.forEach { central.cancelPeripheralConnection($0) }
                self.restored = []
                #if os(iOS)
                    // the links of other apps, as they come
                    if held { central.registerForConnectionEvents(options: [.serviceUUIDs: services]) }
                #endif
                self.askForLinked()
                central.scanForPeripherals(withServices: services)
            }
        }

        /// Those that some app of this iPhone is connected to. Sukrara connects to none before it is told which, so it is another's.
        private func askForLinked() {
            guard let central, isOn, let search else { return }
            for one in central.retrieveConnectedPeripherals(withServices: search.services) { saw(one, [], held: true) }
        }

        private func askAgain() {
            guard asksAgain > 0, search != nil else { return }
            asksAgain -= 1
            askForLinked()
            queue.asyncAfter(deadline: .now() + 1) { self.askAgain() }
        }

        private func saw(_ one: CBPeripheral, _ services: [CBUUID], held: Bool) {
            known[one.identifier] = one
            link?.seen(
                id: one.identifier.uuidString, name: one.name, services: services.map(\.uuidString), held: held)
        }

        func stopSearch() {
            queue.async {
                self.search = nil
                self.asksAgain = 0
                if self.isOn { self.central?.stopScan() }
            }
        }

        func connect(id: String, services: [String], after: Int32) -> Bool {
            // whoever asks is the engine's own thread, and nobody here ever waits for it
            queue.sync {
                guard let central, isOn, let id = UUID(uuidString: id) else { return false }
                let one =
                    known[id] ?? restored.first { $0.identifier == id }
                    ?? central.retrievePeripherals(withIdentifiers: [id]).first
                for other in restored where other.identifier != id { central.cancelPeripheralConnection(other) }
                restored = []
                guard let one else { return false }
                sensor = one
                self.services = services.map { CBUUID(string: $0) }
                one.delegate = self
                if one.state == .connected, characteristics.isEmpty {
                    // the link of before a restart
                    queue.async { if self.sensor === one, one.state == .connected { self.isConnected(one) } }
                } else {
                    central.connect(
                        one,
                        options: after > 0 ? [CBConnectPeripheralOptionStartDelayKey: NSNumber(value: after)] : nil)
                }
                rest()
                return true
            }
        }

        func drop() {
            queue.async {
                self.rest()
                guard let one = self.sensor else { return }
                self.sensor = nil
                self.characteristics = [:]
                self.reads = []
                if self.isOn { self.central?.cancelPeripheralConnection(one) }
            }
        }

        func listen(characteristic: String) {
            on(characteristic) { $0.setNotifyValue(true, for: $1) }
        }

        func write(characteristic: String, value: KotlinByteArray, answered: Bool) {
            let data = Data(value)
            on(characteristic) { $0.writeValue(data, for: $1, type: answered ? .withResponse : .withoutResponse) }
        }

        func read(characteristic: String) {
            on(characteristic) {
                self.reads.insert($1.uuid)
                $0.readValue(for: $1)
            }
        }

        private func on(_ id: String, _ ask: @escaping @Sendable (CBPeripheral, CBCharacteristic) -> Void) {
            queue.async {
                guard let one = self.sensor, let characteristic = self.characteristics[CBUUID(string: id)] else {
                    self.link?.failed(characteristic: String(id.prefix(8)), why: "not there", notLetIn: false)
                    return
                }
                ask(one, characteristic)
            }
        }

        // MARK: What iOS says

        private func isConnected(_ one: CBPeripheral) {
            if awake == nil { awake = hold() }
            characteristics = [:]
            reads = []
            one.discoverServices(services)
        }

        private func isReady() {
            link?.connected(characteristics: characteristics.keys.map(\.uuidString))
        }

        private func ended(_ one: CBPeripheral, _ error: (any Error)?) {
            guard one === sensor else { return }
            characteristics = [:]
            reads = []
            link?.lost(why: error.map(Self.short) ?? "ended")
        }

        private static func short(_ error: any Error) -> String {
            "\((error as NSError).domain) \((error as NSError).code)"
        }

        /// It says so to who isn't paired with it: no PIN was typed, a wrong one, or the pairing was removed.
        private static func isNotLetIn(_ error: any Error) -> Bool {
            switch error {
            case let error as CBATTError:
                [.insufficientAuthentication, .insufficientEncryption, .insufficientAuthorization].contains(error.code)
            case let error as CBError: [.peerRemovedPairingInformation, .encryptionTimedOut].contains(error.code)
            default: false
            }
        }

        private func failed(_ characteristic: CBCharacteristic, _ error: any Error) {
            link?.failed(
                characteristic: String(characteristic.uuid.uuidString.prefix(8)), why: Self.short(error),
                notLetIn: Self.isNotLetIn(error))
        }
    }

    nonisolated extension SensorCentral: CBCentralManagerDelegate {
        func centralManager(_ central: CBCentralManager, willRestoreState state: [String: Any]) {
            restored = state[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral] ?? []
            log("other sensor: iOS started the app again, \(restored.count) in its memory")
        }

        func centralManagerDidUpdateState(_ central: CBCentralManager) { changed(central) }

        func centralManager(
            _ central: CBCentralManager, didDiscover one: CBPeripheral, advertisementData: [String: Any], rssi: NSNumber
        ) {
            guard let search else { return }
            saw(one, advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] ?? [], held: false)
            // it calls now: if another app of this iPhone has it, that app links to it in the next seconds
            guard search.held, asksAgain == 0 else { return }
            asksAgain = Self.linkTakes
            askAgain()
        }

        #if os(iOS)
            func centralManager(
                _ central: CBCentralManager, connectionEventDidOccur event: CBConnectionEvent, for one: CBPeripheral
            ) {
                guard search != nil, event == .peerConnected else { return }
                saw(one, [], held: true)
            }
        #endif

        func centralManager(_ central: CBCentralManager, didConnect one: CBPeripheral) {
            guard one === sensor else {
                if !restored.contains(one) { central.cancelPeripheralConnection(one) }
                return
            }
            isConnected(one)
        }

        func centralManager(
            _ central: CBCentralManager, didFailToConnect one: CBPeripheral, error: (any Error)?
        ) { ended(one, error) }

        func centralManager(
            _ central: CBCentralManager, didDisconnectPeripheral one: CBPeripheral, error: (any Error)?
        ) { ended(one, error) }
    }

    nonisolated extension SensorCentral: CBPeripheralDelegate {
        func peripheral(_ one: CBPeripheral, didDiscoverServices error: (any Error)?) {
            guard one === sensor else { return }
            let found = (one.services ?? []).filter { services.contains($0.uuid) }
            if let error { log("other sensor: services, \(Self.short(error))") }
            missing = found.count
            guard missing > 0 else { return isReady() }
            for service in found { one.discoverCharacteristics(nil, for: service) }
        }

        func peripheral(
            _ one: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: (any Error)?
        ) {
            guard one === sensor else { return }
            for characteristic in service.characteristics ?? [] {
                characteristics[characteristic.uuid] = characteristic
            }
            missing -= 1
            if missing == 0 { isReady() }
        }

        func peripheral(
            _ one: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: (any Error)?
        ) { if one === sensor, let error { failed(characteristic, error) } }

        func peripheral(
            _ one: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: (any Error)?
        ) { if one === sensor, let error { failed(characteristic, error) } }

        func peripheral(
            _ one: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: (any Error)?
        ) {
            guard one === sensor else { return }
            let wasRead = reads.remove(characteristic.uuid) != nil
            if let error { return failed(characteristic, error) }
            guard let data = characteristic.value else { return }
            link?.received(characteristic: characteristic.uuid.uuidString, value: data.kotlin, wasRead: wasRead)
        }

        func peripheral(_ one: CBPeripheral, didModifyServices invalidatedServices: [CBService]) {
            guard one === sensor, !invalidatedServices.isEmpty else { return }
            central?.cancelPeripheralConnection(one)
        }
    }
#endif
