// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>The treatment merge rule every platform applies (contracts/treatments, SPEC §1): of two versions of one id,
/// the one with the newer <c>U</c> wins; on equal <c>U</c> the greater <c>O</c> ("phone" &gt; "mac" &gt; "follower"),
/// so every device converges on the same version whatever order they arrive in. A deletion is just a newer version with
/// <c>Del</c>. </summary>
public static class TreatmentMerge
{
    public static Treatment Winner(Treatment? current, Treatment incoming) =>
        current == null || (incoming.U, (int)incoming.O).CompareTo((current.U, (int)current.O)) > 0 ? incoming : current;
}
