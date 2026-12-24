// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Core;

/// <summary>Where everything of a <see cref="FlowPicture"/> stands (#315; every app's the same, number for number:
/// contracts/sources/flow-layout.json): from the stops and the ways alone, so no setup says where anything goes.
///
/// Left to right, the devices first. Every way is one stroke from the middle of a circle to the middle of the next,
/// seen only between them. The long way is the lowest. What hears the same sensor as Sukrara stands in its column. When
/// a name doesn't fit at the person's text size, the same map turns: top to bottom, the names beside, at full
/// size.</summary>
public static class FlowLayout
{
    /// <summary>The radius of a stop, and of Sukrara's.</summary>
    public const double Stop = 16, Sukrara = 19;

    /// <summary>From a circle to its ways and its name.</summary>
    public const double Gap = 3;

    /// <summary>The room before a column where a way changes height, against a level one.</summary>
    const double Wide = 1.15;
    /// <summary>The most room between two columns.</summary>
    const double Far = 104;
    /// <summary>Two ways that part and meet again bow this much to each side of the line between.</summary>
    const double Bow = 20;
    /// <summary>Two rows stand this much over and under the middle.</summary>
    const double Row = 22;
    /// <summary>Three stops in one column, one under another.</summary>
    const double Three = 42;
    /// <summary>What only listens stands at least this far along from its sensor.</summary>
    const double Near = 18;
    /// <summary>Names shrink to this much at most; then the map turns.</summary>
    const double Smallest = 0.78;
    /// <summary>The first and the last circle stand this far from the edge.</summary>
    const double Edge = 24;
    /// <summary>A row of the turned map.</summary>
    const double Tall = 52;

    /// <summary>From Sukrara down to what hears the same sensor, with a line of Sukrara's name between them.</summary>
    static double Under(double lineHeight) => Math.Max(58, 42 + lineHeight);

    public static FlowPlan Of(FlowPicture picture, double width, FlowInk ink, Func<FlowName, string> words) =>
        Level(new Graph(picture, words), width, ink) ?? Turned(new Graph(picture, words), width, ink);

    // MARK: the graph

    /// <summary>A stop being placed: its column and, in the end, its place.</summary>
    sealed class Put(FlowStop s, string name, string? note)
    {
        public FlowStop S => s;
        public string Name => name;
        public string? Note => note;
        public double R { get; } = s.Place == FlowPlace.Sukrara ? Sukrara : Stop;
        public int Col;
        public double X, Y;
        /// <summary>Its name stands over it: what is over the middle, so the ways stay free.</summary>
        public bool Above;
        /// <summary>Its name stands at its right: the middle one of three.</summary>
        public bool Beside;
        public List<string> Lines = [], Notes = [];

        public FlowPlace Place => s.Place;
        public int Rows => Lines.Count + Notes.Count;
        public FlowPoint At => new(X, Y);
    }

    /// <summary>A way between two stops being placed.</summary>
    sealed class Leg(FlowWay w, Put a, Put b, bool faint)
    {
        public FlowWay W => w;
        public Put A => a;
        public Put B => b;
        public bool Faint => faint;
    }

    /// <summary>Two ways from one stop to another: the direct one, the long one, and the one through the stops
    /// <c>On</c> it.</summary>
    sealed class Twin(Put from, Put to, Leg direct, List<Put> on)
    {
        public Put From => from;
        public Put To => to;
        public Leg Direct => direct;
        public List<Put> On => on;

        public bool Has(Leg l) => l != direct && (l.A == from || on.Contains(l.A)) && (l.B == to || on.Contains(l.B));
    }

    sealed class Graph
    {
        public List<Put> Puts { get; }
        public List<Leg> Legs { get; }
        public Put Sukrara { get; }
        /// <summary>What Sukrara sends to.</summary>
        public List<Put> Outs { get; }
        /// <summary>What gets the data and sends none on: the Dexcom app, a pump that only hears the sensor.</summary>
        public List<Put> Ends { get; }
        /// <summary>The one sensor of two ways that both pass other stops before they meet in Sukrara: neither is the
        /// straight one.</summary>
        public Put? Fork { get; }
        /// <summary>Two ways that start apart, or part at the <c>Fork</c>: the upper one, and the lower one.</summary>
        public List<Put> Upper { get; }
        public List<Put> Lower { get; }
        /// <summary>The sensor, when what hears it stands in Sukrara's own column, one step away: they fan out of
        /// it.</summary>
        public Put? Fan { get; }
        public Twin? Twin { get; }

        public Graph(FlowPicture picture, Func<FlowName, string> words)
        {
            Puts =
            [
                .. picture.Stops.Select(s =>
                    new Put(s, words(s.Name), s.Note is { } note ? words(new FlowName(note)) : null)),
            ];
            Put Of(FlowPlace place) => Puts.First(p => p.Place == place);
            Legs = [.. picture.Ways.Select(w => new Leg(w, Of(w.From), Of(w.To), picture.Faint(w)))];
            Sukrara = Of(FlowPlace.Sukrara);
            Outs = [.. Out(Sukrara).Select(l => l.B)];
            Ends = [.. Puts.Where(p => p != Sukrara && !Outs.Contains(p) && Into(p).Any() && !Out(p).Any())];
            var starts = Puts.Where(p => !Into(p).Any() && Out(p).Any()).ToList();
            if (starts.Count == 1)
            {
                var next = Out(starts[0]).Select(l => l.B).ToList();
                var apart = next.All(b =>
                    b != Sukrara && After(b).Contains(Sukrara) && !next.Any(n => After(n).Contains(b)));
                if (next.Count == 2 && apart) Fork = starts[0];
            }
            var heads = Fork is { } f ? [.. Out(f).Select(l => l.B)] : starts;
            List<Put> Own(int i, int other)
            {
                var theirs = After(heads[other]);
                return [heads[i], .. After(heads[i]).Where(p => !theirs.Contains(p) && !Ends.Contains(p))];
            }
            List<Put>[] own = heads.Count == 2 ? [Own(0, 1), Own(1, 0)] : [[], []];
            // a start with listeners of its own runs below: they stand under Sukrara
            bool Heard(List<Put> o) => o.Any(p => Out(p).Any(l => Ends.Contains(l.B)));
            var swap = Heard(own[0]) != Heard(own[1]) ? Heard(own[0]) : own[1].Count > own[0].Count;
            (Upper, Lower) = swap ? (own[1], own[0]) : (own[0], own[1]);
            foreach (var d in Legs)
            {
                var next = After(d.A);
                var between = Puts.Where(p => next.Contains(p) && After(p).Contains(d.B)).ToList();
                if (between.Count == 0) continue;
                Twin = new(d.A, d.B, d, between);
                break;
            }
            Columns();
            if (Upper.Count == 0 && Ends.Find(e => e.Col == Sukrara.Col) is { } end) Fan = Into(end).First().A;
        }

        public IEnumerable<Leg> Into(Put p) => Legs.Where(l => l.B == p);
        public IEnumerable<Leg> Out(Put p) => Legs.Where(l => l.A == p);

        /// <summary>Everything the ways from <paramref name="p"/> lead to, each once.</summary>
        List<Put> After(Put p)
        {
            var found = new List<Put>();
            foreach (var l in Out(p))
                foreach (var q in After(l.B).Append(l.B))
                    if (!found.Contains(q)) found.Add(q);
            return found;
        }

        /// <summary>A column after the last stop that sends to it; what isn't connected first, each in its
        /// own.</summary>
        void Columns()
        {
            for (var i = 0; i < Puts.Count; i++)
                foreach (var l in Legs) l.B.Col = Math.Max(l.B.Col, l.A.Col + 1);
            var joined = Puts.Where(p => Legs.Exists(l => l.A == p || l.B == p)).ToList();
            var alone = Puts.Where(p => !joined.Contains(p) && p != Sukrara).ToList();
            for (var i = 0; i < alone.Count; i++) alone[i].Col = i;
            foreach (var p in joined) p.Col += alone.Count;
            if (!joined.Contains(Sukrara)) Sukrara.Col = alone.Count;
            // beside another way it passes, what only listens would stand in that way: it goes under Sukrara
            if (Upper.Count > 0) foreach (var p in Ends) p.Col = Sukrara.Col;
            foreach (var p in Outs) p.Col = Sukrara.Col + 1;
        }

        public int Count => Puts.Max(p => p.Col) + 1;
    }

    // MARK: left to right

    static FlowPlan? Level(Graph m, double width, FlowInk ink)
    {
        double Longest(string? t) => Split(t ?? "").Select(ink.Width).DefaultIfEmpty(0).Max();
        double Word(Put p) => Math.Max(Longest(p.Name), Longest(p.Note));
        Heights(m, ink.LineHeight, p => p.Col);
        var at = Columns(m, width, Word);
        Heights(m, ink.LineHeight, p => at[p.Col]);
        // an app that only listens over another stop stands halfway to it, or nearer the sensor when that stop's name
        // needs the room: no row of its own
        if (m.Fan == null)
            foreach (var e in m.Ends)
            {
                if (m.Puts.Find(p => p != e && p.Col == e.Col && p.Y < 0 && p.Y > e.Y) is not { } under) continue;
                var half = (at[e.Col - 1] + at[e.Col]) / 2;
                e.X = Math.Max(Math.Min(half, under.X - e.R - 4 - Longest(under.Name) / 2), at[e.Col - 1] + Near);
            }
        var apart = ink.LineHeight * 0.6;

        double Room(Put p)
        {
            if (p.Beside)
            {
                var right = m.Puts.Where(q => q.Col > p.Col && Math.Abs(q.Y - p.Y) < Row).Select(q => q.X - q.R)
                    .DefaultIfEmpty(width - 2).Min();
                return right - p.X - p.R - 8;
            }
            var next = m.Puts.Where(q => !m.Ends.Contains(q) && Math.Abs(q.Col - p.Col) == 1)
                .Select(q => 2 * Math.Abs(q.X - p.X) - 8).DefaultIfEmpty(width).Min();
            var most = Math.Min(next, Math.Min(2 * p.X, 2 * (width - p.X)));
            return m.Puts.Where(q => q != p && !q.Beside && q.Above == p.Above).Select(q =>
            {
                var gap = Math.Abs(q.X - p.X) - apart;
                // its circle stands beside this name
                if (q.Above && q.Y < p.Y - Row) return 2 * (Math.Abs(q.X - p.X) - q.R - 4);
                // a row apart; a large name reaches down to the next row's
                if (Math.Abs(q.Y - p.Y) >= Math.Max(Row, ink.LineHeight)) return width;
                if (ink.Width(p.Name) + ink.Width(q.Name) <= 2 * gap) return ink.Width(p.Name) + 1;
                return 2 * gap * Longest(p.Name) / (Longest(p.Name) + Longest(q.Name));
            }).Append(most).Min();
        }

        var scale = m.Puts.Min(p => Math.Min(1, Room(p) / Longest(p.Name)));
        if (scale < Smallest) return null;
        double Scaled(string t) => ink.Width(t) * scale;
        var lh = ink.LineHeight * scale;
        foreach (var p in m.Puts)
        {
            p.Lines = Wrap(p.Name, Room(p), Scaled);
            p.Notes = p.Note == null ? []
                : Wrap(p.Note, Math.Min(at[1] - at[0] + 16, 2 * Math.Min(p.X, width - p.X)), Scaled);
        }

        // names of stops at one height stand on one line, under the largest icon there
        double Foot(Put p) => m.Puts.Where(q => !q.Above && !q.Beside && q.Y == p.Y).Max(q => q.R) + Gap;
        double Top(Put p) =>
            p.Beside ? p.Y - lh * p.Rows / 2 : p.Above ? p.Y - p.R - Gap - lh * p.Rows : p.Y + Foot(p);
        // the circles with one line of name stand in the middle of the card; more lines use the padding, and the other
        // side gets as much
        var high = m.Puts.Min(p => p.Above ? p.Y - p.R - Gap - lh : p.Y - p.R);
        var low = m.Puts.Max(p => p.Above || p.Beside ? p.Y + p.R : p.Y + Foot(p) + lh);
        var above = high - m.Puts.Min(p => Math.Min(Top(p), p.Y - p.R));
        var below = m.Puts.Max(p => Math.Max(p.Y + p.R, Top(p) + lh * p.Rows)) - low;
        var pad = Math.Max(12, 8 + Math.Max(0, Math.Max(above, below)));
        foreach (var p in m.Puts) p.Y += pad - high;
        var texts = Texts(m, lh, p => p.Beside ? p.X + p.R + 5 : p.X, Top, p => p.Beside);
        return Plan(
            m, width, low - high + 2 * pad, turned: false, scale, lh, texts,
            Tracks(m, false, 0, pad - high, new Boxes(texts, Scaled, lh)));
    }

    /// <summary>The lines of every name and, under it, of its note.</summary>
    static ValueList<FlowText> Texts(
        Graph m, double lineHeight, Func<Put, double> x, Func<Put, double> top, Func<Put, bool> start) =>
        [
            .. m.Puts.SelectMany(p => p.Lines.Concat(p.Notes).Select((t, i) => new FlowText(
                p.Place, t, x(p), top(p) + lineHeight * i, Start: start(p), Note: i >= p.Lines.Count))),
        ];

    static FlowPlan Plan(
        Graph m, double width, double height, bool turned, double scale, double lineHeight, ValueList<FlowText> texts,
        ValueList<FlowTrack> tracks) =>
        new(
            width, height, turned, scale, lineHeight, [.. m.Puts.Select(p => new FlowSpot(p.S, p.At, p.R))], texts,
            tracks);

    /// <summary>The middle of every column.</summary>
    static List<double> Columns(Graph m, double width, Func<Put, double> word)
    {
        var last = m.Count - 1;
        var first = Math.Max(Edge, m.Puts.Where(p => p.Col == 0).Max(p => word(p) / 2 + 2));
        var end = Math.Max(
            Edge, m.Puts.Where(p => p.Col == last).Max(p => p.Beside ? p.R + 7 + word(p) : word(p) / 2 + 2));
        if (last == 0) return [width / 2];
        var share = Enumerable.Repeat(1.0, last).ToArray();
        foreach (var l in m.Legs) if (l.A.Y != l.B.Y) share[l.B.Col - 1] = Wide;
        if (m.Twin is { } t) for (var i = t.From.Col; i < t.To.Col; i++) share[i] = Wide;
        var free = width - first - end;
        var total = share.Sum();
        var gaps = share.Select(s => Math.Min(Far, free / total * s)).ToList();
        List<double> at = [first + (free - gaps.Sum()) / 2];
        foreach (var g in gaps) at.Add(at[^1] + g);
        return at;
    }

    /// <summary>The heights, from the middle line (0), and whose name stands over it. <paramref name="x"/> = where each
    /// stop is, for the bow.</summary>
    static void Heights(Graph m, double lineHeight, Func<Put, double> x)
    {
        foreach (var p in m.Puts) (p.X, p.Y, p.Above, p.Beside) = (x(p), 0, false, false);
        var passes = m.Upper.Count > 0 && m.Ends.Count > 0;
        foreach (var p in m.Upper) p.Y = -Row;
        foreach (var p in m.Lower) p.Y = passes ? Under(lineHeight) / 2 : m.Twin == null ? Row : Row + 4;
        // the stops stand on the bow, not the bow on the stops
        if (m.Twin is { } t) foreach (var p in t.On) p.Y = Math.Floor(Bowed(t, -Bow, p.X, false) * 2 + 0.5) / 2;
        var pumps = m.Ends.Where(p => p.Place.Kind == FlowKind.Device).ToList();
        var apps = m.Ends.Where(p => p.Place.Kind != FlowKind.Device).ToList();
        if (m.Fan != null)
        {
            // what hears the sensor, over Sukrara: apps first, a pump between
            List<Put> over = [.. apps, .. pumps];
            var step = over.Count == 1 ? Row : Three;
            for (var i = 0; i < over.Count; i++) over[i].Y = -step + i * Three;
            m.Sukrara.Y = step;
            if (over.Count > 1) over[^1].Beside = true;
        }
        else if (passes) foreach (var p in m.Ends) p.Y = Under(lineHeight);
        else
        {
            // over the way it isn't on; a stop of that way in its column needs a row of its own
            foreach (var p in pumps)
                p.Y = m.Puts.Exists(q => q != p && !m.Ends.Contains(q) && q.Col == p.Col) ? -2 * Row : -24;
            foreach (var p in apps)
            {
                var least = m.Puts.Where(q => q != p && q.Col == p.Col).Select(q => q.Y).DefaultIfEmpty(0).Min();
                p.Y = (least < 0 ? least : -2) - 30;
            }
        }
        for (var i = 0; i < m.Outs.Count; i++)
            m.Outs[i].Y = m.Sukrara.Y + (m.Outs.Count == 1 ? 0 : i == 0 ? -Row : Row);
        foreach (var p in m.Puts) p.Above = p.Y < 0 && !p.Beside;
        if (m.Outs.Count == 2) m.Outs[0].Above = true;
    }

    // MARK: how a way runs

    /// <summary>The height at <paramref name="u"/> of the line from one end of <paramref name="t"/> to the other, bowed
    /// by <paramref name="by"/> in the middle: one even arc.</summary>
    static double Bowed(Twin t, double by, double u, bool turned)
    {
        var a = turned ? t.From.At.Swapped : t.From.At;
        var b = turned ? t.To.At.Swapped : t.To.At;
        var k = (u - a.X) / (b.X - a.X);
        return a.Y + (b.Y - a.Y) * k + 4 * by * k * (1 - k);
    }

    /// <summary>A way, from the middle of a circle to the middle of the next, cut at the circles: it goes on behind
    /// them. Along = the way the map runs (right, or down when <paramref name="turned"/>). <paramref name="side"/>: how
    /// far the bow goes when turned.</summary>
    static ValueList<FlowPoint> Arc(Graph m, Leg l, bool turned, double side)
    {
        var a = turned ? l.A.At.Swapped : l.A.At;
        var b = turned ? l.B.At.Swapped : l.B.At;
        var s = (b.Y - a.Y) / (b.X - a.X);
        List<FlowPoint> whole;
        var direct = l == m.Twin?.Direct;
        if (m.Twin is { } t && (t.Has(l) || direct && !turned))
        {
            // over a long way from below the direct one bows less, so three ways reach Sukrara apart
            var by = !direct ? turned ? side : -Bow : m.Lower.Count == 0 ? Bow : 0.8 * Bow;
            whole =
            [
                .. Enumerable.Range(0, 81).Select(i =>
                {
                    var u = a.X + (b.X - a.X) * i / 80;
                    return new FlowPoint(u, Bowed(t, by, u, turned));
                }),
            ];
        }
        else if (s == 0) whole = [a, b];
        else if (!turned && l.B.Col - l.A.Col > 1 && !m.Ends.Contains(l.B))
        {
            // past the others: level, then to its height in the last column; steeper when it meets two more there
            var last = m.Puts.Where(p => p.Col == l.B.Col - 1).Max(p => p.X);
            var k = new FlowPoint(m.Twin == null ? last : Math.Max(last, b.X - 2 * Math.Abs(b.Y - a.Y) / 0.95), a.Y);
            whole = [a, .. Cubic(k, b, 0, 2 * (b.Y - k.Y) / (b.X - k.X))];
        }
        // out of one sensor, or out of Sukrara
        else if (m.Ends.Contains(l.B) || m.Outs.Contains(l.B) || l.A == m.Fork || l.A == m.Fan && !turned)
            whole = Cubic(a, b, 1.7 * s, 0.3 * s);
        // two ways meet and go on as one
        else if (m.Into(l.B).Skip(1).Any() && l.B != m.Sukrara) whole = Cubic(a, b, 0.75 * s, 1.25 * s);
        // on from a level line
        else whole = Cubic(a, b, 0, 2 * s);
        var all = Even(whole);
        var from = all.FindLastIndex(p => (p - a).Length < l.A.R + Gap) + 1;
        var hit = all.FindIndex(p => (p - b).Length < l.B.R + Gap);
        var to = hit > from + 1 ? hit : all.Count;
        var start = Math.Min(from, all.Count - 2);
        var seen = all.GetRange(start, to - start);
        return [.. Even(turned ? [.. seen.Select(p => p.Swapped)] : seen)];
    }

    /// <summary>From <paramref name="a"/> to <paramref name="b"/> with the slope <paramref name="m0"/> at the start and
    /// <paramref name="m1"/> at the end: a Bézier with its handles at the thirds.</summary>
    static List<FlowPoint> Cubic(FlowPoint a, FlowPoint b, double m0, double m1)
    {
        var third = (b.X - a.X) / 3;
        var c = new FlowPoint(a.X + third, a.Y + m0 * third);
        var d = new FlowPoint(b.X - third, b.Y - m1 * third);
        return
        [
            .. Enumerable.Range(0, 61).Select(i =>
            {
                double t = i / 60.0, n = 1 - t;
                return a * (n * n * n) + c * (3 * n * n * t) + d * (3 * n * t * t) + b * (t * t * t);
            }),
        ];
    }

    /// <summary>The same line with its points evenly apart, about one a pt.</summary>
    static List<FlowPoint> Even(List<FlowPoint> p)
    {
        List<double> at = [0];
        for (var i = 1; i < p.Count; i++) at.Add(at[^1] + (p[i] - p[i - 1]).Length);
        var n = Math.Max(12, (int)at[^1]);
        var j = 0;
        var points = new List<FlowPoint>(n + 1);
        for (var i = 0; i <= n; i++)
        {
            var want = at[^1] * i / n;
            while (j < p.Count - 2 && at[j + 1] < want) j++;
            var len = at[j + 1] - at[j];
            points.Add(p[j] + (p[j + 1] - p[j]) * (len > 0 ? Math.Clamp((want - at[j]) / len, 0, 1) : 0));
        }
        return points;
    }

    // MARK: signs and discs

    /// <summary>Where the names are.</summary>
    sealed class Boxes(ValueList<FlowText> texts, Func<string, double> wide, double lineHeight)
    {
        /// <summary>A disc of radius <paramref name="r"/> at <paramref name="o"/> would touch a name.</summary>
        public bool Under(FlowPoint o, double r) => Touches(o, r, r);

        /// <summary>A sign <paramref name="half"/> as wide, at <paramref name="o"/>, would touch a name.</summary>
        public bool Hit(FlowPoint o, double half) => Touches(o, half + 2, 6);

        bool Touches(FlowPoint o, double across, double down) => texts.Any(t =>
        {
            var w = wide(t.Text);
            var left = t.Start ? t.X : t.X - w / 2;
            return o.X + across > left && o.X - across < left + w && o.Y + down > t.Y && o.Y - down < t.Y + lineHeight;
        });
    }

    /// <summary>How many signs a way has: <c>Either</c> shows both.</summary>
    public static int Signs(FlowWay w) => w.Via == FlowVia.Either ? 2 : 1;

    static ValueList<FlowTrack> Tracks(Graph m, bool turned, double side, double middle, Boxes names)
    {
        var ways = m.Legs.Select(l => Arc(m, l, turned, side)).ToList();
        return [.. m.Legs.Select((l, i) => Track(m, l, ways, i, turned, middle, names))];
    }

    static FlowTrack Track(
        Graph m, Leg l, List<ValueList<FlowPoint>> ways, int i, bool turned, double middle, Boxes names)
    {
        var line = ways[i];
        var disc = Disc(FlowPoint.LengthOf(line));
        var stops = l.W.Now is FlowNow.Broken or FlowNow.Held;
        var cut = Cut(line);
        if (stops)
        {
            // a large name may reach the middle of the way: the disc goes on past it, or stays before it
            var last = line.Count - 1;
            var on = Enumerable.Range(cut, Math.Max(last * 3 / 4 - cut + 1, 0));
            var back = Enumerable.Range(last / 4, Math.Max(cut - last / 4 + 1, 0)).Reverse();
            cut = on.Concat(back).Where(k => !names.Under(line[k], disc / 2 + 1)).Append(cut).First();
        }
        var half = Signs(l.W) * 7.0;
        bool Free(FlowPoint o) =>
            !m.Puts.Exists(p => (o - p.At).Length < p.R + 9) && !names.Hit(o, half)
            && !(stops && (o - line[cut]).Length <= disc / 2 + half + 1)
            && !ways.Where((_, k) => k != i).Any(way => way.Any(p => (p - o).Length < 8));
        // outside: under the long way and what is under the middle, over the rest; turned, at the left of the long way
        var mid = turned ? line[line.Count / 2].X : line[line.Count / 2].Y;
        var longWay = l == m.Twin?.Direct || m.Ends.Count > 0 && l.B == m.Sukrara && l.B.Col - l.A.Col > 1;
        var outside = longWay || !turned && mid > middle + 1 ? -1.0 : 1.0;
        var off = !turned ? 10.5 : Signs(l.W) == 2 ? 20 : 13;
        // on a stopped way the sign says how it came, so it goes before the disc
        double[] places = stops ? [0.24, 0.18, 0.3, 0.12] : [0.5, 0.42, 0.58, 0.34, 0.66, 0.26, 0.74];
        FlowPoint At(double to, double f)
        {
            var k = Math.Max(2, (int)(f * (line.Count - 1)));
            var step = line[k] - line[k - 2];
            var n = step * (1 / Math.Max(step.Length, 0.01));
            return line[k] + new FlowPoint(n.Y, -n.X) * (off * to);
        }
        double[] sides = [outside, -outside];
        FlowPoint? sign = l.Faint ? null
            : sides.SelectMany(to => places.Select(f => At(to, f))).Where(Free).Select(p => (FlowPoint?)p)
                .FirstOrDefault();
        return new(l.W, l.Faint, line, cut, disc, sign);
    }

    /// <summary>Where the disc of a broken or held way stands: in the middle, on a very short way further on, so some
    /// red shows.</summary>
    static int Cut(ValueList<FlowPoint> p)
    {
        var length = FlowPoint.LengthOf(p);
        var disc = Disc(length);
        return (int)(Math.Max(length / 2, Math.Min(7 + (disc + 3) / 2, length - disc / 2)) / length * (p.Count - 1));
    }

    /// <summary>A smaller disc on a short way.</summary>
    static double Disc(double length) => length < 38 ? 14 : 17;

    static string[] Split(string text) => text.Split(' ', StringSplitOptions.RemoveEmptyEntries);

    static List<string> Wrap(string text, double room, Func<string, double> wide)
    {
        var lines = new List<string>();
        foreach (var w in Split(text))
        {
            if (lines.Count > 0 && wide(lines[^1] + " " + w) <= room) lines[^1] += " " + w;
            else lines.Add(w);
        }
        return lines;
    }

    // MARK: turned

    /// <summary>The same map from top to bottom: a row a stop, the ways side by side, the names at the right at full
    /// size.</summary>
    static FlowPlan Turned(Graph m, double width, FlowInk ink)
    {
        Heights(m, ink.LineHeight, p => p.Col);
        var lh = ink.LineHeight;
        // a listener goes twice as far when the same sensor also feeds a pump beside it
        var twice = m.Ends.Where(e => e.Place.Kind == FlowKind.App
            && m.Into(e).Any(l => m.Out(l.A).Any(o => o.B != e && o.B != m.Sukrara))).ToList();
        // the long way runs straight down at the left, the other stops at its right, by their names
        var right = m.Upper.Count > m.Lower.Count || m.Ends.Count > 0 ? m.Upper : m.Lower;
        var first = m.Outs.Count == 2 ? m.Outs[0] : null;
        double Lane(Put p) =>
            twice.Contains(p) ? 2 : right.Contains(p) || m.Ends.Contains(p) || p == first ? 1 : 0;
        var widest = Math.Max(m.Puts.Max(Lane), m.Twin == null ? 0 : right.Count == 0 ? 1 : 1.5);
        var longest = m.Puts.SelectMany(p => Split(p.Name).Concat(Split(p.Note ?? ""))).Max(ink.Width);
        var apart = Math.Min(Math.Max((width - 48 - longest) / Math.Max(widest, 1), 34), 52);
        var names = 48 + apart * widest;
        foreach (var p in m.Puts) p.X = 20 + apart * Lane(p);
        // what only listens comes right after its sensor, Sukrara after everything that leads to it
        var order = m.Puts.Where(p => !m.Ends.Contains(p)).OrderBy(p => p.Col)
            .SelectMany(p => m.Ends.Where(e => m.Into(e).First().A == p).Prepend(p));
        var y = 0.0;
        foreach (var p in order)
        {
            p.Lines = Wrap(p.Name, width - names, ink.Width);
            p.Notes = Wrap(p.Note ?? "", width - names, ink.Width);
            var h = Math.Max(Tall, lh * p.Rows + 8);
            p.Y = y + h / 2;
            y += h;
        }
        if (m.Twin is { } t) foreach (var p in t.On) p.X = Bowed(t, apart, p.Y, true);
        foreach (var p in m.Puts) p.Y += 10;
        var texts = Texts(m, lh, _ => names, p => p.Y - lh * p.Rows / 2, _ => true);
        return Plan(
            m, width, y + 20, turned: true, 1, lh, texts, Tracks(m, true, apart, 0, new Boxes(texts, ink.Width, lh)));
    }
}
