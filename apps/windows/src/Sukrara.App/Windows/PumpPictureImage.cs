// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
using Sukrara.Core;

namespace Sukrara.App;

/// <summary>An insulin pump's drawing (Android's <c>PumpPicture.drawable</c>; tools/looks): <c>PumpLooks</c>, or the
/// infusion sets' for one worn on the skin.</summary>
static class PumpPictureImage
{
    extension(PumpPicture picture)
    {
        public Picture? Image => Pictures.Find(picture.FromSet ? "SetLooks" : "PumpLooks", picture.RawValue);
    }
}
