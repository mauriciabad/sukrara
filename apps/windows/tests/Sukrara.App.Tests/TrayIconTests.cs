// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;

namespace Sukrara.App.Tests;

/// <summary>What Windows tells the tray icon's window (never shown, and no icon is put).</summary>
public class TrayIconTests
{
    [DllImport("user32.dll")]
    static extern nint SendMessageW(nint window, uint message, nint w, nint l);

    /// <summary>A sign-out or a shutdown: Windows ends the app. An installer (Restart Manager) waits for the app to end
    /// by itself, once it has saved. Called off: nothing.</summary>
    [Theory]
    [InlineData(1, 0, "saved")]
    [InlineData(1, unchecked((int)0x80000000), "saved")]
    [InlineData(1, 1, "saved closes")]
    [InlineData(0, 1, "")]
    [InlineData(0, 0, "")]
    public void TheEndOfTheSessionIsSavedAndAnInstallersEndsTheApp(int ends, int why, string expected)
    {
        using var tray = new TrayIcon();
        var done = new List<string>();
        tray.SessionEnds += () => done.Add("saved");
        tray.InstallerCloses += () => done.Add("closes");
        tray.CloseAsked += () => done.Add("quits");
        Assert.Equal(0, SendMessageW(tray.Handle, 0x0016, ends, why));
        Assert.Equal(expected, string.Join(' ', done));
    }

    /// <summary>The mouse on the taskbar's glucose: Windows has the newest sentence for it, whole, whatever is in
    /// it.</summary>
    [Fact]
    public void TheWordsOverTheGlucoseAreTheNewestOnes()
    {
        using var glucose = new GlanceWindow();
        using var words = new HoverText(glucose.Handle, _ => null);
        Assert.Equal("", words.Text);
        foreach (var said in new[] { "112 mg/dL, steady", "3,9 mmol/L ↘ · Ana & Pau · " + new string('x', 200) })
        {
            words.Set(said, onDark: true);
            Assert.Equal(said, words.Text);
        }
    }
}
