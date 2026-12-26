// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.RegularExpressions;
using System.Xml.Linq;
using SkiaSharp;
using Sukrara.Core;
using Sukrara.Graph;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

/// <summary>What Windows is told of the package (apps/windows/package) is what the code does.</summary>
public partial class WidgetPackageTests
{
    static readonly string repo = Path.GetFullPath(Path.Combine(Contracts.Root, ".."));
    static readonly string windows = Path.Combine(repo, "apps", "windows");
    static readonly string pictures = Path.Combine(repo, "assets", "brand", "sukrara", "windows");

    static readonly XDocument manifest = XDocument.Load(Path.Combine(windows, "package", "Package.appxmanifest"));

    /// <summary>Whatever namespace it is in.</summary>
    static IEnumerable<XElement> All(XContainer inside, string name) => inside.Descendants().Where(e => e.Name.LocalName == name);

    static string? Said(XElement e, string attribute) => (string?)e.Attribute(attribute);

    static Dictionary<string, string> Texts(string language) =>
        XDocument.Load(Path.Combine(windows, "package", "Strings", language, "Resources.resw")).Root!.Elements("data")
            .ToDictionary(d => Said(d, "name")!, d => d.Element("value")!.Value);

    /// <summary>The picker offers each widget the code has, in the sizes and by the names it has, in both languages.</summary>
    [Fact]
    public void ThePickerOffersTheCodesWidgets()
    {
        var offered = All(manifest, "Definition").ToList();
        Assert.Equal(SukraraWidgetBundle.Widgets.Select(w => w.Kind.RawValue), offered.Select(d => Said(d, "Id")));
        foreach (var (widget, definition) in SukraraWidgetBundle.Widgets.Zip(offered))
        {
            Assert.Equal(
                widget.Sizes.Select(s => s.ToString().ToLowerInvariant()), All(definition, "Size").Select(s => Said(s, "Name")));
            foreach (var (language, folder) in new[] { (AppLanguage.En, "en-US"), (AppLanguage.Es, "es-ES") })
            {
                var (words, texts) = (new WidgetWords(language), Texts(folder));
                Assert.Equal(widget.Name(words), texts[Said(definition, "DisplayName")!["ms-resource:".Length..]]);
                Assert.Equal(widget.Description(words), texts[Said(definition, "Description")!["ms-resource:".Length..]]);
            }
        }
        // Windows also puts the small size on the lock screen: not until somebody has seen how long an old card stays there
        Assert.DoesNotContain("small", All(manifest, "Size").Select(s => Said(s, "Name")));
        // every text the manifest names is in both
        var named = Named().Matches(manifest.ToString()).Select(m => m.Groups[1].Value).ToHashSet();
        Assert.Equal(named.Order(), Texts("en-US").Keys.Order());
        Assert.Equal(named.Order(), Texts("es-ES").Keys.Order());
    }

    [GeneratedRegex("ms-resource:(\\w+)")]
    private static partial Regex Named();

    /// <summary>The picker lists Sukrara by the name the person knows, and shows each widget in the theme the PC has: its light picture
    /// is also the one for a board that asks for no theme.</summary>
    [Fact]
    public void ThePickerHasSukrarasNameAndAPictureForEachTheme()
    {
        var offer = Assert.Single(All(manifest, "AppExtension"), e => Said(e, "Name") == "com.microsoft.windows.widgets");
        foreach (var language in new[] { "en-US", "es-ES" })
            Assert.Equal(
                Said(Assert.Single(All(manifest, "VisualElements")), "DisplayName"),
                Texts(language)[Said(offer, "DisplayName")!["ms-resource:".Length..]]);
        foreach (var definition in All(manifest, "Definition"))
        {
            var themes = Assert.Single(All(definition, "ThemeResources"));
            string Picture(XElement? theme) => Said(Assert.Single(
                theme!.Elements().Where(e => e.Name.LocalName == "Screenshots").Elements()), "Path")!;
            XElement? Theme(string name) => themes.Elements().SingleOrDefault(e => e.Name.LocalName == name);
            var id = Said(definition, "Id");
            Assert.Equal(
                ($@"Assets\{id}-light.png", $@"Assets\{id}-light.png", $@"Assets\{id}-dark.png"),
                (Picture(themes), Picture(Theme("LightMode")), Picture(Theme("DarkMode"))));
        }
    }

    /// <summary>Windows starts the program that is there, with the word it waits for, and asks it for the class it has.</summary>
    [Fact]
    public void WindowsStartsTheProgramAsItExpects()
    {
        var program = File.ReadAllText(Path.Combine(windows, "src", "Sukrara.Widget", "Program.cs"));
        string Constant(string name) => Regex.Match(program, $"{name} = \"([^\"]+)\"").Groups[1].Value;
        var server = Assert.Single(All(manifest, "ExeServer"), s => Said(s, "Executable") == "Sukrara.Widget.exe");
        Assert.Equal(Constant("Argument"), Said(server, "Arguments"));
        Assert.Equal(Constant("ProviderClass"), Said(Assert.Single(All(server, "Class")), "Id"));
        Assert.Equal(Constant("ProviderClass"), Said(Assert.Single(All(manifest, "CreateInstance")), "ClassId"));
        Assert.Equal(SukraraIDs.UrlScheme, Said(Assert.Single(All(manifest, "Protocol")), "Name"));
    }

    /// <summary>What Windows needs to start Sukrara, for the person or by itself, is what the code waits for.</summary>
    [Fact]
    public void WindowsStartsSukraraAsItExpects()
    {
        // a clicked notification
        var clicks = Assert.Single(All(manifest, "ExeServer"), s => Said(s, "Executable") == "Sukrara.exe");
        Assert.True(LaunchPlan.FromNotification([Said(clicks, "Arguments")!]));
        Assert.Equal(
            Said(Assert.Single(All(manifest, "ToastNotificationActivation")), "ToastActivatorCLSID"), Said(Assert.Single(All(clicks, "Class")), "Id"));
        // Start with Windows: off until the person turns it on
        var startup = Assert.Single(All(manifest, "StartupTask"));
        Assert.Equal((PackageStartup.TaskID, "false"), (Said(startup, "TaskId"), Said(startup, "Enabled")));
        Assert.Equal("Sukrara.exe", Said(startup.Parent!, "Executable"));
        // the camera and Bluetooth, which Windows keeps from a package that doesn't ask for them
        Assert.Equal(["webcam", "bluetooth"], All(manifest, "DeviceCapability").Select(c => Said(c, "Name")));
    }

    /// <summary>The Store never closes a Sukrara that watches: on a Windows that would, this version doesn't install.</summary>
    [Fact]
    public void AnUpdateWaitsUntilSukraraIsClosed()
    {
        Assert.Equal("defer", Assert.Single(All(manifest, "UpdateWhileInUse")).Value);
        var least = Version.Parse(Said(Assert.Single(All(manifest, "TargetDeviceFamily")), "MinVersion")!);
        Assert.True(least >= new Version(10, 0, 26100), $"{least} knows no UpdateWhileInUse");
    }

    /// <summary>Its family name is Windows' own sum of the name and the publisher; the notifications, the data's folder and the
    /// updates go by it.</summary>
    [Fact]
    public void TheFamilyNameIsTheManifests()
    {
        var identity = Assert.Single(All(manifest, "Identity"));
        var hash = System.Security.Cryptography.SHA256.HashData(System.Text.Encoding.Unicode.GetBytes(Said(identity, "Publisher")!));
        var bits = string.Concat(hash.Take(8).Select(b => Convert.ToString(b, 2).PadLeft(8, '0'))) + "0";
        var publisher = string.Concat(
            Enumerable.Range(0, 13).Select(i => "0123456789abcdefghjkmnpqrstvwxyz"[Convert.ToInt32(bits.Substring(i * 5, 5), 2)]));
        Assert.Equal(SukraraIDs.PackageFamily, $"{Said(identity, "Name")}_{publisher}");
        Assert.Equal(SukraraIDs.PackageAppID, $"{SukraraIDs.PackageFamily}!{Said(Assert.Single(All(manifest, "Application")), "Id")}");
    }

    /// <summary>The website's version has nothing of the package: its project takes it in only when it is told to, and nothing else
    /// names the widgets' program or Windows' library for them.</summary>
    [Fact]
    public void TheWebsitesVersionHasNothingOfThePackage()
    {
        var project = XDocument.Load(Path.Combine(windows, "src", "Sukrara", "Sukrara.csproj"));
        const string Packaged = "'$(SukraraPackaged)' == 'true'";
        var import = Assert.Single(project.Descendants("Import"));
        Assert.Contains("Package.targets", Said(import, "Project"), StringComparison.Ordinal);
        Assert.Equal(Packaged, Said(import, "Condition"));
        Assert.Equal(
            [("None", "'$(SukraraPackaged)' != 'true'"), ("MSIX", Packaged)],
            project.Descendants("WindowsPackageType").Select(t => (t.Value, Said(t, "Condition")!)));
        foreach (var file in Directory.EnumerateFiles(Path.Combine(windows, "src"), "*.csproj", SearchOption.AllDirectories)
            .Where(f => Path.GetFileName(f) != "Sukrara.Widget.csproj"))
            Assert.DoesNotContain(
                XDocument.Load(file).Descendants().Attributes("Include"),
                a => a.Value.Contains("WindowsAppSDK.Widgets", StringComparison.Ordinal)
                    || a.Value.Contains("Sukrara.Widget.csproj", StringComparison.Ordinal));
    }

    // MARK: the package's pictures (assets/brand/sukrara/windows). SUKRARA_WRITE_PICTURES=1 draws them again.

    /// <summary>Side in px, by name. The icon in the taskbar and the lists has no plate behind it (<c>altform-unplated</c>).
    /// </summary>
    static readonly (string Name, int Side)[] logos =
    [
        ("StoreLogo", 50), ("StoreLogo.scale-200", 100), ("Square150x150Logo", 150), ("Square150x150Logo.scale-200", 300),
        ("Square44x44Logo", 44), ("Square44x44Logo.scale-200", 88),
        .. new[] { 24, 32, 48, 256 }.Select(s => ($"Square44x44Logo.targetsize-{s}_altform-unplated", s)),
    ];

    static SKBitmap Logo(int side)
    {
        using var icon = SKBitmap.Decode(Path.Combine(repo, "assets", "brand", "sukrara", "macos", "AppIcon-1024.png"));
        return icon.Resize(new SKImageInfo(side, side), new SKSamplingOptions(SKFilterMode.Linear, SKMipmapMode.Linear));
    }

    /// <summary>The picker's picture of a widget, 300 × 304 as Microsoft asks: the card without a reading. An example would be a
    /// glucose that isn't anybody's, in the very place where a person looks for theirs.</summary>
    static SKBitmap Preview(WidgetKind kind, bool dark, AppLanguage language)
    {
        const double Room = 16;
        using var card = GlucoseCard.WidgetImage(
            kind.Surface, new Size(300 - 2 * Room, 304 - 2 * Room), new GraphConfig(), new CardData { Readings = [], Now = 1_800_000_000 },
            GlucoseUnit.Mgdl, dark, tinted: false, scale: 1, overflow: Room,
            words: language == AppLanguage.Es ? CardWords.Es : CardWords.En);
        var rounded = new SKBitmap(card.Info);
        using var canvas = new SKCanvas(rounded);
        canvas.Clear(SKColors.Transparent);
        canvas.ClipRoundRect(new SKRoundRect(new SKRect(0, 0, 300, 304), 8, 8), antialias: true);
        canvas.DrawBitmap(card, 0, 0, SKSamplingOptions.Default);
        return rounded;
    }

    static IEnumerable<(string Path, Func<SKBitmap> Draw)> Pictures =>
    [
        .. logos.Select(l => ($"{l.Name}.png", (Func<SKBitmap>)(() => Logo(l.Side)))),
        .. from kind in WidgetKind.AllCases
           from dark in new[] { false, true }
           from language in AppLanguage.AllCases
           select (
               $"{(language == AppLanguage.Es ? @"es-ES\" : "")}{kind.RawValue}-{(dark ? "dark" : "light")}.png",
               (Func<SKBitmap>)(() => Preview(kind, dark, language))),
    ];

    [Fact]
    public void EveryPictureTheManifestNamesIsThere()
    {
        if (Environment.GetEnvironmentVariable("SUKRARA_WRITE_PICTURES") == "1")
            foreach (var (path, draw) in Pictures)
            {
                var file = Path.Combine(pictures, path);
                Directory.CreateDirectory(Path.GetDirectoryName(file)!);
                using var drawn = draw();
                using var png = drawn.Encode(SKEncodedImageFormat.Png, 100);
                File.WriteAllBytes(file, png.ToArray());
            }
        Assert.Equal(
            Pictures.Select(p => p.Path).Order(),
            Directory.EnumerateFiles(pictures, "*.png", SearchOption.AllDirectories).Select(f => Path.GetRelativePath(pictures, f)).Order());
        var named = manifest.Descendants().SelectMany(e => e.Attributes().Select(a => a.Value).Append(e.HasElements ? "" : e.Value))
            .Where(v => v.StartsWith(@"Assets\", StringComparison.Ordinal)).Select(v => v[@"Assets\".Length..]).ToHashSet();
        Assert.True(named.Count >= 9, string.Join(", ", named));
        Assert.All(named, n => Assert.True(File.Exists(Path.Combine(pictures, n)), n));
        foreach (var (path, draw) in Pictures)
        {
            using var wanted = draw();
            using var there = SKBitmap.Decode(Path.Combine(pictures, path));
            Assert.Equal((path, wanted.Width, wanted.Height), (path, there.Width, there.Height));
            Assert.Equal(0, there.GetPixel(0, 0).Alpha);
        }
    }
}
