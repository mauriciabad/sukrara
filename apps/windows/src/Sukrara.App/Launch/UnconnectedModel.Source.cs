// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

partial class UnconnectedModel
{
    static readonly Task<SourceAnswer> failed = Task.FromResult<SourceAnswer>(SourceRefusal.Failed);

    public override bool ReadsGlucose => false;
    public override ValueList<SourceAccount> Sources => [];
    public override ValueList<SourceAccount> PumpAccounts => [];
    public override ValueList<KeptPerson> Kept => [];
    public override bool KeepsApart => true;
    public override SensorLives.Sensor? SourceSensor => null;

    public override Task<SourceAnswer> Choose(SourceKind kind, bool? same) => failed;
    public override Task<SourceAnswer> SignIn(AccountKind kind, SignInWith with) => failed;
    public override Task<SourceAnswer> CancelSignIn(AccountKind kind) => failed;
    public override Task<(SignInPage? Page, SourceAnswer Answer)> PageToSignIn(AccountKind kind, string? region) =>
        Task.FromResult<(SignInPage?, SourceAnswer)>((null, SourceRefusal.Failed));
    public override Task<SourceAnswer> SignOut(AccountKind kind) => failed;
    public override Task<SourceAnswer> Retry(AccountKind kind) => failed;
    public override Task<SourceAnswer> Pick(AccountKind kind, string? id, bool? same) => failed;
    public override Task<SourceAnswer> UseSite(
        AccountKind kind, string url, string? token, bool treatments, bool? same) => failed;
    public override Task<SourceAnswer> LookAround(AccountKind kind) => failed;
    public override Task<SourceAnswer> BringBack(AccountKind kind, bool on) => failed;
    public override Task<SourceAnswer> DeleteKept(string id) => failed;
}
