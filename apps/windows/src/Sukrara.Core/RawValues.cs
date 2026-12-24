// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Reflection;

namespace Sukrara.Core;

/// <summary>An enum case's stored name (Swift's raw value) when it isn't the case's own name in camelCase:
/// <c>[Raw("very_low")] VeryLow</c>.</summary>
[AttributeUsage(AttributeTargets.Field)]
public sealed class RawAttribute(string value) : Attribute
{
    public string Value => value;
}

/// <summary>The stored name of every enum both ways, as Swift's <c>rawValue</c>, <c>init(rawValue:)</c> and
/// <c>allCases</c>: <c>Trend.Rising.RawValue</c>, <c>Trend.FromRawValue("rising")</c>, <c>Trend.AllCases</c>.</summary>
public static class RawValues
{
    extension<T>(T value) where T : struct, Enum
    {
        public string RawValue => Names<T>.Raw[value];

        /// <summary>The case stored as <paramref name="raw"/>; null = none is (compared exactly).</summary>
        public static T? FromRawValue(string? raw) =>
            raw != null && Names<T>.Cases.TryGetValue(raw, out var v) ? v : null;

        /// <summary>Every case, in the order it is declared.</summary>
        public static ValueList<T> AllCases => Names<T>.All;
    }

    static class Names<T> where T : struct, Enum
    {
        public static readonly ValueList<T> All = Enum.GetValues<T>().ToValueList();
        public static readonly Dictionary<T, string> Raw = All.ToDictionary(v => v, Of);
        public static readonly Dictionary<string, T> Cases = All.ToDictionary(Of, v => v, StringComparer.Ordinal);

        static string Of(T v)
        {
            var name = v.ToString();
            return typeof(T).GetField(name)?.GetCustomAttribute<RawAttribute>()?.Value
                ?? char.ToLowerInvariant(name[0]) + name[1..];
        }
    }
}
