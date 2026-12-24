// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App.Tests;

public class ReadAloudTests
{
    sealed class FakeVoice : Voice
    {
        public List<(string Text, AppLanguage Language)> Said { get; } = [];
        public bool Speaking { get; set; }

        public void Speak(string text, AppLanguage language)
        {
            Said.Add((text, language));
            Speaking = true;
        }

        public void Stop() => Speaking = false;
    }

    sealed class FakeKeys(bool free = true) : ShortcutKeys
    {
        public Action? Pressed { get; private set; }

        public bool Take(Action pressed)
        {
            if (free) Pressed = pressed;
            return free;
        }

        public void Release() => Pressed = null;
    }

    [Fact]
    public void TheVoiceSpeaksTheAppsLanguageAndStopsWhenAskedAgain()
    {
        var voice = new FakeVoice();
        var aloud = new ReadAloud(voice);
        aloud.Toggle("112, steady");
        Assert.Equal([("112, steady", AppLanguage.Current)], voice.Said);
        aloud.Toggle("113");
        Assert.False(voice.Speaking);
        Assert.Single(voice.Said);
        aloud.Toggle("114");
        Assert.Equal("114", voice.Said[^1].Text);
    }

    [Fact]
    public void TheShortcutIsTakenAndLetGo()
    {
        var (keys, pressed) = (new FakeKeys(), 0);
        var shortcut = new GlobalShortcut(keys, () => pressed++);
        shortcut.Set(on: true);
        keys.Pressed!();
        Assert.Equal((true, 1), (shortcut.IsOn, pressed));
        shortcut.Set(on: false);
        Assert.False(shortcut.IsOn);
        Assert.Null(keys.Pressed);
    }

    [Fact]
    public void KeysAnotherAppHasAreNotOn()
    {
        var shortcut = new GlobalShortcut(new FakeKeys(free: false), () => { });
        shortcut.Set(on: true);
        Assert.False(shortcut.IsOn);
    }

    [Fact]
    public void TheShortcutIsOnUntilTheyTurnItOff() => Assert.True(WindowsSettings.ReadAloudShortcut.DefaultValue);
}
