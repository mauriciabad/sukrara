// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices.WindowsRuntime;
using Sukrara.Core;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Advertisement;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Devices.Radios;

namespace Sukrara.App;

/// <summary>Windows' Bluetooth for <see cref="NearbyRadio"/>: the only code that uses it. It needs the launch's services, so
/// a test or a dev run can't make one: the phone it would find is a person's.</summary>
sealed class WindowsBluetooth : BluetoothPhones, IDisposable
{
    /// <summary>The share link's service, what a follower writes to, and what the phone tells
    /// (contracts/protocol/PROTOCOL-v2.md "Bluetooth link").</summary>
    static readonly Guid service = new("7c6a0001-5c3e-4f0a-9a57-c95e0b1e0007"),
        rx = new("7c6a0002-5c3e-4f0a-9a57-c95e0b1e0007"), tx = new("7c6a0003-5c3e-4f0a-9a57-c95e0b1e0007");

    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    Radio? radio;

    public WindowsBluetooth(ServicesPlan services)
    {
        if (!services.Allows(Service.Ble)) throw new InvalidOperationException("this run doesn't use Bluetooth");
    }

    public event Action? Changed;

    public async Task<NearbyState?> WhyNot(CancellationToken stop)
    {
        var adapter = await BluetoothAdapter.GetDefaultAsync().AsTask(stop);
        if (adapter is not { IsLowEnergySupported: true, IsCentralRoleSupported: true }) return NearbyState.Missing;
        var now = await adapter.GetRadioAsync().AsTask(stop);
        if (radio?.Name != now?.Name || radio == null)
        {
            Forget();
            radio = now;
            if (radio != null) radio.StateChanged += Told;
        }
        return now?.State switch
        {
            RadioState.On => null,
            RadioState.Disabled => NearbyState.Refused,
            null => NearbyState.Missing,
            _ => NearbyState.Off,
        };
    }

    void Told(Radio sender, object args) => ui.Post(_ => Changed?.Invoke(), null);

    void Forget()
    {
        if (radio != null) radio.StateChanged -= Told;
        radio = null;
    }

    public void Dispose() => Forget();

    public IDisposable Look(Action<NearbyPhone> found, Action<string> ended)
    {
        var watcher = new BluetoothLEAdvertisementWatcher { ScanningMode = BluetoothLEScanningMode.Active };
        watcher.AdvertisementFilter.Advertisement.ServiceUuids.Add(service);
        var looking = new Looking(watcher);
        watcher.Received += (_, e) => ui.Post(_ =>
        {
            if (!looking.Over) found(new(Id(e.BluetoothAddress), e.BluetoothAddress, IsRandom(e)));
        }, null);
        watcher.Stopped += (_, e) => ui.Post(_ => { if (!looking.Over) ended(e.Error.ToString()); }, null);
        watcher.Start();
        return looking;
    }

    /// <summary>Whether the phone made its address up, as Android does; null = this Windows doesn't say.</summary>
    static bool? IsRandom(BluetoothLEAdvertisementReceivedEventArgs e) =>
        OperatingSystem.IsWindowsVersionAtLeast(10, 0, 19041) ? e.BluetoothAddressType == BluetoothAddressType.Random : null;

    /// <summary>What still comes after it was stopped isn't heard.</summary>
    sealed class Looking(BluetoothLEAdvertisementWatcher watcher) : IDisposable
    {
        public bool Over { get; private set; }

        public void Dispose()
        {
            Over = true;
            watcher.Stop();
        }
    }

    static string Id(ulong address) => address.ToString("X12", System.Globalization.CultureInfo.InvariantCulture);

    public async Task<NearbyConnection?> Connect(
        NearbyPhone phone, Action<byte[]> received, Action closed, CancellationToken stop)
    {
        var device = await (phone.RandomAddress is { } random
                ? BluetoothLEDevice.FromBluetoothAddressAsync(
                    phone.Address, random ? BluetoothAddressType.Random : BluetoothAddressType.Public)
                // it has just heard it, and finds out by itself
                : BluetoothLEDevice.FromBluetoothAddressAsync(phone.Address)).AsTask(stop)
            ?? throw new IOException("Windows has lost the phone");
        var connection = new Connection(
            device, frame => ui.Post(_ => received(frame), null), () => ui.Post(_ => closed(), null));
        try
        {
            if (await connection.Listens(stop)) return connection;
        }
        catch
        {
            connection.Dispose();
            throw;
        }
        connection.Dispose();
        return null;
    }

    sealed class Connection : NearbyConnection
    {
        readonly BluetoothLEDevice device;
        readonly Action<byte[]> received;
        readonly Action closed;
        GattSession? session;
        GattDeviceService? link;
        GattCharacteristic? writes, tells;

        public Connection(BluetoothLEDevice device, Action<byte[]> received, Action closed)
        {
            (this.device, this.received, this.closed) = (device, received, closed);
            device.ConnectionStatusChanged += StatusChanged;
        }

        public int Mtu => session?.MaxPduSize ?? 23;

        /// <summary>Connects, which Windows does with the first question, and asks the phone to tell what is new. false = it
        /// has no share link, or half of one.</summary>
        public async Task<bool> Listens(CancellationToken stop)
        {
            session = await GattSession.FromDeviceIdAsync(device.BluetoothDeviceId).AsTask(stop);
            session.MaintainConnection = true;
            // asked of the phone each time: what Windows remembers of an address may be another phone's
            var services = await device.GetGattServicesForUuidAsync(service, BluetoothCacheMode.Uncached).AsTask(stop);
            Check(services.Status, "its services");
            link = services.Services.FirstOrDefault();
            if (link is null) return false;
            var parts = await link.GetCharacteristicsAsync(BluetoothCacheMode.Uncached).AsTask(stop);
            Check(parts.Status, "the share link");
            writes = parts.Characteristics.FirstOrDefault(c => c.Uuid == rx);
            tells = parts.Characteristics.FirstOrDefault(c => c.Uuid == tx);
            if (writes is null || tells is null) return false;
            tells.ValueChanged += ValueChanged;
            Check(
                await tells.WriteClientCharacteristicConfigurationDescriptorAsync(
                    GattClientCharacteristicConfigurationDescriptorValue.Notify).AsTask(stop), "listening");
            return true;
        }

        static void Check(GattCommunicationStatus status, string what)
        {
            if (status != GattCommunicationStatus.Success) throw new IOException($"{what}: {status}");
        }

        void ValueChanged(GattCharacteristic sender, GattValueChangedEventArgs e) =>
            received(e.CharacteristicValue.ToArray());

        void StatusChanged(BluetoothLEDevice sender, object args)
        {
            if (sender.ConnectionStatus == BluetoothConnectionStatus.Disconnected) closed();
        }

        public async Task<bool> Write(byte[] frame) =>
            writes is { } to && (await to.WriteValueWithResultAsync(frame.AsBuffer(), GattWriteOption.WriteWithResponse)).Status
                == GattCommunicationStatus.Success;

        /// <summary>Windows disconnects once nothing of the phone's is held any more.</summary>
        public void Dispose()
        {
            device.ConnectionStatusChanged -= StatusChanged;
            if (tells != null) tells.ValueChanged -= ValueChanged;
            link?.Dispose();
            session?.Dispose();
            device.Dispose();
        }
    }
}
