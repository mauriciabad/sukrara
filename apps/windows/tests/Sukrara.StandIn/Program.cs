// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using Sukrara.Core;

namespace Sukrara.StandIn;

static class Program
{
    static int Main(string[] args)
    {
        // Sukrara running: it ends with the code it is told, or as its test does (its input closes)
        if (args is ["run"])
            return int.TryParse(Console.ReadLine(), CultureInfo.InvariantCulture, out var code) ? code : 0;
        // Sukrara opened again: it takes the stop, as every start does first, and says when it did
        var directory = Environment.GetEnvironmentVariable("SUKRARA_STANDIN_STOPS")!;
        var stop = new StopFiles(directory).TakeStop();
        File.AppendAllText(
            Path.Combine(directory, "opened.txt"), $"{DateTimeOffset.Now:O} {(stop == null ? "" : Coding.Encode(stop))}\n");
        return 0;
    }
}
