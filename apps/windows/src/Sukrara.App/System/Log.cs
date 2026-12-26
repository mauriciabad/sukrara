// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Text;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A small text log the person can attach to a bug report: <c>sukrara.log</c> in
/// <see cref="SukraraPaths.Logs"/>, at most <see cref="SukraraPaths.LogFileCount"/> files of
/// <see cref="SukraraPaths.LogLimitBytes"/> (the full one becomes <c>sukrara.1.log</c>), and the widgets' program its own beside
/// it (<c>widget.log</c>). Event names only, no glucose values
/// or keys. On Windows it also takes what every part of the app logs (<see cref="Core.Log"/>; the Mac has the system's log
/// for that). Written from any thread; a line the disk refuses is counted, never an error for who logs.</summary>
sealed class RotatingFileLog(string directory, int limit = SukraraPaths.LogLimitBytes, string name = "sukrara")
{
    readonly Lock gate = new();
    /// <summary>Lines the disk refused since the last one it took.</summary>
    int lost;

    public string Current => Path.Combine(directory, $"{name}.log");
    public string Previous => Path.Combine(directory, $"{name}.1.log");

    /// <summary>The installed app's: from now on everything logged goes there.</summary>
    public static RotatingFileLog Installed(SukraraPaths paths, string name = "sukrara")
    {
        var log = new RotatingFileLog(paths.Logs, name: name);
        Core.Log.Sink = log.Write;
        return log;
    }

    /// <summary>A line of the app's own log, one of something that shouldn't happen marked with a "!".</summary>
    void Write(Core.Log.Entry entry) => Write($"{entry.Category}{(entry.Trouble ? "!" : "")}: {entry.Text}");

    public void Write(string line, DateTimeOffset? at = null)
    {
        lock (gate)
        {
            var time = Time(at ?? DateTimeOffset.Now);
            var text = $"{time} {line}\n";
            if (lost > 0) text = $"{time} log: {lost} lines lost\n{text}";
            var data = Encoding.UTF8.GetBytes(text);
            try
            {
                Directory.CreateDirectory(directory);
                if (new FileInfo(Current) is { Exists: true } now && now.Length + data.Length > limit)
                    File.Move(Current, Previous, overwrite: true);
                using var file = new FileStream(Current, FileMode.Append, FileAccess.Write, FileShare.ReadWrite | FileShare.Delete);
                file.Write(data);
                lost = 0;
            }
            catch (Exception e) when (StoreFiles.IsRefusal(e))
            {
                lost++;
            }
        }
    }

    static string Time(DateTimeOffset t) =>
        t.UtcDateTime.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'", System.Globalization.CultureInfo.InvariantCulture);
}
