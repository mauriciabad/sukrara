// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Runtime.InteropServices;
using System.Text;
using Sukrara.Core;
using Windows.UI.StartScreen;

namespace Sukrara.App;

/// <summary>What a right click on Sukrara's taskbar button, or on Sukrara in the Start menu, offers besides its window (the
/// Mac's Dock menu): each starts Sukrara with a link, which the one that runs opens
/// (<see cref="SingleInstance"/>).</summary>
static class TaskbarList
{
    static readonly Log log = new("windows");

    /// <summary>The entries, in the Mac's order: what each says, and the link it opens.</summary>
    internal static ValueList<(string Title, string Link)> Entries =>
    [
        (L10n.T("Add treatment"), SukraraIDs.Link.NewTreatment),
        (L10n.T("Treatments"), SukraraIDs.Link.Treatments),
        (L10n.T("Glucose report"), SukraraIDs.Link.Report),
        (L10n.T("Settings"), SukraraIDs.Link.Settings),
    ];

    /// <summary>Whether Windows has them, told once for each version, language and place: on some PCs something holds the files of
    /// these lists, for every program, and each try leaves a piece of one behind.</summary>
    /// <param name="told">The file that remembers it.</param>
    public static bool SetOnce(string program, string told) => SetOnce(
        program, told, PackageIdentity.Distribution == Distribution.Store ? SetInPackage : () => Set(program));

    /// <summary>The Microsoft Store's version: Windows starts it only as a package, never by its program's path.</summary>
    static bool SetInPackage()
    {
        try
        {
            // off the UI thread, which mustn't be what Windows' answer waits for
            Task.Run(async () =>
            {
                var list = await JumpList.LoadCurrentAsync();
                list.Items.Clear();
                foreach (var (title, link) in Entries)
                {
                    var entry = JumpListItem.CreateWithArguments(link, title);
                    entry.Logo = new("ms-appx:///Assets/Square44x44Logo.png");
                    list.Items.Add(entry);
                }
                await list.SaveAsync();
            }).GetAwaiter().GetResult();
            return true;
        }
        catch (Exception e)
        {
            log.Error("the taskbar button's list wasn't set", e);
            return false;
        }
    }

    internal static bool SetOnce(string program, string told, Func<bool> set)
    {
        var what = Encoding.UTF8.GetBytes(string.Join(
            "\n", [$"{typeof(TaskbarList).Assembly.GetName().Version}", program, .. Entries.Select(e => e.Title)]));
        if (StoreFiles.ReadIfPossible(told) is { } was && was.AsSpan().SequenceEqual(what)) return true;
        if (!set()) return false;
        StoreFiles.Attempt("the taskbar button's list will be set again", () => StoreFiles.Write(what, told));
        return true;
    }

    /// <summary>Takes them away, for good: Sukrara is being removed.</summary>
    public static void Remove(string told, string app = SukraraIDs.AppID)
    {
        StoreFiles.Remove(told);
        var list = (ICustomDestinationList)new DestinationList();
        try { list.DeleteList(app); }
        finally { Marshal.FinalReleaseComObject(list); }
    }

    /// <summary>What remembers it, in the person's folder.</summary>
    public static string Told(SukraraPaths paths) => Path.Combine(paths.Data, "taskbar-entries.txt");

    /// <summary>Tells Windows. Without the list everything is still in the window and the icon's menu, so an error is only
    /// logged.</summary>
    /// <param name="program">What an entry starts.</param>
    /// <param name="app">Whose button.</param>
    /// <returns>False = it isn't there: Windows holds its file for a moment right after an install.</returns>
    public static bool Set(string program, string app = SukraraIDs.AppID)
    {
        ICustomDestinationList? list = null;
        try
        {
            list = (ICustomDestinationList)new DestinationList();
            list.SetAppID(app);
            var kinds = typeof(IObjectArray).GUID;
            list.BeginList(out _, kinds, out _);
            var tasks = (IObjectCollection)new ObjectCollection();
            foreach (var (title, link) in Entries) tasks.AddObject(Entry(program, title, link));
            list.AddUserTasks((IObjectArray)tasks);
            list.CommitList();
            return true;
        }
        // any kind: .NET makes an error of files, of memory or of arguments of what Windows answers. Never the app's end
        catch (Exception e)
        {
            log.Error("the taskbar button's list wasn't set", e);
            return false;
        }
        // one that failed keeps the file for itself until it is let go, and no later try would get it
        finally { if (list != null) Marshal.FinalReleaseComObject(list); }
    }

    static IShellLinkW Entry(string program, string title, string link)
    {
        var entry = (IShellLinkW)new ShellLink();
        entry.SetPath(program);
        entry.SetArguments(link);
        entry.SetIconLocation(program, 0);
        // a task without a title isn't shown
        var name = new PROPVARIANT { Kind = 31, Text = Marshal.StringToCoTaskMemUni(title) };
        try
        {
            var values = (IPropertyStore)entry;
            values.SetValue(TitleKey, name);
            values.Commit();
        }
        finally { Marshal.FreeCoTaskMem(name.Text); }
        return entry;
    }

    /// <summary>PKEY_Title.</summary>
    static readonly PROPERTYKEY TitleKey = new() { Group = new("F29F85E0-4FF9-1068-AB91-08002B27B3D9"), Id = 2 };

    [StructLayout(LayoutKind.Sequential, Pack = 4)]
    struct PROPERTYKEY { public Guid Group; public uint Id; }

    /// <summary>Only as a text (VT_LPWSTR, 31).</summary>
    [StructLayout(LayoutKind.Sequential)]
    struct PROPVARIANT { public ushort Kind; readonly ushort a, b, c; public nint Text; readonly nint rest; }

    [ComImport, Guid("77f10cf0-3db5-4966-b520-b7c54fd35ed6")] class DestinationList;
    [ComImport, Guid("2d3468c1-36a7-43b6-ac24-d3f02fd9607a")] class ObjectCollection;
    [ComImport, Guid("00021401-0000-0000-C000-000000000046")] class ShellLink;

    [ComImport, Guid("6332debf-87b5-4670-90c0-5e57b408a49e"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface ICustomDestinationList
    {
        void SetAppID([MarshalAs(UnmanagedType.LPWStr)] string id);
        void BeginList(out uint most, in Guid kind, [MarshalAs(UnmanagedType.IUnknown)] out object removed);
        void AppendCategory([MarshalAs(UnmanagedType.LPWStr)] string category, IObjectArray entries);
        void AppendKnownCategory(int category);
        void AddUserTasks(IObjectArray tasks);
        void CommitList();
        void GetRemovedDestinations(in Guid kind, [MarshalAs(UnmanagedType.IUnknown)] out object removed);
        void DeleteList([MarshalAs(UnmanagedType.LPWStr)] string id);
    }

    [ComImport, Guid("92CA9DCD-5622-4bba-A805-5E9F541BD8C9"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IObjectArray
    {
        void GetCount(out uint count);
        void GetAt(uint index, in Guid kind, [MarshalAs(UnmanagedType.IUnknown)] out object entry);
    }

    [ComImport, Guid("5632b1a4-e38a-400a-928a-d4cd63230295"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IObjectCollection
    {
        void GetCount(out uint count);
        void GetAt(uint index, in Guid kind, [MarshalAs(UnmanagedType.IUnknown)] out object entry);
        void AddObject([MarshalAs(UnmanagedType.IUnknown)] object entry);
    }

    /// <summary>Its methods in Windows' order; only the three used have their parameters.</summary>
    [ComImport, Guid("000214F9-0000-0000-C000-000000000046"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IShellLinkW
    {
        void GetPath();
        void GetIDList();
        void SetIDList();
        void GetDescription();
        void SetDescription();
        void GetWorkingDirectory();
        void SetWorkingDirectory();
        void GetArguments();
        void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string arguments);
        void GetHotkey();
        void SetHotkey();
        void GetShowCmd();
        void SetShowCmd();
        void GetIconLocation();
        void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string file, int index);
        void SetRelativePath();
        void Resolve();
        void SetPath([MarshalAs(UnmanagedType.LPWStr)] string file);
    }

    [ComImport, Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IPropertyStore
    {
        void GetCount(out uint count);
        void GetAt(uint index, out PROPERTYKEY key);
        void GetValue(in PROPERTYKEY key, out PROPVARIANT value);
        void SetValue(in PROPERTYKEY key, in PROPVARIANT value);
        void Commit();
    }
}
