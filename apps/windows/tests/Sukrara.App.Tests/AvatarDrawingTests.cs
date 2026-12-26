// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using SkiaSharp;
using Sukrara.Graph;
using Sukrara.Share;
using Sukrara.Testing;
using Ground = Sukrara.App.AvatarDrawing.Ground;
using Mark = Sukrara.App.AvatarDrawing.Mark;

namespace Sukrara.App.Tests;

/// <summary>The v1 picture as PROTOCOL-v2 "Profiles" pins it (Android's AvatarDrawingTest draws the same
/// numbers).</summary>
public class AvatarDrawingTests
{
    static AvatarDrawing V1(int c, string s, int a, long n, string name = "A") => AvatarDrawing.Of(Avatar.V1(c, s, a, n), name);

    static Avatar? Newer(string json)
    {
        using var doc = System.Text.Json.JsonDocument.Parse(json);
        return Avatar.FromWire(doc.RootElement);
    }

    [Fact]
    public void DotsMatchTheContractVectors()
    {
        var check = new Check();
        foreach (var c in Contracts.Object("protocol/identity/avatar-v1.json").Array("dots"))
        {
            var seed = c.Long("seed")!.Value;
            var want = c.Array("circles").Select(x => x.Items.Select(n => n.GetDouble()).ToArray()).ToList();
            var got = V1(0, "dots", 0, seed).Marks.Cast<Mark.Circle>().ToList();
            check.Equal(want.Count, got.Count, $"{seed}");
            foreach (var (e, m) in want.Zip(got))
            {
                check.Near(e[0], m.At.X, $"{seed} x", 1e-5);
                check.Near(e[1], m.At.Y, $"{seed} y", 1e-5);
                check.Near(e[2], m.R, $"{seed} r", 1e-5);
                check.Equal((int)e[3], m.Alpha, $"{seed} alpha");
            }
        }
        check.Done(atLeast: 21);
    }

    [Fact]
    public void GradientRunsAlongTheAngleWithThePalette()
    {
        var g = Assert.IsType<Ground.Gradient>(V1(2, "cube", 0, 1).Background);
        Assert.True(g.A == 0xFFFF_8A65 && g.B == 0xFFBF_360C);
        Assert.True(Math.Abs(g.From.X) < 1e-9 && Math.Abs(g.From.Y - 0.5) < 1e-9 && Math.Abs(g.To.X - 1) < 1e-9);
        var turned = Assert.IsType<Ground.Gradient>(V1(0, "cube", 90, 1).Background);
        Assert.True(Math.Abs(turned.From.Y) < 1e-9 && Math.Abs(turned.To.Y - 1) < 1e-9);
    }

    [Fact]
    public void Shapes()
    {
        Assert.Equal([235, 170, 110], V1(0, "cube", 0, 0).Marks.Select(m => Assert.IsType<Mark.Polygon>(m).Alpha));
        var drop = V1(0, "drop", 0, 0).Marks;
        Assert.True(drop[0] is Mark.Circle c && Math.Abs(c.At.Y - 0.62) < 1e-9 && Math.Abs(c.R - 0.2) < 1e-9);
        Assert.True(drop[1] is Mark.Polygon p && Math.Abs(p.Points[1].Y - 0.2) < 1e-9);
        var rings = V1(0, "rings", 0, 0).Marks.Select(m => Assert.IsType<Mark.Ring>(m)).ToList();
        Assert.All(rings, r => Assert.Equal(0.03, r.Width));
        Assert.Equal([0.36, 0.27, 0.18, 0.09], rings.Select(r => Math.Round(r.R, 9)));
        Assert.Equal([220, 180, 140, 100], rings.Select(r => r.Alpha));
        Assert.Equal([new Mark.Letter("Ñ", 240)], V1(0, "letter", 0, 0, " ñandú").Marks);
    }

    [Fact]
    public void UnknownVersionOrNoneDrawsTheGreyInitial()
    {
        var newer = Newer("""{"v":2,"x":1}""");
        Assert.NotNull(newer);
        foreach (var a in new[] { newer, null })
        {
            var d = AvatarDrawing.Of(a, "maria");
            Assert.Equal(new Ground.Solid(0xFF78_909C), d.Background);
            Assert.Equal([new Mark.Letter("M", 240)], d.Marks);
        }
        Assert.Equal([new Mark.Letter("?", 240)], AvatarDrawing.Of(null, "  ").Marks);
    }

    /// <summary>Round, in its colours, with the letter's box in the middle; also a letter Windows' own font
    /// lacks.</summary>
    [Theory, InlineData("Ana"), InlineData("美"), InlineData("🍎")]
    public void DrawsAPicture(string name)
    {
        using var picture = AvatarDrawing.Of(null, name).Image(40);
        Assert.True(picture.Width == 80 && picture.Height == 80);
        Assert.Equal(0, picture.GetPixel(0, 0).Alpha);
        Assert.Equal(new SKColor(0x78, 0x90, 0x9C), picture.GetPixel(40, 2));
        var ink = (from x in Enumerable.Range(0, 80)
                   from y in Enumerable.Range(0, 80)
                   where picture.GetPixel(x, y) is { Alpha: 255 } c && Math.Abs(c.Red - 0x78) > 40
                   select (x, y)).ToList();
        Assert.True(ink.Count > 50, "there is a letter");
        Assert.InRange((ink.Min(p => p.x) + ink.Max(p => p.x)) / 2.0, 37, 42);
        Assert.InRange((ink.Min(p => p.y) + ink.Max(p => p.y)) / 2.0, 37, 42);
    }

    [Fact]
    public void EditorOpsKeepThePictureEditable()
    {
        var draft = new IdentityDraft("Ana", Newer("""{"v":9}"""));
        Assert.True(draft.Editable.IsKnown, "a newer picture: customizing starts from a fresh one");
        Assert.True(draft.Shape == null && draft.Colors == null, "drawn as the grey initial: nothing selected");
        Assert.Null(new IdentityDraft("Ana", null).Shape);
        draft.SetShape("rings");
        Assert.True(draft.Shape == "rings" && draft.Avatar is { IsKnown: true });
        draft.SetColors(3);
        Assert.True(draft.Colors == 3 && draft.Shape == "rings");
        draft.Type(new string('a', 50));
        Assert.Equal(40, draft.Name.Length);
        draft.Type("  ");
        Assert.Equal("Type a name", draft.Greyed?.Reason);
    }
}
