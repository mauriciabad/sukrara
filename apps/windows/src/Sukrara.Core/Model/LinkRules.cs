// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>One person, one link (docs/44 Appendix G; contracts/sources/link.json): this PC either follows a Sukrara or
/// reads one other source, never both. The rules every surface asks: what choosing a source asks, which questions leaving
/// asks, and the answers preselected (LinkRules.swift; keeping a history apart from the next source's is the
/// logic's).</summary>
public static class LinkRules
{
    /// <summary>Whether this PC is linked: not at all, a follow that runs or waits (following, asked, joining), or one that
    /// ended (the wearer removed this PC, declined, the invite was used or expired, the follow can't go on).</summary>
    public enum State { None, Active, Ended }

    /// <summary>What choosing a source asks first.</summary>
    public enum PickQuestion
    {
        /// <summary><i>Keep following {name}?</i>: what the link already brings; <i>Keep following</i> is what closing
        /// does.</summary>
        KeepFollowing,
        /// <summary>Straight to the leave questions: nothing is left to keep following.</summary>
        Leave,
    }

    /// <summary>What choosing <paramref name="picked"/> asks while <paramref name="linked"/> (null = nothing: the source is
    /// set at once). Another Sukrara asks nothing: it is the link, or a new join.</summary>
    public static PickQuestion? PickAsks(State linked, SourceKind picked) => (picked, linked) switch
    {
        (SourceKind.Sukrara, _) or (_, State.None) => null,
        (_, State.Active) => PickQuestion.KeepFollowing,
        _ => PickQuestion.Leave,
    };

    /// <summary>The wearer's mirrored settings as this PC holds them: never received, received at every default of the
    /// schema, or different from those.</summary>
    public enum Theirs { None, Defaults, Differ }

    /// <summary>A question leaving asks.</summary>
    public enum LeaveQuestion
    {
        /// <summary><i>Keep {name}'s settings</i> / <i>Sukrara's defaults</i>.</summary>
        Settings,
        /// <summary><i>Keep it</i> / <i>Delete it</i>: the history received through the link.</summary>
        History,
    }

    /// <summary>The settings this PC keeps when leaving: its own as they are, the mirrored ones at the schema's defaults, or
    /// the wearer's mirrored ones copied as its own.</summary>
    public enum SettingsResult { Own, Defaults, Theirs }

    /// <summary>What leaving asks, in order: about the settings only when both answers give different ones (theirs in use and
    /// not the defaults), about the history only when something was received.</summary>
    /// <returns><c>Result</c> = the settings kept when nothing is asked about them.</returns>
    public static (ValueList<LeaveQuestion> Questions, SettingsResult? Result) Leave(
        SettingsFrom from, Theirs theirs, bool history)
    {
        SettingsResult? result = from == SettingsFrom.Custom ? SettingsResult.Own
            : theirs == Theirs.Differ ? null : SettingsResult.Defaults;
        return
        (
            [
                .. result is null ? [LeaveQuestion.Settings] : Array.Empty<LeaveQuestion>(),
                .. history ? [LeaveQuestion.History] : Array.Empty<LeaveQuestion>(),
            ], result);
    }

    /// <summary>The answers preselected: nothing the person sees shifts, nothing is lost.</summary>
    public const bool KeepTheirSettings = true, KeepHistory = true;
}
