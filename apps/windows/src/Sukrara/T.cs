// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Microsoft.UI.Xaml.Markup;
using Sukrara.App;

namespace Sukrara.Desktop;

/// <summary>A window's text in the person's language: <c>{l:T Key='Settings…'}</c>.</summary>
[MarkupExtensionReturnType(ReturnType = typeof(string))]
public sealed partial class T : MarkupExtension
{
    public string Key { get; set; } = "";

    protected override object ProvideValue() => L10n.T(Key);
}
