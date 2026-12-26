// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Net;
using System.Net.NetworkInformation;
using System.Runtime.InteropServices;

namespace Sukrara.App;

/// <summary>Tells whether this PC has a way out to the internet, now and with every change of its networks (the Mac's
/// <c>NWPathMonitor</c>). Whether there is a route is what counts: Windows' own "no internet" is a test of one site
/// that some networks block, and a virtual machine's network is always there. Made on the UI thread, and it tells
/// there.</summary>
sealed partial class NetworkWatch : IDisposable
{
    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    readonly Action<bool> told;
    bool disposed;

    /// <param name="told">Called at once with how it is, and again after every change of the networks, also when it is
    /// still so.</param>
    public NetworkWatch(Action<bool> told)
    {
        this.told = told;
        NetworkChange.NetworkAddressChanged += Changed;
        NetworkChange.NetworkAvailabilityChanged += Changed;
        told(HasRoute);
    }

    void Changed(object? sender, EventArgs e) => ui.Post(_ => { if (!disposed) told(HasRoute); }, null);

    [LibraryImport("iphlpapi")]
    private static partial uint GetBestInterfaceEx([In] byte[] destination, out uint index);

    /// <summary>Asks Windows which network it would use for an address out there; nothing is sent.</summary>
    static bool HasRoute => Routed(IPAddress.Parse("1.1.1.1")) || Routed(IPAddress.Parse("2606:4700:4700::1111"));

    static bool Routed(IPAddress to)
    {
        var address = new IPEndPoint(to, 0).Serialize();
        return GetBestInterfaceEx(address.Buffer[..address.Size].ToArray(), out _) == 0;
    }

    public void Dispose()
    {
        disposed = true;
        NetworkChange.NetworkAddressChanged -= Changed;
        NetworkChange.NetworkAvailabilityChanged -= Changed;
    }
}
