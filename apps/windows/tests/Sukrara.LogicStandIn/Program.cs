// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
using Sukrara.LogicStandIn;

// in Update.exe's place: it only writes down what it was started with (UpdaterPlaceTests)
if (Environment.GetEnvironmentVariable("SUKRARA_SAID_TO") is { } said)
{
    File.WriteAllLines(said + ".tmp", args);
    File.Move(said + ".tmp", said);
    return 0;
}
var pipe = new Pipe();
switch (args)
{
    case ["--test"]: return new RulesLogic(pipe, onDisk: false).Run();
    case ["--test", "disk"]: return new RulesLogic(pipe, onDisk: true).Run();
    // a script in a file, or the one for a person who looks at the app with it (SUKRARA_LOGIC)
    case [var script]:
        return new ScriptedLogic(pipe, File.ReadAllText(script), CountStart(script + ".starts")).Run();
    default: return new ScriptedLogic(pipe, ScriptedLogic.ToLookAt).Run();
}

// a line a start with the process's id, for the script and for the test, which may be reading it right now
static int CountStart(string path)
{
    using var file = new FileStream(path, FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.ReadWrite);
    var starts = new StreamReader(file).ReadToEnd().Count(c => c == '\n') + 1;
    file.Write(System.Text.Encoding.UTF8.GetBytes($"{Environment.ProcessId}\n"));
    return starts;
}
#else
return 1;
#endif
