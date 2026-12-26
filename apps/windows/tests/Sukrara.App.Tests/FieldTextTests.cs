// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.App.Tests;

/// <summary>A form that draws its fields again never undoes a key the person has pressed.</summary>
public class FieldTextTests
{
    readonly FieldText text = new();

    /// <summary>The dose that vanished: "4,5" was in the field, the form behind it hadn't heard of it yet and drew
    /// everything again because of the carbs.</summary>
    [Fact]
    public void WhatWasTypedIsNeverOverwritten()
    {
        Assert.Null(text.Write(form: "", held: "4,5"));
        text.Typed("4,5");
        Assert.Null(text.Write("4,5", "4,5"));
        // the next key, not heard of yet, over what the form had before it
        Assert.Null(text.Write("4,5", "4,55"));
        // also when the form changed it meanwhile: what is on screen is the person's
        Assert.Null(text.Write("5", "4,55"));
    }

    [Fact]
    public void WhatTheFormChangedItselfIsWritten()
    {
        text.Typed("4,5");
        Assert.Equal("5", text.Write("5", "4,5")); // a step
        Assert.Null(text.Write("5", "5"));
        Assert.Equal("", text.Write("", "5")); // in the log now: it leaves the field, so it isn't logged again
        Assert.Null(text.Write("", ""));
        // what the form refused goes back to what it has
        text.Typed("4,5x");
        Assert.Equal("4,5", text.Write("4,5", "4,5x"));
    }

    /// <summary>The address of the phone before stayed in the field after another was chosen: the page took what it had
    /// written there itself for something typed.</summary>
    [Fact]
    public void WhatTheFormWroteIsntTyped()
    {
        Assert.Equal("192.168.1.23", text.Write("192.168.1.23", ""));
        Assert.False(text.Typed("192.168.1.23"));
        Assert.Equal("192.168.1.77", text.Write("192.168.1.77", "192.168.1.23"));
        Assert.False(text.Typed("192.168.1.77"));
        Assert.True(text.Typed("192.168.1.7"));
        Assert.True(text.Typed("192.168.1.77"));
    }
}
