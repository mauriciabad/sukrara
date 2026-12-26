// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@preconcurrency import CoreBluetooth
import Foundation

#if canImport(UIKit)
    import UIKit
#endif

/// Core Bluetooth for one sensor. Made at launch when there is a sensor: iOS starts the app again for its events only if
/// the manager with the same restore identifier is there at once.
final class BluetoothRadio: NSObject, SensorRadio {
    static let restoreIdentifier = "app.mauri.sukrara.sensor"

    weak var delegate: (any SensorRadioDelegate)?
    private let log: (String) -> Void
    private var central: CBCentralManager!
    private var peripheral: CBPeripheral?
    /// What iOS gave back after it had ended the app; used only once Bluetooth is on (a connect before that is lost:
    /// LoopKit/G7SensorKit #134).
    private var restored: [CBPeripheral] = []
    private var channels: [SensorChannel: CBCharacteristic] = [:]
    /// Services whose characteristics haven't come yet.
    private var missingServices = 0
    private var name = ""
    /// Channels that were on when we asked: off first, then on, so that the sensor hears it.
    private var turning: Set<SensorChannel> = []
    /// Said in the log, once a search.
    private var strangers: Set<UUID> = []
    /// Seen in this search; iOS keeps nobody that we don't hold.
    private var seen: [UUID: CBPeripheral] = [:]
    /// Those without a name that are asked for it: connected, or to be.
    private var asked: [UUID: CBPeripheral] = [:]

    private static let services = [SensorChannel.service, SensorChannel.securityService].map { CBUUID(string: $0) }
    private static let byUUID = Dictionary(
        uniqueKeysWithValues: SensorChannel.allCases.map { (CBUUID(string: $0.uuid), $0) })

    /// iOS asks the person for Bluetooth here, the first time.
    init(log: @escaping (String) -> Void) {
        self.log = log
        super.init()
        central = CBCentralManager(
            delegate: self, queue: .main,
            options: [
                CBCentralManagerOptionRestoreIdentifierKey: Self.restoreIdentifier,
                CBCentralManagerOptionShowPowerAlertKey: false,
            ])
    }

    var state: RadioState {
        switch central.state {
        case .poweredOn: .on
        case .poweredOff, .unsupported: .off
        case .unauthorized: .refused
        case .unknown, .resetting: .unknown
        @unknown default: .unknown
        }
    }

    var hearsNames: Bool {
        #if os(iOS)
            // *inactive* under iOS's scan sheet
            UIApplication.shared.applicationState != .background
        #else
            true
        #endif
    }

    /// A whole number, as such: iOS refuses a fraction (`LinkKeeper.left`).
    static func after(_ delay: TimeInterval) -> [String: Any]? {
        delay > 0 ? [CBConnectPeripheralOptionStartDelayKey: NSNumber(value: Int(delay.rounded(.up)))] : nil
    }

    func connect(_ id: UUID, delay: TimeInterval) -> Bool {
        let known =
            asked[id] ?? seen[id] ?? restored.first { $0.identifier == id }
            ?? central.retrievePeripherals(withIdentifiers: [id]).first
        for other in restored where other.identifier != id { central.cancelPeripheralConnection(other) }
        restored = []
        asked[id] = nil
        guard let known else {
            log("Bluetooth: iOS doesn't know the sensor any more")
            return false
        }
        peripheral = known
        known.delegate = self
        if known.state == .connected {
            log("Bluetooth: the link of before is still there")
            // as if it had just connected, once whoever asked is done
            DispatchQueue.main.async { [weak self] in
                guard let self, peripheral === known, known.state == .connected else { return }
                isConnected(known)
            }
        } else {
            central.connect(known, options: Self.after(delay))
        }
        return true
    }

    /// The scan asks for the sensor's service, which is in its first packet: iOS finds it wherever the app is. Which one it is
    /// says its name, and beside that long id it only fits in the second packet. iOS reads that one with the app on the
    /// screen; since iOS 26 also behind another app or on a lit Lock Screen, while the app has a Live Activity; never with the
    /// screen dark (an Apple engineer, developer.apple.com/forums/thread/815189). There the keeper asks (`ask`). iOS tells of
    /// each sensor once a search. Later links go by iOS's own id and need no name.
    func search(for name: String) {
        guard state == .on else { return }
        if central.isScanning { central.stopScan() }
        strangers = []
        seen = [:]
        // nobody waits for those that were asked before iOS ended the app
        restored.forEach { central.cancelPeripheralConnection($0) }
        restored = []
        self.name = name
        // the Libre app on this iPhone may hold it: it doesn't advertise then
        let held = central.retrieveConnectedPeripherals(withServices: Self.services)
        if !held.isEmpty { log("Bluetooth: this iPhone is connected to \(held.count) Libre 3 already") }
        if let ours = held.first(where: { $0.name == name }) {
            seen[ours.identifier] = ours
            delegate?.saw(ours.identifier, name: ours.name)
        } else {
            central.scanForPeripherals(withServices: [Self.services[0]])
        }
    }

    func ask(_ id: UUID, delay: TimeInterval) {
        guard state == .on, let sensor = seen[id] else { return }
        asked[id] = sensor
        sensor.delegate = self
        // iOS connects when it hears it again, in seconds or in minutes, and wakes the app then
        central.connect(sensor, options: Self.after(delay))
    }

    func leave(_ id: UUID) {
        guard let sensor = asked.removeValue(forKey: id), state == .on else { return }
        central.cancelPeripheralConnection(sensor)
    }

    func stopSearch() {
        if state == .on { central.stopScan() }
    }

    func drop() {
        guard let peripheral else { return }
        self.peripheral = nil
        channels = [:]
        turning = []
        guard state == .on else { return }
        central.cancelPeripheralConnection(peripheral)
    }

    func listen(_ channel: SensorChannel) {
        guard let peripheral, let characteristic = channels[channel] else {
            return fail(channel, "not there")
        }
        if characteristic.isNotifying { turning.insert(channel) }
        peripheral.setNotifyValue(!characteristic.isNotifying, for: characteristic)
    }

    func write(_ data: Data, _ channel: SensorChannel) {
        guard let peripheral, let characteristic = channels[channel] else {
            return fail(channel, "not there")
        }
        peripheral.writeValue(data, for: characteristic, type: .withResponse)
    }

    private func fail(_ channel: SensorChannel, _ why: String) {
        DispatchQueue.main.async { [weak self] in self?.delegate?.done(channel, error: why) }
    }

    private func isConnected(_ peripheral: CBPeripheral) {
        channels = [:]
        turning = []
        delegate?.connected()
        peripheral.discoverServices(Self.services)
    }
}

extension BluetoothRadio: @preconcurrency CBCentralManagerDelegate {
    func centralManager(_ central: CBCentralManager, willRestoreState state: [String: Any]) {
        restored = state[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral] ?? []
        restored.forEach { $0.delegate = self }
        log("Bluetooth: iOS started the app again, \(restored.count) sensors in its memory")
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        if state != .on {
            peripheral = nil
            channels = [:]
            seen = [:]
            asked = [:]
            if central.state != .unknown { restored = [] }
        }
        delegate?.radioChanged()
    }

    func centralManager(
        _ central: CBCentralManager, didDiscover sensor: CBPeripheral, advertisementData: [String: Any], rssi: NSNumber
    ) {
        let said = advertisementData[CBAdvertisementDataLocalNameKey] as? String ?? sensor.name
        seen[sensor.identifier] = sensor
        switch LinkKeeper.whose(said, ours: name) {
        case .ours: log("Bluetooth: the sensor is near, \(rssi) dBm")
        case .another, .unsaid:
            if strangers.insert(sensor.identifier).inserted {
                log(
                    "Bluetooth: a Libre 3 is near, \(said == nil ? "iOS doesn't say which one" : "another one"), \(rssi) dBm"
                )
            }
        }
        delegate?.saw(sensor.identifier, name: said)
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        if asked[peripheral.identifier] != nil {
            delegate?.met(peripheral.identifier, name: peripheral.name)
            return
        }
        guard peripheral === self.peripheral else {
            // one of before the restart waits for whoever asks for it
            if !restored.contains(peripheral) { central.cancelPeripheralConnection(peripheral) }
            return
        }
        isConnected(peripheral)
    }

    func centralManager(
        _ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: (any Error)?
    ) { ended(peripheral, error) }

    func centralManager(
        _ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: (any Error)?
    ) { ended(peripheral, error) }

    private func ended(_ peripheral: CBPeripheral, _ error: (any Error)?) {
        if asked.removeValue(forKey: peripheral.identifier) != nil {
            delegate?.parted(peripheral.identifier)
            return
        }
        // one that we dropped is no news
        guard peripheral === self.peripheral else { return }
        self.peripheral = nil
        channels = [:]
        // the sensor's own goodbye, and nothing else, may mean that it doesn't know us. Without an error the link was ended
        // on purpose, and not by us: we no longer listen to one that we drop
        delegate?.lost(
            error.map(\.short), bySensor: error.map { ($0 as? CBError)?.code == .peripheralDisconnected } ?? true)
    }
}

extension BluetoothRadio: @preconcurrency CBPeripheralDelegate {
    func peripheralDidUpdateName(_ peripheral: CBPeripheral) {
        // also the one that is tried: iOS may learn its name late
        guard asked[peripheral.identifier] != nil || peripheral === self.peripheral, peripheral.state == .connected,
            let name = peripheral.name
        else { return }
        delegate?.met(peripheral.identifier, name: name)
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: (any Error)?) {
        guard peripheral === self.peripheral else { return }
        let services = (peripheral.services ?? []).filter { Self.services.contains($0.uuid) }
        guard error == nil, services.count == Self.services.count else {
            log("Bluetooth: \(services.count) of its services" + (error.map { ", \($0.short)" } ?? ""))
            delegate?.ready(missing: SensorChannel.allCases)
            return
        }
        missingServices = services.count
        for service in services { peripheral.discoverCharacteristics(nil, for: service) }
    }

    func peripheral(
        _ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: (any Error)?
    ) {
        guard peripheral === self.peripheral else { return }
        for characteristic in service.characteristics ?? [] {
            if let channel = Self.byUUID[characteristic.uuid] { channels[channel] = characteristic }
        }
        if let error { log("Bluetooth: characteristics, \(error.short)") }
        missingServices -= 1
        guard missingServices == 0 else { return }
        delegate?.ready(missing: SensorChannel.allCases.filter { channels[$0] == nil })
    }

    func peripheral(
        _ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic,
        error: (any Error)?
    ) {
        guard peripheral === self.peripheral, let channel = Self.byUUID[characteristic.uuid] else { return }
        if turning.remove(channel) != nil, error == nil, !characteristic.isNotifying {
            peripheral.setNotifyValue(true, for: characteristic)
        } else {
            delegate?.done(channel, error: error.map(\.short))
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: (any Error)?)
    {
        guard peripheral === self.peripheral, let channel = Self.byUUID[characteristic.uuid] else { return }
        delegate?.done(channel, error: error.map(\.short))
    }

    func peripheral(
        _ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: (any Error)?
    ) {
        guard peripheral === self.peripheral, let channel = Self.byUUID[characteristic.uuid],
            let data = characteristic.value
        else { return }
        delegate?.received(data, channel)
    }

    func peripheral(_ peripheral: CBPeripheral, didModifyServices invalidatedServices: [CBService]) {
        guard peripheral === self.peripheral, !invalidatedServices.isEmpty else { return }
        log("Bluetooth: its services changed")
        central.cancelPeripheralConnection(peripheral)
        self.peripheral = nil
        channels = [:]
        delegate?.lost("services changed", bySensor: false)
    }
}
