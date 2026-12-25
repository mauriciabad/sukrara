// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.Web.WebView2.Core;
using Sukrara.App;
using Sukrara.Core;
using Windows.Graphics;
using Rect = Sukrara.Graph.Rect;

namespace Sukrara.Desktop;

/// <summary>THE window a service's own sign-in page shows in (<see cref="SignInBrowsing"/>; MiniMed's, docs/67 "Medtronic's own
/// page"): Windows' WebView2. The person's browser can't do it, for the page ends at an address of another maker's app, which only
/// the program that shows the page sees for sure.
/// <para>Sukrara reads nothing of the page: it runs no script in it, takes no message from it and looks at no field; it sees only
/// the addresses the page goes to, and stops the one it is to end at. The page has a folder of its own, private and empty, which is
/// deleted when the window closes: no cookie, no password and no history stays, and no other program's are there.</para></summary>
sealed class SignInWindow : SignInBrowsing
{
    const int Wide = 520, High = 760;
    const string Folders = "Sukrara-sign-in-";

    static readonly Log log = new("sign-in");

    public async Task<SignInEnd> Open(SignInPage page, string service, CancellationToken left)
    {
        // what a crash left
        foreach (var old in Directory.EnumerateDirectories(Path.GetTempPath(), Folders + "*")) Delete(old);
        var folder = Directory.CreateTempSubdirectory(Folders).FullName;
        CoreWebView2Environment browser;
        try
        {
            browser = await CoreWebView2Environment.CreateWithOptionsAsync("", folder, new CoreWebView2EnvironmentOptions());
        }
        // whatever is wrong with it (it isn't installed, an update is under way), there is no page to show
        catch (Exception e)
        {
            log.Error("WebView2 didn't start", e);
            Delete(folder);
            return new SignInEnd.Missing();
        }
        // its files are in use until its own process has ended
        browser.BrowserProcessExited += (_, _) => Delete(folder);
        if (left.IsCancellationRequested) return new SignInEnd.Closed();
        var window = new Page(page, service);
        using var leaving = left.Register(window.Close);
        return await window.Run(browser);
    }

    static void Delete(string folder)
    {
        try { if (Directory.Exists(folder)) Directory.Delete(folder, recursive: true); }
        // still in use: the next one that opens takes it away
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { log.Error($"a page's folder stays ({e.GetType().Name})"); }
    }

    sealed partial class Page : Window
    {
        readonly SignInPage page;
        readonly TaskCompletionSource<SignInEnd> over = new();
        readonly WebView2 view = new();
        readonly TextBlock host = Kit.Text("KitDetail");
        readonly ProgressRing ring = new() { Width = 32, Height = 32 };

        public Page(SignInPage page, string service)
        {
            this.page = page;
            Title = service;
            SystemBackdrop = new MicaBackdrop();
            var bar = Kit.Line(Kit.Glyph("\uE72E", 12), host);
            bar.Spacing = 8;
            bar.Padding = new Thickness(16, 0, 0, 0);
            bar.VerticalAlignment = VerticalAlignment.Center;
            // whose page this is, where a browser says it: a password is typed on it
            AutomationProperties.SetLiveSetting(host, AutomationLiveSetting.Polite);
            host.VerticalAlignment = VerticalAlignment.Center;
            AutomationProperties.SetName(view, service);
            var top = new Grid { Height = 32, Children = { bar } };
            var root = new Grid
            {
                RowDefinitions = { new() { Height = GridLength.Auto }, new() { Height = new GridLength(1, GridUnitType.Star) } },
                Children = { top, view, ring },
            };
            Grid.SetRow(view, 1);
            Grid.SetRow(ring, 1);
            Content = root;
            ExtendsContentIntoTitleBar = true;
            SetTitleBar(top);
            Captions.Follow(this, root);
            if (AppWindow.Presenter is OverlappedPresenter frame) (frame.IsMinimizable, frame.IsMaximizable) = (false, true);
            var scale = Native.GetDpiForWindow(WinRT.Interop.WindowNative.GetWindowHandle(this)) / 96.0;
            var area = DisplayArea.Primary.WorkArea;
            var place = WindowPlace.First(new Rect(area.X, area.Y, area.Width, area.Height), scale, Wide, High);
            AppWindow.MoveAndResize(new RectInt32(place.X, place.Y, place.Width, place.Height));
            // its ×, Alt+F4
            Closed += (_, _) =>
            {
                over.TrySetResult(new SignInEnd.Closed());
                view.Close();
            };
        }

        /// <summary>Shows the page; done when it ends or is closed, and then nothing of it runs any more.</summary>
        public async Task<SignInEnd> Run(CoreWebView2Environment browser)
        {
            Activate();
            try
            {
                var options = browser.CreateCoreWebView2ControllerOptions();
                options.IsInPrivateModeEnabled = true;
                await view.EnsureCoreWebView2Async(browser, options);
                if (!over.Task.IsCompleted) Show(view.CoreWebView2);
            }
            catch (Exception e)
            {
                log.Error("the sign-in page didn't show", e);
                over.TrySetResult(new SignInEnd.Missing());
            }
            var end = await over.Task;
            // a window that is closed already says so to nobody
            if (end is not SignInEnd.Closed) Close();
            return end;
        }

        void Show(CoreWebView2 web)
        {
            var may = web.Settings;
            (may.AreDevToolsEnabled, may.AreHostObjectsAllowed, may.IsWebMessageEnabled) = (false, false, false);
            (may.IsPasswordAutosaveEnabled, may.IsGeneralAutofillEnabled, may.IsStatusBarEnabled) = (false, false, false);
            web.NavigationStarting += (_, e) =>
            {
                // only an encrypted page, and the address it ends at
                if (Ends(e.Uri) || !Allowed(e.Uri)) e.Cancel = true;
            };
            web.LaunchingExternalUriScheme += (_, e) =>
            {
                // no other program is opened from here
                e.Cancel = true;
                Ends(e.Uri);
            };
            web.SourceChanged += (_, _) => host.Text = Uri.TryCreate(web.Source, UriKind.Absolute, out var at) ? at.Host : "";
            web.NavigationCompleted += (_, _) =>
            {
                if (ring.Visibility == Visibility.Collapsed) return;
                ring.Show(false);
                // what is typed next goes to the page
                view.Focus(FocusState.Programmatic);
            };
            web.NewWindowRequested += (_, e) =>
            {
                // its help and its terms: in the person's browser
                e.Handled = true;
                if (e.IsUserInitiated && Uri.TryCreate(e.Uri, UriKind.Absolute, out var link) && link.Scheme == Uri.UriSchemeHttps)
                    ToWindows.Open(link.AbsoluteUri, view);
            };
            web.PermissionRequested += (_, e) => e.State = CoreWebView2PermissionState.Deny;
            web.DownloadStarting += (_, e) => e.Cancel = true;
            web.WindowCloseRequested += (_, _) => over.TrySetResult(new SignInEnd.Closed());
            web.ProcessFailed += (_, e) =>
            {
                if (e.ProcessFailedKind == CoreWebView2ProcessFailedKind.BrowserProcessExited)
                    over.TrySetResult(new SignInEnd.Missing());
            };
            web.Navigate(page.Url);
        }

        static bool Allowed(string address) =>
            address.StartsWith("https://", StringComparison.OrdinalIgnoreCase) || address == "about:blank"
#if DEBUG
            // the made-up person's page: nothing is asked of the network
            || address.StartsWith("data:", StringComparison.Ordinal)
            // a made-up server's, which a dev run asks (DevOnline)
            || (Uri.TryCreate(address, UriKind.Absolute, out var at) && at.IsLoopback && at.Scheme == Uri.UriSchemeHttp)
#endif
            ;

        /// <summary>Whether <paramref name="address"/> is the one the page is to end at; then it is over.</summary>
        bool Ends(string address)
        {
            if (!address.StartsWith(page.Redirect, StringComparison.OrdinalIgnoreCase)) return false;
            over.TrySetResult(new SignInEnd.At(address));
            return true;
        }
    }
}
