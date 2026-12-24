// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * What Sukrara for Windows reads besides a followed phone. The site never names one that doesn't work yet: when one does,
 * tried in the app, set it to true here and every page says it in both languages (<OnWindows has="…">, <WindowsSources>,
 * the insulin pumps' cards). Whether the app is out at all is lib/release.ts' windowsReleased().
 */
export const WINDOWS_READS = {
	/** A Nightscout site, with its pump. */
	nightscout: false,
	libreLinkUp: false,
	dexcomShare: false,
	/** MiniMed CareLink: a 780G's glucose and pump. */
	careLink: false,
	/** Juggluco on the home network. */
	juggluco: false,
	/** Medtrum EasyView: a TouchCare Nano's pump, beside another source's glucose. */
	easyView: false,
};

export type WindowsSource = keyof typeof WINDOWS_READS;

/** The ones that bring glucose and work, in the pages' order. */
export const windowsGlucoseSources = (['juggluco', 'nightscout', 'libreLinkUp', 'dexcomShare', 'careLink'] as const).filter(
	(source) => WINDOWS_READS[source],
);
