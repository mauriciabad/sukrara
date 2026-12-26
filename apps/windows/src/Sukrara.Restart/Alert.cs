// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using Sukrara.Core;

namespace Sukrara.Restart;

/// <summary>Says that nobody is monitoring: Windows' own dialog, in front of everything and without taking the
/// keyboard.</summary>
static class Alert
{
    const int OpenButton = 100, CloseButton = 2; // 2: also what Esc and the window's × answer

    /// <summary>true = open Sukrara. It goes by itself once <paramref name="isOpened"/> says Sukrara was opened another
    /// way.</summary>
    public static bool Ask(string title, string text, RestartWords words, Func<bool> isOpened)
    {
        long shown = 0, looked = 0;
        // before the dialog is made: Windows gives it the keyboard as it appears
        var before = GetForegroundWindow();
        // Windows calls it with what happens, and about five times a second while the dialog shows
        int Told(nint window, uint what, nint w, nint l, nint data)
        {
            var now = Environment.TickCount64;
            switch (what)
            {
                case Created:
                    shown = looked = now;
                    SetWindowPos(window, TopMost, 0, 0, 0, 0, NoSize | NoMove | NoActivate);
                    break;
                // a key meant for the window the person was in must not answer it unread
                case ButtonClicked when now - shown < Unread:
                    return StaysOpen;
                case Timer:
                    if (before != 0 && GetForegroundWindow() == window) SetForegroundWindow(before);
                    before = 0; // once: from now on the person may go to it
                    if (now - looked < 1000) break;
                    looked = now;
                    if (isOpened()) SendMessageW(window, ClickButton, CloseButton, 0);
                    break;
            }
            return 0;
        }

        TaskDialogCallback told = Told;
        var texts = new List<nint>();
        nint Text(string s)
        {
            texts.Add(Marshal.StringToHGlobalUni(s));
            return texts[^1];
        }
        var size = Marshal.SizeOf<TASKDIALOG_BUTTON>();
        var buttons = Marshal.AllocHGlobal(2 * size);
        try
        {
            Marshal.StructureToPtr(new TASKDIALOG_BUTTON { Id = OpenButton, Text = Text(words.Open) }, buttons, false);
            Marshal.StructureToPtr(
                new TASKDIALOG_BUTTON { Id = CloseButton, Text = Text(words.Close) }, buttons + size, false);
            var config = new TASKDIALOGCONFIG
            {
                Size = (uint)Marshal.SizeOf<TASKDIALOGCONFIG>(),
                Flags = AllowCancellation | CallbackTimer | NoSetForeground | SizeToContent,
                WindowTitle = Text("Sukrara"),
                MainIcon = ErrorIcon,
                MainInstruction = Text(title),
                Content = Text(text),
                ButtonCount = 2,
                Buttons = buttons,
                DefaultButton = OpenButton,
                Callback = Marshal.GetFunctionPointerForDelegate(told),
            };
            Marshal.ThrowExceptionForHR(TaskDialogIndirect(config, out var answer, 0, 0));
            return answer == OpenButton;
        }
        finally
        {
            GC.KeepAlive(told);
            Marshal.FreeHGlobal(buttons);
            texts.ForEach(Marshal.FreeHGlobal);
        }
    }

    // MARK: - comctl32

    const uint AllowCancellation = 0x8, CallbackTimer = 0x800, NoSetForeground = 0x10000, SizeToContent = 0x1000000;
    const uint Created = 0, ButtonClicked = 2, Timer = 4;
    /// <summary>S_FALSE: the click counts for nothing.</summary>
    const int StaysOpen = 1;
    /// <summary>How long (ms) an answer can't be one to what it says.</summary>
    const long Unread = 1000;
    const uint ClickButton = 0x400 + 102;
    const uint NoSize = 1, NoMove = 2, NoActivate = 0x10;
    const nint TopMost = -1, ErrorIcon = 0xfffe;

    [UnmanagedFunctionPointer(CallingConvention.StdCall)]
    delegate int TaskDialogCallback(nint window, uint what, nint w, nint l, nint data);

    [StructLayout(LayoutKind.Sequential, Pack = 1)]
    struct TASKDIALOG_BUTTON
    {
        public int Id;
        public nint Text;
    }

    [StructLayout(LayoutKind.Sequential, Pack = 1)]
    struct TASKDIALOGCONFIG
    {
        public uint Size;
        public nint Parent, Instance;
        public uint Flags, CommonButtons;
        public nint WindowTitle, MainIcon, MainInstruction, Content;
        public uint ButtonCount;
        public nint Buttons;
        public int DefaultButton;
        public uint RadioButtonCount;
        public nint RadioButtons;
        public int DefaultRadioButton;
        public nint VerificationText, ExpandedInformation, ExpandedControlText, CollapsedControlText, FooterIcon, Footer,
            Callback, CallbackData;
        public uint Width;
    }

    [DllImport("comctl32")]
    static extern int TaskDialogIndirect(in TASKDIALOGCONFIG config, out int button, nint radioButton, nint verification);

    [DllImport("user32")]
    static extern nint GetForegroundWindow();

    [DllImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    static extern bool SetForegroundWindow(nint window);

    [DllImport("user32")]
    static extern nint SendMessageW(nint window, uint message, nint w, nint l);

    [DllImport("user32")]
    [return: MarshalAs(UnmanagedType.Bool)]
    static extern bool SetWindowPos(nint window, nint after, int x, int y, int w, int h, uint flags);
}
