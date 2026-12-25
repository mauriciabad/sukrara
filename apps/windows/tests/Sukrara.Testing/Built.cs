// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
namespace Sukrara.Testing;

/// <summary>What this build made beside the test.</summary>
public static class Built
{
    /// <summary>The program of <paramref name="project"/>: every project's output is beside the test's own
    /// (<c>bin/&lt;project&gt;/debug…</c>).</summary>
    public static string Program(string project)
    {
        var mine = new DirectoryInfo(Path.TrimEndingDirectorySeparator(AppContext.BaseDirectory));
        return Directory.GetDirectories(Path.Combine(mine.Parent!.Parent!.FullName, project), mine.Name + "*")
            .Select(d => Path.Combine(d, project + ".exe")).Where(File.Exists).MaxBy(File.GetLastWriteTimeUtc)
            ?? throw new FileNotFoundException($"{project} isn't built: a line in the test's project file builds it");
    }
}
