// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Security;
using Microsoft.Win32;
using Sukrara.Alerts;
using Sukrara.Core;
using Windows.Data.Xml.Dom;
using Windows.Foundation.Metadata;
using Windows.UI.Notifications;

namespace Sukrara.App;

/// <summary>Makes Windows know Sukrara as an app that notifies, and hears the clicks, also on a notification of an earlier
/// run. The Windows App SDK does it, by the manifest for the Microsoft Store's version and by itself for the other; it lives in the program with the windows, so this project
/// and its tests run without it.</summary>
interface NotificationActivation
{
    /// <summary><paramref name="invoked"/>: the argument of what was clicked, and what was chosen in the notification's
    /// lists. On any thread.</summary>
    void Register(Action<string, IReadOnlyDictionary<string, string>> invoked);
}

/// <summary>Windows' notifications behind <see cref="NotificationPosting"/>. Created only by <c>AppServices</c> (a launch
/// whose plan allows notifications), never by tests or offline runs.
/// <para>It posts through <c>Windows.UI.Notifications</c> under Sukrara's id and not through the Windows App SDK's
/// <c>AppNotificationManager</c>: only here does Windows say that the person closed a notification (its × has to stop an
/// alarm's sound, and keeps the alert away, #195), that it refused one, and only here can one be scheduled.</para></summary>
sealed class SystemNotificationCenter : NotificationPosting
{
    const string Group = "sukrara";
    static readonly Log log = new("notifications");

    readonly SynchronizationContext ui =
        SynchronizationContext.Current ?? throw new InvalidOperationException("only on the UI thread");
    readonly Action<NotificationResponse> respond;
    readonly AlertText text;
    readonly Dictionary<string, NotificationCategory> categories;
    readonly AlertPictureFiles pictures;
    readonly ToastNotifier notifier;
    /// <summary>What is up of this run: an object nobody holds stops telling what happens to it.</summary>
    readonly Dictionary<string, ToastNotification> shown = [];

    /// <param name="activation">Registers Sukrara.</param>
    /// <param name="paths">Where the values' pictures are kept while they show.</param>
    /// <param name="respond">Gets each answer, on the UI thread.</param>
    /// <param name="text">The words; null = the person's language.</param>
    public SystemNotificationCenter(
        NotificationActivation activation, SukraraPaths paths, Action<NotificationResponse> respond,
        AlertText? text = null)
    {
        this.respond = respond;
        this.text = text ?? AlertText.Preferred();
        categories = Notifier.Categories(this.text).ToDictionary(c => c.Id);
        pictures = new(Path.Combine(paths.Data, "alert-pictures"));
        activation.Register((argument, inputs) =>
        {
            if (NotificationResponse.Of(argument, inputs) is { } answer) Tell(answer);
            else log.Error("an answer nobody asked for");
        });
        // a package's are its own, and it may not name whose
        notifier = InPackage ? ToastNotificationManager.CreateToastNotifier()
            : ToastNotificationManager.CreateToastNotifier(PackageIdentity.AppID);
    }

    static bool InPackage => PackageIdentity.Distribution == Distribution.Store;

    void Tell(NotificationResponse answer) => ui.Post(_ =>
    {
        shown.Remove(answer.Id);
        respond(answer);
    }, null);

    public void Add(NotificationRequest request, Action<NotificationError?> done)
    {
        try
        {
            var content = new XmlDocument();
            var category = categories.GetValueOrDefault(request.Content.Category);
            content.LoadXml(ToastXml.Of(request, category, text, pictures.Save(request.Id, request.Content.Picture)));
            if (request.At is { } at) Schedule(request.Id, content, at);
            else Show(request, category, content, done);
        }
        // whatever Windows has against it, the caller has another way to tell the person
        catch (Exception e)
        {
            log.Error("notification not posted", e);
            done(new NotificationError(e));
            return;
        }
        done(null);
    }

    void Show(
        NotificationRequest request, NotificationCategory? category, XmlDocument content, Action<NotificationError?> done)
    {
        var toast = new ToastNotification(content)
        {
            Tag = request.Id,
            Group = Group,
            SuppressPopup = request.Content.Level == InterruptionLevel.Passive,
            Priority = request.Content.Level == InterruptionLevel.Passive
                ? ToastNotificationPriority.Default : ToastNotificationPriority.High,
        };
        toast.Failed += (_, e) =>
        {
            var error = new NotificationError(e.ErrorCode?.GetType().Name ?? "Windows", e.ErrorCode?.HResult ?? 0);
            ui.Post(_ => { if (Is(toast, request.Id)) done(error); }, null);
        };
        toast.Dismissed += (_, e) =>
        {
            // after some seconds it only moves to the notification center, and Sukrara's own Hide is no answer
            if (e.Reason != ToastDismissalReason.UserCanceled) return;
            ui.Post(_ =>
            {
                // one that a newer took the place of: closing it says nothing about the new one
                if (!Is(toast, request.Id)) return;
                shown.Remove(request.Id);
                if (category?.Dismissal != false)
                    respond(new(request.Id, NotificationResponse.Dismiss, request.Content.UserInfo));
            }, null);
        };
        shown[request.Id] = toast;
        notifier.Show(toast);
    }

    bool Is(ToastNotification toast, string id) => shown.TryGetValue(id, out var now) && ReferenceEquals(now, toast);

    /// <summary>The new one first: ended in between, Sukrara leaves two and not none.</summary>
    void Schedule(string id, XmlDocument content, DateTimeOffset at)
    {
        var old = Scheduled(id);
        notifier.AddToSchedule(new ScheduledToastNotification(content, at) { Tag = id, Group = Group });
        foreach (var s in old) notifier.RemoveFromSchedule(s);
    }

    List<ScheduledToastNotification> Scheduled(string id) =>
        [.. notifier.GetScheduledToastNotifications().Where(s => s.Tag == id && s.Group == Group)];

    public void RemoveScheduled(params IReadOnlyList<string> ids) => Try("a scheduled notification stays", () =>
    {
        foreach (var id in ids)
            foreach (var s in Scheduled(id)) notifier.RemoveFromSchedule(s);
    });

    public void RemoveDelivered(params IReadOnlyList<string> ids)
    {
        foreach (var id in ids)
        {
            // off the screen, then out of the list
            if (shown.Remove(id, out var toast)) Try("a notification stays on screen", () => notifier.Hide(toast));
            Try("a notification stays in the list", () =>
            {
                if (InPackage) ToastNotificationManager.History.Remove(id, Group);
                else ToastNotificationManager.History.Remove(id, Group, PackageIdentity.AppID);
            });
            pictures.Remove(id);
        }
    }

    /// <summary>For what isn't worth an alert's failure: a notification too many.</summary>
    static void Try(string what, Action body)
    {
        try { body(); }
        catch (Exception e) { log.Error(what, e); }
    }

    // MARK: what Windows says

    /// <summary>What it doesn't say counts as let through.</summary>
    public NotificationState State
    {
        get
        {
            bool? Switch(string name) => PersonsSettings(name) is int on ? on != 0 : null;
            var off = Ask(() => notifier.Setting != NotificationSetting.Enabled, otherwise: false);
            var permission = off ? NotificationPermission.Denied : NotificationPermission.Of(
                banners: Switch("ShowBanner") ?? true,
                // the switch *Play a sound when a notification arrives* leaves an empty sound behind
                sound: PersonsSettings("SoundFile") is not "");
            return new(
                permission,
                TimeSensitive.Of(Environment.OSVersion.Version.Build, Switch("AllowUrgentNotifications")),
                DoNotDisturb: Ask(IsQuiet, otherwise: false));
        }
    }

    /// <summary><i>Do not disturb</i>, which Windows tells since build 23504.</summary>
    static bool IsQuiet() =>
        ApiInformation.IsPropertyPresent("Windows.UI.Notifications.ToastNotificationManagerForUser", "NotificationMode")
        && ToastNotificationManager.GetDefault().NotificationMode != ToastNotificationMode.Unrestricted;

    /// <summary>A value of Sukrara's row in Windows' notification settings; null = never touched. Windows documents no other
    /// way to read those switches.</summary>
    static object? PersonsSettings(string name) => Ask<object?>(() =>
    {
        using var row = Registry.CurrentUser.OpenSubKey(
            $@"Software\Microsoft\Windows\CurrentVersion\Notifications\Settings\{PackageIdentity.AppID}");
        return row?.GetValue(name);
    }, otherwise: null);

    static T Ask<T>(Func<T> question, T otherwise)
    {
        try { return question(); }
        catch (Exception e)
        {
            log.Error("Windows doesn't say what it does with notifications", e);
            return otherwise;
        }
    }
}

/// <summary>The files of the values' pictures: Windows reads a notification's picture from the disk. A new name each time,
/// for Windows keeps showing what it once read under a name; the one before goes. They hold a glucose value, so they live
/// with Sukrara's own data and go with their notification.</summary>
sealed class AlertPictureFiles
{
    readonly string folder;
    readonly Dictionary<string, string> files = [];
    int count;

    public AlertPictureFiles(string folder)
    {
        this.folder = folder;
        // what an earlier run left: its notifications are shown again with pictures of this one
        StoreFiles.Attempt("old pictures of alerts stay", () => StoreFiles.Remove(folder));
    }

    /// <summary>Its file; null = none, or it can't be written, and the notification goes without.</summary>
    public string? Save(string id, AlertPicture? picture)
    {
        if (picture?.Png() is not { } png)
        {
            Remove(id);
            return null;
        }
        var file = Path.Combine(folder, $"{Environment.ProcessId}-{++count}.png");
        if (!StoreFiles.Attempt("an alert goes without its picture", () =>
        {
            Directory.CreateDirectory(folder);
            File.WriteAllBytes(file, png);
        })) return null;
        Remove(id);
        files[id] = file;
        return file;
    }

    public void Remove(string id)
    {
        if (files.Remove(id, out var old)) StoreFiles.Attempt("an alert's old picture stays", () => StoreFiles.Remove(old));
    }
}
