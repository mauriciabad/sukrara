// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    @preconcurrency import CoreBluetooth
    import Foundation
    import OSLog
    import SukraraCore
    import SukraraKotlin
    import SukraraShare

    /// This iPhone as the devices of followers nearby find it: the one service of PROTOCOL-v2 "Bluetooth link", without a name. It
    /// only carries: what is said, to whom and when is Android's (`SwiftNearby.kt`). A manager and a queue of its own, so nothing
    /// here waits for the sensor's link (`BluetoothRadio`) or makes it wait.
    ///
    /// In the background iOS advertises it where only another iPhone finds it (docs/62). A link that is there stays, and iOS
    /// starts the app again for its words; `adopted` is what it gives back then.
    nonisolated final class NearbyPeripheral: NSObject, SukraraKotlin.Radio, @unchecked Sendable {
        static let restoreIdentifier = "app.mauri.sukrara.sharing"
        private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "sharing-nearby")
        private static let service = CBUUID(string: BleUUIDs.service)
        private static let rx = CBUUID(string: BleUUIDs.rx)
        private static let tx = CBUUID(string: BleUUIDs.tx)

        // everything below on `queue` alone
        private let queue = DispatchQueue(label: "app.mauri.sukrara.sharing-nearby")
        private var manager: CBPeripheralManager?
        private var events: RadioEvents?
        private var words: CBMutableCharacteristic?
        /// The service is there, or on its way.
        private var isAdded = false
        private var devices: [String: CBCentral] = [:]

        // MARK: What the engine wants

        func open(events: RadioEvents) {
            nonisolated(unsafe) let events = events
            queue.async {
                self.events = events
                self.begin()
            }
        }

        func close() {
            queue.async {
                self.events = nil
                self.devices = [:]
                guard let manager = self.manager, manager.state == .poweredOn else { return self.forget() }
                manager.stopAdvertising()
                manager.removeAllServices()
                self.forget()
            }
        }

        func send(frame: KotlinByteArray, to: String) -> Bool {
            let data = Data(frame)
            // whoever asks is one of the engine's threads, and nobody here ever waits for one
            return queue.sync {
                guard let manager, manager.state == .poweredOn, let words, let device = devices[to] else {
                    return false
                }
                return manager.updateValue(data, for: words, onSubscribedCentrals: [device])
            }
        }

        /// The person allowed Bluetooth just now.
        func look() { queue.async { self.begin() } }

        // MARK: iOS

        private func forget() { (words, isAdded) = (nil, false) }

        /// The first manager asks the person: never from here, but where they see why.
        private func begin() {
            guard let events else { return }
            switch CBManager.authorization {
            case .allowedAlways: break
            case .notDetermined: return events.state(state: .notasked)
            case .denied, .restricted: return events.state(state: .refused)
            @unknown default: return events.state(state: .refused)
            }
            if let manager { return changed(manager) }
            manager = CBPeripheralManager(
                delegate: self, queue: queue,
                options: [
                    CBPeripheralManagerOptionRestoreIdentifierKey: Self.restoreIdentifier,
                    CBPeripheralManagerOptionShowPowerAlertKey: false,
                ])
        }

        private func changed(_ manager: CBPeripheralManager) {
            if manager.state != .poweredOn {
                devices = [:]
                // without power iOS forgets the service too; while it isn't known yet, what it gave back is kept
                if manager.state != .unknown { forget() }
            }
            guard let events else { return }
            switch manager.state {
            case .poweredOn: serve(manager, events)
            case .poweredOff: events.state(state: .off)
            case .unauthorized: events.state(state: .refused)
            case .unsupported: events.state(state: .unsupported)
            case .unknown, .resetting: events.state(state: .unknown)
            @unknown default: events.state(state: .unknown)
            }
        }

        private func serve(_ manager: CBPeripheralManager, _ events: RadioEvents) {
            events.state(state: .on)
            if isAdded {
                advertise(manager)
                // connected since before iOS ended the app: they go on without a word, and iOS says nothing of them
                for device in words?.subscribedCentrals ?? [] where devices[device.name] == nil { listens(device) }
                return
            }
            let words = CBMutableCharacteristic(type: Self.tx, properties: .notify, value: nil, permissions: .readable)
            let answers = CBMutableCharacteristic(
                type: Self.rx, properties: .write, value: nil, permissions: .writeable)
            let service = CBMutableService(type: Self.service, primary: true)
            service.characteristics = [answers, words]
            (self.words, isAdded) = (words, true)
            manager.add(service)
        }

        private func advertise(_ manager: CBPeripheralManager) {
            guard !manager.isAdvertising else { return }
            manager.startAdvertising([CBAdvertisementDataServiceUUIDsKey: [Self.service]])
        }

        private func listens(_ device: CBCentral) {
            devices[device.name] = device
            events?.listens(device: device.name, longest: device.longest)
        }
    }

    nonisolated extension NearbyPeripheral: CBPeripheralManagerDelegate {
        func peripheralManager(_ manager: CBPeripheralManager, willRestoreState state: [String: Any]) {
            let services = state[CBPeripheralManagerRestoredStateServicesKey] as? [CBMutableService] ?? []
            words =
                services.first { $0.uuid == Self.service }?.characteristics?.first { $0.uuid == Self.tx }
                as? CBMutableCharacteristic
            isAdded = words != nil
            Self.log.info("iOS gave back \(self.words?.subscribedCentrals?.count ?? 0) links")
        }

        func peripheralManagerDidUpdateState(_ manager: CBPeripheralManager) { changed(manager) }

        func peripheralManager(_ manager: CBPeripheralManager, didAdd service: CBService, error: (any Error)?) {
            if let error {
                Self.log.error("no service: \(error.localizedDescription, privacy: .public)")
                forget()
                events?.state(state: .unsupported)
            } else if events != nil {
                advertise(manager)
            }
        }

        func peripheralManagerDidStartAdvertising(_ manager: CBPeripheralManager, error: (any Error)?) {
            guard let error else { return }
            Self.log.error("not advertised: \(error.localizedDescription, privacy: .public)")
            events?.state(state: .unsupported)
        }

        func peripheralManager(
            _ manager: CBPeripheralManager, central: CBCentral, didSubscribeTo characteristic: CBCharacteristic
        ) {
            guard characteristic.uuid == Self.tx else { return }
            listens(central)
        }

        func peripheralManager(
            _ manager: CBPeripheralManager, central: CBCentral, didUnsubscribeFrom characteristic: CBCharacteristic
        ) {
            guard characteristic.uuid == Self.tx else { return }
            devices[central.name] = nil
            events?.left(device: central.name)
        }

        /// One answer for all of them: a long write comes as its parts, at once.
        func peripheralManager(_ manager: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
            guard let first = requests.first else { return }
            guard let events, requests.allSatisfy({ $0.characteristic.uuid == Self.rx && $0.value != nil }) else {
                return manager.respond(to: first, withResult: .writeNotPermitted)
            }
            let parts = requests.map { WritePart(offset: Int32($0.offset), bytes: ($0.value ?? Data()).kotlin) }
            nonisolated(unsafe) let request = first
            events.wrote(device: first.central.name, longest: first.central.longest, parts: parts) {
                @Sendable isTaken in
                let answer: CBATTError.Code = isTaken.boolValue ? .success : .writeNotPermitted
                self.queue.async { self.manager?.respond(to: request, withResult: answer) }
            }
        }

        func peripheralManager(_ manager: CBPeripheralManager, didReceiveRead request: CBATTRequest) {
            manager.respond(to: request, withResult: .readNotPermitted)
        }

        func peripheralManagerIsReady(toUpdateSubscribers manager: CBPeripheralManager) { events?.ready() }
    }

    nonisolated extension CBCentral {
        fileprivate var name: String { identifier.uuidString }
        fileprivate var longest: Int32 { Int32(min(maximumUpdateValueLength, BleFraming.maxAttribute)) }
    }

    nonisolated extension Data {
        init(_ bytes: KotlinByteArray) {
            self.init((0..<bytes.size).map { UInt8(bitPattern: bytes.get(index: $0)) })
        }

        var kotlin: KotlinByteArray {
            let bytes = KotlinByteArray(size: Int32(count))
            for (index, byte) in enumerated() { bytes.set(index: Int32(index), value: Int8(bitPattern: byte)) }
            return bytes
        }
    }
#endif
