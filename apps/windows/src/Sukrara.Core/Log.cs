// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>What happened, for a bug report (the Mac's <c>Logger</c>, one per part of the app: "librelinkup", "relays",
/// "alerts"…). Events only: never a glucose value, a name, an address or a key. The app points <see cref="Sink"/> at its
/// file; without one (tests, tools) nothing is written anywhere.</summary>
public sealed class Log(string category)
{
    /// <summary>One line of the log. <c>Trouble</c> = something that shouldn't happen.</summary>
    public readonly record struct Entry(string Category, string Text, bool Trouble);

    /// <summary>Where the lines go. It may be called on any thread and must not throw.</summary>
    public static Action<Entry>? Sink { get; set; }

    public void Info(string text) => Sink?.Invoke(new(category, text, false));

    /// <param name="text">What failed.</param>
    /// <param name="error">Why: only its kind and code are written. An exception's own words can hold an address, a path
    /// with a name or an answer's text.</param>
    public void Error(string text, Exception? error = null) => Sink?.Invoke(new(category, error is null ? text
        : $"{text} ({error.GetType().Name} 0x{error.HResult:X8})", true));
}
