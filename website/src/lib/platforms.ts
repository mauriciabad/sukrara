// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Public platforms in display order. Also the contract for About and the store descriptions (#451).
import names from '../../../contracts/apps/pages.json';

export const PLATFORM_NAMES = names;
export type Platform = keyof typeof names;
export const PLATFORMS = Object.keys(names) as Platform[];
