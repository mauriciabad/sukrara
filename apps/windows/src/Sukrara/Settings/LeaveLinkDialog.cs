// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>Leaving a link, over the window that asked (LeaveLink.swift's sheet): what the wearer learns and the way back, then
/// only the questions whose answers differ, the safe ones preselected, <i>Stop following</i> and <i>Cancel</i>.</summary>
static class LeaveLinkDialog
{
    /// <summary>Asks what there is to ask in this window now, if anything.</summary>
    /// <param name="root">Any element of the window.</param>
    public static void ShowNext(LeaveLinkModel leave, LeaveOrigin origin, UIElement root)
    {
        if (root.XamlRoot is null || leave.Next(origin) is not { } ask) return;
        MainActor.Start(() => ask is LeaveAsk.Keep keep ? QuestionDialog.Ask(keep.Question, root) : Ask(leave, root));
    }

    static async Task Ask(LeaveLinkModel leave, UIElement root)
    {
        var words = new StackPanel { Spacing = 8 };
        foreach (var line in leave.LeaveText) words.Children.Add(Kit.Text("KitTitle", line));
        var form = new SettingsFormView();
        var problem = Kit.Text("KitWrong", L10n.T("It didn't work: this PC still follows them. Try again."));
        AutomationProperties.SetLiveSetting(problem, AutomationLiveSetting.Assertive);
        var dialog = new ContentDialog { XamlRoot = root.XamlRoot, Title = leave.LeaveTitle };
        // ending a follow takes a click: Enter doesn't
        var buttons = new DialogButtons(L10n.T("Stop following"), () => MainActor.Start(async () =>
        {
            if (await leave.Confirm()) dialog.Hide();
        }), () => dialog.Hide(), destructive: true);
        void Write()
        {
            form.Show(leave.Form);
            problem.Show(leave.Failed);
            buttons.Greyed = Greyed.During(leave.Leaving);
        }
        dialog.Content = new StackPanel { Width = 440, Spacing = 16, Children = { words, form, problem, buttons } };
        // on its way there is nothing to cancel any more
        dialog.Closing += (_, e) => e.Cancel = leave.Leaving;
        leave.Changed += Write;
        Write();
        try
        {
            await dialog.ShowInTurn(leave.LeaveTitle);
        }
        finally
        {
            leave.Changed -= Write;
            leave.Cancel();
        }
    }
}
