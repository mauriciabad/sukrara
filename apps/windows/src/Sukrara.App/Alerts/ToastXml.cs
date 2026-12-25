// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using System.Globalization;
using System.Xml;
using System.Xml.Linq;
using Sukrara.Alerts;
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A notification as Windows wants it, and the text an answer brings back. Pure, so the tests read exactly what
/// Windows gets
/// (<see href="https://learn.microsoft.com/uwp/schemas/tiles/toastschema/schema-root">the schema</see>).</summary>
static class ToastXml
{
    /// <summary>The name of the list with <i>Mute</i>'s lengths, whose choice comes with the answer.</summary>
    public const string MuteList = "mute";
    /// <summary>Windows takes five choices at most.</summary>
    const int MostChoices = 5;

    /// <param name="request">What to show.</param>
    /// <param name="category">Its buttons (null = none).</param>
    /// <param name="words">The list's title.</param>
    /// <param name="picture">The picture's file, if there is one.</param>
    public static string Of(
        NotificationRequest request, NotificationCategory? category, AlertText words, string? picture = null)
    {
        var c = request.Content;
        var alarm = c.Level == InterruptionLevel.Alarm;
        var binding = new XElement("binding", new XAttribute("template", "ToastGeneric"),
            new XElement("text", Clean(c.Title)), new XElement("text", Clean(c.Body)));
        if (picture != null)
            // the words say the same value: a screen reader needn't hear it twice
            binding.Add(new XElement("image", new XAttribute("placement", "appLogoOverride"),
                new XAttribute("src", new Uri(picture).AbsoluteUri), new XAttribute("alt", "")));
        var toast = new XElement("toast",
            new XAttribute("launch", NotificationResponse.Argument(request, NotificationResponse.Default)),
            alarm ? new XAttribute("scenario", "alarm")
            : c.Level == InterruptionLevel.TimeSensitive ? new XAttribute("scenario", "urgent") : null,
            new XElement("visual", binding));
        if (Actions(request, category, words) is { HasElements: true } actions) toast.Add(actions);
        toast.Add(Audio(c.Sound, alarm));
        return toast.ToString(SaveOptions.DisableFormatting);
    }

    static XElement Actions(NotificationRequest request, NotificationCategory? category, AlertText words)
    {
        var actions = new XElement("actions");
        if (category == null) return actions;
        var choices = request.Content.MuteChoices;
        if (choices.Count > 0 && category.Actions.Any(a => a.Id == AlertNotificationIDs.MuteAction))
        {
            // the chosen one is always among them, and they read from short to long
            var shown = choices.Take(MostChoices).Order();
            actions.Add(new XElement("input", new XAttribute("id", MuteList), new XAttribute("type", "selection"),
                new XAttribute("title", words.MuteFor), new XAttribute("defaultInput", Whole(choices[0])),
                shown.Select(m => new XElement("selection",
                    new XAttribute("id", Whole(m)), new XAttribute("content", Durations.Text(m))))));
        }
        actions.Add(category.Actions.Select(a => new XElement("action",
            new XAttribute("content", a.Title),
            new XAttribute("activationType", a.Link == null ? "foreground" : "protocol"),
            new XAttribute("arguments", a.Link?.AbsoluteUri ?? NotificationResponse.Argument(request, a.Id)))));
        return actions;
    }

    /// <summary>Silent unless Windows is to sound it. An alarm's own sound goes on until it is answered.</summary>
    static XElement Audio(AlertSound sound, bool alarm) => sound switch
    {
        AlertSound.AlarmSound a => Sounding("ms-winsoundevent:Notification.Looping.Alarm", alarm && a.Again),
        AlertSound.SystemSound when alarm => Sounding("ms-winsoundevent:Notification.Looping.Alarm", true),
        AlertSound.SystemSound => Sounding("ms-winsoundevent:Notification.Default", false),
        AlertSound.NoSound => new XElement("audio", new XAttribute("silent", "true")),
        // Windows can't play it: whoever posts it plays it, or asks for one of Windows'
        _ => throw new ArgumentOutOfRangeException(nameof(sound), sound, "not a sound of Windows'"),
    };

    static XElement Sounding(string name, bool again) =>
        new("audio", new XAttribute("src", name), new XAttribute("loop", again ? "true" : "false"));

    static string Whole(int n) => n.ToString(CultureInfo.InvariantCulture);

    /// <summary>Without the characters XML can't hold: a source's own text (why it stopped) may have any, and one must not
    /// cost the whole notification.</summary>
    static string Clean(string text)
    {
        if (text.All(XmlConvert.IsXmlChar)) return text;
        // whole characters outside the first 65,536 are pairs, which IsXmlChar refuses one by one
        var o = new System.Text.StringBuilder(text.Length);
        for (var i = 0; i < text.Length; i++)
        {
            if (XmlConvert.IsXmlChar(text[i])) o.Append(text[i]);
            else if (i + 1 < text.Length && XmlConvert.IsXmlSurrogatePair(text[i + 1], text[i]))
                o.Append(text, i++, 2);
        }
        return o.ToString();
    }
}

/// <summary>The person's answer to a notification (the Mac's <c>UNNotificationResponse</c>).</summary>
/// <param name="Id">The notification's id.</param>
/// <param name="ActionID">The button (<see cref="AlertNotificationIDs"/>), <see cref="Default"/> or
/// <see cref="Dismiss"/>.</param>
/// <param name="UserInfo">What the notification carried.</param>
/// <param name="Typed">The length chosen for <i>Mute</i>, in minutes.</param>
sealed record NotificationResponse(string Id, string ActionID, ValueMap<string, string> UserInfo, string? Typed = null)
{
    /// <summary>A click on the notification itself.</summary>
    public const string Default = "default";
    /// <summary>Closed with its ×.</summary>
    public const string Dismiss = "dismiss";

    const string IdName = "id", ActionName = "action";

    /// <summary>The text Windows hands back when <paramref name="action"/> of <paramref name="request"/> is
    /// chosen.</summary>
    public static string Argument(NotificationRequest request, string action) => string.Join('&',
        request.Content.UserInfo.OrderBy(p => p.Key, StringComparer.Ordinal)
            .Prepend(new(ActionName, action)).Prepend(new(IdName, request.Id))
            .Select(p => $"{Uri.EscapeDataString(p.Key)}={Uri.EscapeDataString(p.Value)}"));

    /// <summary>The answer in <paramref name="argument"/> with what was chosen in its lists; null when it isn't one of
    /// ours.</summary>
    public static NotificationResponse? Of(string argument, IReadOnlyDictionary<string, string> inputs)
    {
        var info = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (var pair in argument.Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            if (pair.Split('=', 2) is not [var name, var value]) return null;
            info[Uri.UnescapeDataString(name)] = Uri.UnescapeDataString(value);
        }
        if (!info.Remove(IdName, out var id) || !info.Remove(ActionName, out var action)) return null;
        return new(id, action, info.ToValueMap(), inputs.GetValueOrDefault(ToastXml.MuteList));
    }
}
