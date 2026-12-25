// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Collections;
using System.Diagnostics.CodeAnalysis;
using System.Globalization;
using System.Runtime.CompilerServices;

namespace Sukrara.Core;

/// <summary>An immutable list equal to another with the same items in the same order, as Swift's arrays are: a record
/// that holds one compares by what it holds (a plain list would compare by reference, and every "did it change?" of the
/// app would say yes). <c>==</c> compares so too, here and in the other two; where the very same object is meant,
/// <c>ReferenceEquals</c>. Written <c>[a, b]</c>.</summary>
[CollectionBuilder(typeof(ValueList), nameof(ValueList.Create))]
public sealed class ValueList<T> : IReadOnlyList<T>, IEquatable<ValueList<T>>
{
    public static readonly ValueList<T> Empty = new([]);

    readonly T[] items;

    internal ValueList(T[] items) => this.items = items;

    public T this[int index] => items[index];
    public int Count => items.Length;
    public ReadOnlySpan<T> Span => items;

    public bool Equals(ValueList<T>? other) =>
        ReferenceEquals(this, other)
        || other is not null && items.AsSpan().SequenceEqual(other.items, EqualityComparer<T>.Default);

    public override bool Equals(object? obj) => Equals(obj as ValueList<T>);
    public static bool operator ==(ValueList<T>? a, ValueList<T>? b) => Equals(a, b);
    public static bool operator !=(ValueList<T>? a, ValueList<T>? b) => !(a == b);

    public override int GetHashCode()
    {
        var h = new HashCode();
        h.Add(items.Length);
        // a history has 40,000 readings: its ends tell two apart
        foreach (var x in items.Length <= 16 ? items : [.. items[..8], .. items[^8..]]) h.Add(x);
        return h.ToHashCode();
    }

    public IEnumerator<T> GetEnumerator() => ((IEnumerable<T>)items).GetEnumerator();
    IEnumerator IEnumerable.GetEnumerator() => items.GetEnumerator();

    public override string ToString() => $"[{string.Join(", ", items)}]";
}

public static class ValueList
{
    public static ValueList<T> Create<T>(ReadOnlySpan<T> items) =>
        items.Length == 0 ? ValueList<T>.Empty : new ValueList<T>(items.ToArray());

    public static ValueList<T> ToValueList<T>(this IEnumerable<T> items) => items as ValueList<T> ?? Create<T>([.. items]);
}

/// <summary>An immutable set equal to another with the same items, as Swift's sets are. Written <c>[a,
/// b]</c>.</summary>
[CollectionBuilder(typeof(ValueSet), nameof(ValueSet.Create))]
public sealed class ValueSet<T> : IReadOnlySet<T>, IEquatable<ValueSet<T>>
{
    public static readonly ValueSet<T> Empty = new([]);

    readonly HashSet<T> items;

    internal ValueSet(HashSet<T> items) => this.items = items;

    public int Count => items.Count;
    public bool Contains(T item) => items.Contains(item);
    public bool IsSubsetOf(IEnumerable<T> other) => items.IsSubsetOf(other);
    public bool IsProperSubsetOf(IEnumerable<T> other) => items.IsProperSubsetOf(other);
    public bool IsSupersetOf(IEnumerable<T> other) => items.IsSupersetOf(other);
    public bool IsProperSupersetOf(IEnumerable<T> other) => items.IsProperSupersetOf(other);
    public bool Overlaps(IEnumerable<T> other) => items.Overlaps(other);
    public bool SetEquals(IEnumerable<T> other) => items.SetEquals(other);

    /// <summary>With <paramref name="item"/> in it.</summary>
    public ValueSet<T> With(T item) => items.Contains(item) ? this : new([.. items, item]);

    /// <summary>Without <paramref name="item"/>.</summary>
    public ValueSet<T> Without(T item) => items.Contains(item) ? new([.. items.Where(x => !Equals(x, item))]) : this;

    public bool Equals(ValueSet<T>? other) =>
        ReferenceEquals(this, other) || other is not null && items.Count == other.Count && items.SetEquals(other.items);

    public override bool Equals(object? obj) => Equals(obj as ValueSet<T>);
    public static bool operator ==(ValueSet<T>? a, ValueSet<T>? b) => Equals(a, b);
    public static bool operator !=(ValueSet<T>? a, ValueSet<T>? b) => !(a == b);

    public override int GetHashCode()
    {
        var h = items.Count;
        foreach (var x in items) h ^= x?.GetHashCode() ?? 0;
        return h;
    }

    public IEnumerator<T> GetEnumerator() => items.GetEnumerator();
    IEnumerator IEnumerable.GetEnumerator() => items.GetEnumerator();

    public override string ToString() => $"[{string.Join(", ", items)}]";
}

public static class ValueSet
{
    public static ValueSet<T> Create<T>(ReadOnlySpan<T> items) =>
        items.Length == 0 ? ValueSet<T>.Empty : new ValueSet<T>([.. items]);

    public static ValueSet<T> ToValueSet<T>(this IEnumerable<T> items) =>
        items as ValueSet<T> ?? new ValueSet<T>([.. items]);
}

/// <summary>An immutable dictionary equal to another with the same values under the same keys, as Swift's
/// are.</summary>
public sealed class ValueMap<K, V> : IReadOnlyDictionary<K, V>, IEquatable<ValueMap<K, V>> where K : notnull
{
    public static readonly ValueMap<K, V> Empty = new([]);

    readonly Dictionary<K, V> items;

    internal ValueMap(Dictionary<K, V> items) => this.items = items;

    public V this[K key] => items[key];
    public int Count => items.Count;
    public IEnumerable<K> Keys => items.Keys;
    public IEnumerable<V> Values => items.Values;
    public bool ContainsKey(K key) => items.ContainsKey(key);
    public bool TryGetValue(K key, [MaybeNullWhen(false)] out V value) => items.TryGetValue(key, out value);

    /// <summary>With <paramref name="value"/> under <paramref name="key"/>.</summary>
    public ValueMap<K, V> With(K key, V value) => new(new(items) { [key] = value });

    /// <summary>Without <paramref name="key"/>.</summary>
    public ValueMap<K, V> Without(K key)
    {
        if (!items.ContainsKey(key)) return this;
        var copy = new Dictionary<K, V>(items);
        copy.Remove(key);
        return new(copy);
    }

    public bool Equals(ValueMap<K, V>? other) =>
        ReferenceEquals(this, other)
        || other is not null && items.Count == other.Count
            && items.All(p => other.items.TryGetValue(p.Key, out var v) && EqualityComparer<V>.Default.Equals(p.Value, v));

    public override bool Equals(object? obj) => Equals(obj as ValueMap<K, V>);
    public static bool operator ==(ValueMap<K, V>? a, ValueMap<K, V>? b) => Equals(a, b);
    public static bool operator !=(ValueMap<K, V>? a, ValueMap<K, V>? b) => !(a == b);

    public override int GetHashCode()
    {
        var h = items.Count;
        foreach (var (k, v) in items) h ^= HashCode.Combine(k, v);
        return h;
    }

    public IEnumerator<KeyValuePair<K, V>> GetEnumerator() => items.GetEnumerator();
    IEnumerator IEnumerable.GetEnumerator() => items.GetEnumerator();

    public override string ToString() => $"[{string.Join(", ", items.Select(p => $"{p.Key}: {p.Value}"))}]";
}

public static class ValueMap
{
    public static ValueMap<K, V> ToValueMap<K, V>(this IEnumerable<KeyValuePair<K, V>> items) where K : notnull =>
        items as ValueMap<K, V> ?? new ValueMap<K, V>(new Dictionary<K, V>(items));

    public static ValueMap<K, V> ToValueMap<T, K, V>(this IEnumerable<T> items, Func<T, K> key, Func<T, V> value)
        where K : notnull => new(items.ToDictionary(key, value));
}

/// <summary>Swift's number rules where C#'s own differ.</summary>
public static class Num
{
    /// <summary>Swift's <c>rounded()</c>: halves away from zero (C#'s <see cref="Math.Round(double)"/> takes them to
    /// the even number: 2.5 → 2).</summary>
    public static double Rounded(double x) => Math.Round(x, MidpointRounding.AwayFromZero);

    /// <summary>The whole number nearest to <paramref name="x"/>. One too large for its kind is the largest there is, as the
    /// logic's Kotlin has it (<c>roundToInt</c>), and no number is 0: what comes of an absurd one never costs the panel
    /// everything else (Swift's own <c>Int(_:)</c> ends the app).</summary>
    public static int Int(double x) => (int)Math.Clamp(Long(x), int.MinValue, int.MaxValue);

    /// <summary>A number with <paramref name="decimals"/> places as C's <c>%.1f</c> and the Mac write it: a value exactly
    /// half way goes to the even digit (0.25 → "0.2", 2.75 → "2.8"; .NET's own "F1" takes it away from zero).</summary>
    public static string Fixed(double x, int decimals, CultureInfo? culture = null)
    {
        // twice the number in units of its last place: a whole odd number only when it is exactly half way (0.15 isn't:
        // the nearest double lies under it)
        var units = 2 * Math.Pow(10, decimals);
        var twice = x * units;
        if (Math.Abs(twice) < 1e15 && Math.FusedMultiplyAdd(x, units, -twice) == 0 && Math.Abs(twice % 2) == 1)
            x = Math.Round(twice / 2, MidpointRounding.ToEven) / (units / 2);
        return x.ToString(
            "F" + decimals.ToString(CultureInfo.InvariantCulture), culture ?? CultureInfo.InvariantCulture);
    }

    /// <summary>The same for a long one.</summary>
    public static long Long(double x) =>
        double.IsNaN(x) ? 0 : x >= long.MaxValue ? long.MaxValue : x <= long.MinValue ? long.MinValue : (long)Rounded(x);
}
