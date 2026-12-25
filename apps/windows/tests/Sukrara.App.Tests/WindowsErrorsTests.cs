// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text.RegularExpressions;
using Sukrara.Testing;

namespace Sukrara.App.Tests;

public sealed partial class WindowsErrorsTests
{
    /// <summary>.NET turns what Windows answers into the exception of its number: a file held by another program comes as a
    /// <see cref="FileLoadException"/>, a refusal as an <see cref="UnauthorizedAccessException"/>. Whoever expects only
    /// <c>COMException</c> of Windows falls over the others: the first installed Sukrara ended twice so, over the entries of its
    /// taskbar button.</summary>
    [Fact]
    public void NobodyExpectsOnlyOneKindOfWindowsErrors()
    {
        var src = Path.GetFullPath(Path.Combine(Contracts.Root, "../apps/windows/src"));
        var files = Directory.GetFiles(src, "*.cs", SearchOption.AllDirectories);
        Assert.True(files.Length > 200, "the sources are found");
        Assert.Equal([], files.Where(f => Only().IsMatch(File.ReadAllText(f))).Select(f => Path.GetRelativePath(src, f)));
    }

    [GeneratedRegex(@"catch \((COMException|Exception \w+\) when \([^)]*\bCOMException)\b")]
    private static partial Regex Only();
}
