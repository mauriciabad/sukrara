# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
<#
.SYNOPSIS
Opens a debug build of Sukrara for Windows with made-up data, presses and types what it is told, and pictures the app's own
windows (never the rest of the screen). Offline, with settings of its own that go at the end. docs/QA.md Q39.

.EXAMPLE
tools\windows\ui.ps1 -Out C:\temp\look -Do 'pic home','press Tratamientos','pic treatments'
.EXAMPLE
tools\windows\ui.ps1 -Out C:\temp\look -Open add -Theme dark -Do 'focus Rápida','keys 45{ENTER}','wait 1','tree Sukrara'
.EXAMPLE
tools\windows\ui.ps1 -Out C:\temp\look -Logic C:\temp\build -Servers librelinkup=http://127.0.0.1:8766 -Open settings/source -Do 'pic source'

.PARAMETER Logic
The folder that has a test build's `logic` in it: the app runs over it, without made-up readings (docs/DEVELOPMENT.md "Over the real logic").
-Servers are its made-up servers, on this PC only: relay=ws://…, and with http librelinkup, easyview, carelink, nightscout and dexcom;
juggluco=192.168.1.23=http://127.0.0.1:8769 is a phone of its home network.

.PARAMETER Data
A folder for the app's data that stays, so that the next run goes on with it; else a new one that goes at the end.

.PARAMETER Do
The steps, in order:
  pic <name>     pictures every window of the app: <name>-1.png, <name>-2.png…
  tree [<title>] lists the elements of its windows, as a screen reader finds them, and what the fields hold
  press <name>   presses, selects or opens the element of that name (`LibreLinkUp, *`: whose name begins so)
  focus <name>   puts the keyboard in it
  set <name>=<text>  writes into that field, without the keyboard
  ask <url>      asks a made-up server of this PC (its `/_fake?…` changes what it answers) and prints the answer's first line
  tell <port> <line>  says it to a made-up phone of this PC and prints its answer
  keys <keys>    types on the keyboard (SendKeys' names: {ENTER}, {TAB}, {ESC}, ^v); only while a window of the app is in front
  hold <key> <s> holds a key down (Enter, Tab, Space…), as a hand does: it repeats, and comes up once at the end
  mouse <what> <name>  the mouse on that element: `over`, `click`, `double`, `wheel 3`, `ctrl-wheel -3`, `drag 200,0`; `mouse click` alone clicks beside
                 every window of the app; #1 is the first window that `windows` lists (the glucose on the taskbar). Only where a window of the app is on top
  windows        lists the app's windows: where they are, how big, their titles
  open           starts Sukrara a second time
  wait <s>       waits
#>
param(
    [Parameter(Mandatory)][string]$Out,
    [string[]]$Do = @('pic look'),
    [string]$Open = '',
    [ValidateSet('', 'light', 'dark')][string]$Theme = '',
    [string]$Logic = '', [string[]]$Servers = @(), [string]$Data = '',
    [string]$Exe = (Join-Path $PSScriptRoot '..\..\apps\windows\artifacts\bin\Sukrara\debug_win-x64\Sukrara.exe')
)
$ErrorActionPreference = 'Stop'
$Exe = (Resolve-Path $Exe).Path
New-Item -ItemType Directory -Force $Out | Out-Null
$Out = (Resolve-Path $Out).Path
$own = Join-Path ([IO.Path]::GetTempPath()) ('sukrara-ui-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $own | Out-Null
$env:SUKRARA_DEV = '1'; $env:SUKRARA_DEV_HOME = if ($Data) { $Data } else { Join-Path $own 'home' }
if ($Logic) {
    $env:SUKRARA_FIXTURE = ''; $env:SUKRARA_LOGIC = (Resolve-Path $Logic).Path
    foreach ($s in $Servers) { $n, $at = $s -split '=', 2; Set-Item "env:SUKRARA_DEV_$($n.ToUpperInvariant())" $at }
}
else { $env:SUKRARA_FIXTURE = '1' }
$env:SUKRARA_OPEN = $Open; $env:SUKRARA_THEME = $Theme
Add-Type -AssemblyName System.Drawing, System.Windows.Forms, UIAutomationClient, UIAutomationTypes
Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @'
using System; using System.Collections.Generic; using System.Drawing; using System.Runtime.InteropServices; using System.Text;
public static class SukraraWindows {
    delegate bool Each(IntPtr h, IntPtr l);
    [DllImport("user32")] static extern bool EnumWindows(Each e, IntPtr l);
    [DllImport("user32")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint p);
    [DllImport("user32")] static extern bool IsWindowVisible(IntPtr h);
    [DllImport("user32")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32", CharSet = CharSet.Unicode)] static extern int GetWindowTextW(IntPtr h, StringBuilder s, int n);
    [DllImport("user32")] static extern bool GetWindowRect(IntPtr h, out Box r);
    [DllImport("user32")] static extern bool PrintWindow(IntPtr h, IntPtr dc, uint f);
    [DllImport("user32")] public static extern bool SetProcessDpiAwarenessContext(IntPtr c);
    [StructLayout(LayoutKind.Sequential)] struct Box { public int L, T, R, B; }
    public static List<IntPtr> Of(uint pid) {
        var o = new List<IntPtr>();
        EnumWindows((h, l) => { uint p; GetWindowThreadProcessId(h, out p); if (p == pid && IsWindowVisible(h)) o.Add(h); return true; }, IntPtr.Zero);
        return o;
    }
    [DllImport("user32")] public static extern void mouse_event(uint how, int x, int y, int data, IntPtr more);
    [DllImport("user32")] public static extern bool SetCursorPos(int x, int y);
    [DllImport("user32")] static extern IntPtr WindowFromPoint(System.Drawing.Point at);
    [DllImport("user32")] static extern IntPtr GetAncestor(IntPtr h, uint what);
    public static bool OnTop(int x, int y, uint pid) { uint p; GetWindowThreadProcessId(GetAncestor(WindowFromPoint(new System.Drawing.Point(x, y)), 2), out p); return p == pid; }
    public static string Where(IntPtr h) {
        Box r; GetWindowRect(h, out r); var title = new StringBuilder(200); GetWindowTextW(h, title, 200);
        return r.L + "," + r.T + "  " + (r.R - r.L) + " x " + (r.B - r.T) + "  " + title;
    }
    [DllImport("user32")] public static extern void keybd_event(byte key, byte scan, uint how, IntPtr more);
    public static bool InFront(uint pid) { uint p; GetWindowThreadProcessId(GetForegroundWindow(), out p); return p == pid; }
    public static string Picture(IntPtr h, string file) {
        Box r; GetWindowRect(h, out r); int w = r.R - r.L, t = r.B - r.T; if (w < 8 || t < 8) return null;
        var title = new StringBuilder(200); GetWindowTextW(h, title, 200);
        using (var b = new Bitmap(w, t)) {
            using (var g = Graphics.FromImage(b)) { var dc = g.GetHdc(); PrintWindow(h, dc, 2); g.ReleaseHdc(dc); }
            b.Save(file);
        }
        return System.IO.Path.GetFileName(file) + "  " + w + " x " + t + "  " + title;
    }
}
'@
[void][SukraraWindows]::SetProcessDpiAwarenessContext([IntPtr](-4))
$Automation = [System.Windows.Automation.AutomationElement]
$below = [System.Windows.Automation.TreeScope]::Descendants
$said = Join-Path $own 'said.txt'
$app = Start-Process $Exe -PassThru -RedirectStandardError $said

function Get-Windows { [SukraraWindows]::Of($app.Id) | ForEach-Object { $Automation::FromHandle($_) } }
function Find-Element([string]$name) {
    # "LibreLinkUp, *": the name begins so
    $named = if ($name.EndsWith('*')) { [System.Windows.Automation.Condition]::TrueCondition }
        else { New-Object System.Windows.Automation.PropertyCondition($Automation::NameProperty, $name) }
    foreach ($w in Get-Windows) {
        $hit = $w.FindAll($below, $named) | Where-Object {
            $_.Current.ControlType.ProgrammaticName -ne 'ControlType.Text' -and $_.Current.Name -like ($name -replace '[\[\]?]', '`$0')
        } | Select-Object -First 1
        if ($hit) { return $hit }
    }
    throw "nothing is called '$name'"
}
function Invoke-Element($element) {
    $p = $null
    if ($element.TryGetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern, [ref]$p)) { $p.Invoke() }
    elseif ($element.TryGetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern, [ref]$p)) { $p.Select() }
    elseif ($element.TryGetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern, [ref]$p)) { $p.Toggle() }
    elseif ($element.TryGetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern, [ref]$p)) { $p.Expand() }
    else { throw "'$($element.Current.Name)' can't be pressed" }
}

try {
    # the glucose on the taskbar is the first window there is; a busy PC takes its time
    for ($i = 0; $i -lt 100 -and !$app.HasExited -and [SukraraWindows]::Of($app.Id).Count -eq 0; $i++) { Start-Sleep -Milliseconds 200 }
    Start-Sleep 3
    foreach ($step in $Do) {
        if ($app.HasExited) { throw "Sukrara ended by itself: exit $($app.ExitCode)" }
        $what, $with = $step -split ' ', 2
        switch ($what) {
            'pic' { $n = 0; foreach ($h in [SukraraWindows]::Of($app.Id)) { $n++; [SukraraWindows]::Picture($h, (Join-Path $Out "$with-$n.png")) } }
            'tree' {
                foreach ($w in Get-Windows) {
                    if ($with -and $w.Current.Name -notlike "*$with*") { continue }
                    "== $($w.Current.Name)"
                    foreach ($e in $w.FindAll($below, [System.Windows.Automation.Condition]::TrueCondition)) {
                        $c = $e.Current
                        $v = $null
                        $holds = if ($e.TryGetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern, [ref]$v) -and $v.Current.Value) { " = '$($v.Current.Value)'" }
                        if ($c.Name) { "  $($c.ControlType.ProgrammaticName -replace 'ControlType\.', '') '$($c.Name)'$holds$(if (!$c.IsEnabled) { ' (greyed)' })$(if ($c.HelpText) { " - $($c.HelpText)" })" }
                    }
                }
            }
            'press' { Invoke-Element (Find-Element $with); Start-Sleep -Milliseconds 900 }
            'focus' { (Find-Element $with).SetFocus(); Start-Sleep -Milliseconds 300 }
            'set' {
                $field, $text = $with -split '=', 2
                $p = $null
                if (!(Find-Element $field).TryGetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern, [ref]$p)) { throw "'$field' takes no text" }
                $p.SetValue($text); Start-Sleep -Milliseconds 300
            }
            'ask' {
                if (([Uri]$with).Host -ne '127.0.0.1') { throw 'only a server of this PC is asked' }
                "$with -> " + ((Invoke-WebRequest -UseBasicParsing -TimeoutSec 10 $with).Content -split "`n")[0]
            }
            'tell' {
                # the made-up phone (apps/windows/logic MadeUpPhone.kt) behind a port of this PC: "tell 7501 allow"
                $port, $line = $with -split ' ', 2
                $c = [Net.Sockets.TcpClient]::new('127.0.0.1', [int]$port); $io = $c.GetStream()
                $b = [Text.Encoding]::UTF8.GetBytes("$line`n"); $io.Write($b, 0, $b.Length)
                "the phone, ${line}: " + [IO.StreamReader]::new($io).ReadLine(); $c.Dispose()
            }
            'keys' {
                # never into another program
                if (![SukraraWindows]::InFront($app.Id)) { throw 'no window of Sukrara is in front: nothing was typed' }
                [System.Windows.Forms.SendKeys]::SendWait($with); Start-Sleep -Milliseconds 400
            }
            'hold' {
                $key, $long = $with -split ' ', 2
                $code = [byte][System.Windows.Forms.Keys]$key
                try {
                    # Windows' own pace: half a second, then some thirty a second
                    for ($i = 0; $i -lt [int](([double]$long - 0.5) * 30); $i++) {
                        if (![SukraraWindows]::InFront($app.Id)) { throw 'no window of Sukrara is in front: no key is held' }
                        [SukraraWindows]::keybd_event($code, 0, 0, [IntPtr]::Zero)
                        Start-Sleep -Milliseconds $(if ($i) { 33 } else { 500 })
                    }
                }
                finally { [SukraraWindows]::keybd_event($code, 0, 2, [IntPtr]::Zero) }
                Start-Sleep -Milliseconds 400
            }
            'windows' { $all = [SukraraWindows]::Of($app.Id); if (!$all.Count) { 'no window' }; foreach ($h in $all) { [SukraraWindows]::Where($h) } }
            'mouse' {
                $does, $on = $with -split ' ', 2
                $by = $null
                if ($does -in 'wheel', 'ctrl-wheel', 'drag') { $by, $on = $on -split ' ', 2 }
                if ($on) {
                    # #1: the first of the app's windows, as `windows` lists them
                    $box = $(if ($on -match '^#(\d+)$') { @(Get-Windows)[[int]$Matches[1] - 1] } else { Find-Element $on }).Current.BoundingRectangle
                    $x = [int]($box.X + $box.Width / 2); $y = [int]($box.Y + $box.Height / 2)
                    if (![SukraraWindows]::OnTop($x, $y, $app.Id)) { throw "'$on' is under another program's window: the mouse isn't used" }
                }
                else { $x = 4; $y = 4 }
                [void][SukraraWindows]::SetCursorPos($x, $y); Start-Sleep -Milliseconds 250
                $left = { [SukraraWindows]::mouse_event(2, 0, 0, 0, [IntPtr]::Zero); Start-Sleep -Milliseconds 40; [SukraraWindows]::mouse_event(4, 0, 0, 0, [IntPtr]::Zero) }
                switch ($does) {
                    'over' { [SukraraWindows]::mouse_event(1, 1, 1, 0, [IntPtr]::Zero); Start-Sleep -Milliseconds 1500 }
                    'click' { & $left }
                    'double' { & $left; Start-Sleep -Milliseconds 80; & $left }
                    'wheel' { [SukraraWindows]::mouse_event(0x800, 0, 0, 120 * [int]$by, [IntPtr]::Zero) }
                    'ctrl-wheel' {
                        [SukraraWindows]::keybd_event(17, 0, 0, [IntPtr]::Zero)
                        try { [SukraraWindows]::mouse_event(0x800, 0, 0, 120 * [int]$by, [IntPtr]::Zero); Start-Sleep -Milliseconds 100 }
                        finally { [SukraraWindows]::keybd_event(17, 0, 2, [IntPtr]::Zero) }
                    }
                    'drag' {
                        $dx, $dy = $by -split ','
                        [SukraraWindows]::mouse_event(2, 0, 0, 0, [IntPtr]::Zero)
                        # moves of a mouse, not jumps of the pointer: a control that waits for a drag sees no other
                        $all = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
                        try {
                            for ($i = 1; $i -le 20; $i++) {
                                $to = ($x + [int]$dx * $i / 20), ($y + [int]$dy * $i / 20)
                                [SukraraWindows]::mouse_event(0x8001, [int]($to[0] * 65535 / ($all.Width - 1)), [int]($to[1] * 65535 / ($all.Height - 1)), 0, [IntPtr]::Zero)
                                Start-Sleep -Milliseconds 25
                            }
                        }
                        finally { [SukraraWindows]::mouse_event(4, 0, 0, 0, [IntPtr]::Zero) }
                    }
                    default { throw "no such step of the mouse: $does" }
                }
                Start-Sleep -Milliseconds 700
            }
            'open' { Start-Process $Exe -Wait; Start-Sleep 2 }
            'wait' { Start-Sleep ([double]$with) }
            default { throw "no such step: $step" }
        }
    }
}
finally {
    if (!$app.HasExited) { Stop-Process -Id $app.Id; $app.WaitForExit(5000) | Out-Null }
    # with SUKRARA_DEV_ALERTS=1 it leaves Windows the notice for a Sukrara that stopped, which would ring in this house 22 min from now
    if ($env:SUKRARA_DEV_ALERTS -eq '1') {
        [void][Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime]
        $toasts = [Windows.UI.Notifications.ToastNotificationManager]
        $notifier = $toasts::CreateToastNotifier('app.mauri.sukrara')
        @($notifier.GetScheduledToastNotifications()) | ForEach-Object { $notifier.RemoveFromSchedule($_) }
        $toasts::History.Clear('app.mauri.sukrara')
    }
    $lines = @(Get-Content $said -Encoding UTF8 | Where-Object { $_ -notmatch 'app: launched' })
    if ($lines) { '--- Sukrara said:'; $lines | Select-Object -Last 60 }
    Remove-Item -Recurse -Force $own -ErrorAction SilentlyContinue
}
