// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Alerts;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Share;

namespace Sukrara.App;

/// <summary>The model of a version with no logic behind its windows: it reads nothing, alerts of nothing, and says so
/// everywhere a value would be, so nobody takes it for a PC that watches over them. (A test makes one that differs in
/// what it is about.)</summary>
class UnconnectedModel(LaunchPlan plan, SettingsStoring settings) : AppModel(plan, settings)
{
    /// <summary>Nothing asked of it is done.</summary>
    static readonly Task<bool> no = Task.FromResult(false);

    public override NoDataReason NoDataReason { get; } = new NoDataReason.OfflineBuild();

    public override NoDataText Reason => new(
        L10n.T("This version can't read glucose yet"),
        L10n.T("Sukrara for Windows is being built. It has no way to receive your readings, and it can't alert you."));

    // there is nothing to start, to stop or to keep up to date
    public override void Run() { }
    public override Task Stop() => Task.CompletedTask;
    public override void SessionEnds() { }
    public override void WillSleep() { }
    public override void DidWake() { }
    public override void SystemTimeChanged() => Touch();
    public override void NetworkChanged(bool online) { }
    public override void LoadHistory() { }

    public override DateTimeOffset Now => DateTimeOffset.Now;
    public override CardData CardData => new() { Readings = [], Now = Now.TimeIntervalSince1970 };
    public override CardData PanelData => CardData;
    public override Reading? NewestReading => null;
    public override ValueList<Reading> Readings(DateTimeOffset since) => [];
    public override Task<ValueList<Reading>> StoredReadings(DateTimeOffset since) =>
        Task.FromResult(ValueList<Reading>.Empty);
    public override int HistoryLoads => 0;
    public override bool AlertingOnLastData => false;
    public override MaintenanceWindow? Maintenance => null;

    public override AlertsNow? Alerts => null;
    public override AlertText.Why? AlertWhy => null;
    public override Task<bool> Perform(AlertAction action) => no;
    public override Task<bool> SendTestAlert(AlertKind kind) => no;

    public override bool Awaits => false;
    public override SourceNow SourceNow => new() { Kind = SourceKind };
    public override PathNow? Path => null;
    public override double? SourceStart => null;
    public override Task<bool> RetrySource() => no;
    public override bool FollowsSomeoneElse => false;
    public override bool OwnLogActive => false;
    public override bool PumpArrows => false;

    public override LinkState Link { get; } = new LinkState.NotFollowing();
    public override bool KeychainUnreadable => false;
    public override bool BluetoothBlocked => false;
    public override string? LinkName => null;
    public override Profile? Me => null;
    public override Task<bool> SetProfile(Profile me) => no;
    public override WearerSettings? Wearer => null;
    public override (bool Held, DateTimeOffset? Since) LinkHistory => (false, null);
    public override Task<bool> LeaveLink(bool keepHistory) => no;

    public override TreatmentsNow TreatmentLog => TreatmentsNow.None;
    public override Task<bool> Send(Treatment treatment) => no;

    public override PumpState Pump => PumpState.None;
    public override Task<bool> AnswerPump(AccountPump asked, bool same) => no;
}
