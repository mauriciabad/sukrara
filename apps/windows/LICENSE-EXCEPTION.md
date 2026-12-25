<!-- Sukrara — https://github.com/mauriciabad/sukrara -->
<!-- Copyright (C) 2026 Maurici Abad -->
<!-- SPDX-License-Identifier: GPL-3.0-or-later -->

# Additional permission for Sukrara for Windows

Sukrara is free software under the GNU General Public License, version 3 or later ([LICENSE](../../LICENSE)). For the Windows app, everything
under `apps/windows` and what it is built with from this repository, its licensor adds this permission:

> Additional permission under GNU GPL version 3 section 7
>
> If you modify this Program, or any covered work, by linking or combining it with the Windows App SDK, WinUI included (or a modified version of
> that library), containing parts covered by the terms of the Microsoft Software License Terms for the Windows App SDK, the licensors of this
> Program grant you additional permission to convey the resulting work.

Why: the Windows App SDK draws Sukrara's windows, ships with the app, and isn't free software. The words are the GNU project's own model
([GPL FAQ](https://www.gnu.org/licenses/gpl-faq.html#GPLIncompatibleLibs), kept by [SPDX](https://spdx.org/licenses/GPL-3.0-linking-exception.html)
as `GPL-3.0-linking-exception`). It covers only the work of Sukrara's own licensor: other people's work in the app stays under its own licence, which
`THIRD-PARTY-NOTICES.txt`, installed with the app, names.
