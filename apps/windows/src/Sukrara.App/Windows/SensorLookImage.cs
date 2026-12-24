// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>A glucose sensor's drawing (Android's <c>SensorLook.drawable</c>; tools/looks): decorative, the name beside
/// it says which. A sensor the source doesn't name and the person hasn't chosen is <c>Other</c>, never a
/// guess.</summary>
static class SensorLookImage
{
    extension(SensorLook look)
    {
        public Picture? Image => Pictures.Find("SensorLooks", look.RawValue);
    }
}
