// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * Each app's newest GitHub release, looked up once per build: the download buttons link its APK, dmg or installer straight
 * away and name its version, with no version written anywhere in the site. Each app has its own version and releases
 * (contracts/apps/apps.json, docs/48-release-versioning.md: Android's `v<version>`, the Mac's `mac-v<version>`, Windows'
 * `windows-v<version>`, up to 0.17.1 one `v<version>` release with the APK and the dmg); an app's newest release is the
 * newest one carrying its file, which no other app's release has (lib/releases.ts, tested). .github/workflows/website.yml
 * builds again when a release is published, so the buttons follow every release.
 *
 * SUKRARA_RELEASE=required (the deploy) fails the build when the lookup fails or no release has the app's file, so a
 * published button always downloads the file. Otherwise (a local build, offline) the buttons fall back to the
 * releases page, without a version; SUKRARA_RELEASE=offline skips the lookup (CI's check build, so a pull request
 * never depends on the API). SUKRARA_RELEASE=example takes made-up releases of every app, to see and check the pages as
 * they are once each app is out; never for a deploy.
 *
 * Windows may have no release: until it has one, the site says that it is coming and offers nothing (windowsReleased(),
 * which <OnWindows> asks). With the first release every page says so by itself, with nothing to edit.
 */
import { GITHUB, REPO, RELEASES } from '../site';
import { type App, type AppRelease, type Asset, exampleReleases, type GitHubRelease, releasesOf } from './releases';

export type { App, Asset };

export interface Release extends Partial<AppRelease> {
	/** The release's page on GitHub (its notes); every release's without one. */
	page: string;
	/** The file the button downloads: Android's APK, the Mac's dmg, Windows' x64 installer. */
	file?: Asset;
}

const FALLBACK: Release = { page: RELEASES };
/** What the site can't be published without. */
const REQUIRED: App[] = ['android', 'mac'];
const KIND: Record<App, string> = { android: '.apk', mac: '.dmg', windows: '-x64-Setup.exe' };

let cached: Promise<GitHubRelease[] | undefined> | undefined;

/** The app's newest release (never a draft or a pre-release); `back` = 1: the one before it. */
export async function latestRelease(app: App, back = 0): Promise<Release> {
	const mode = process.env.SUKRARA_RELEASE;
	if (mode === 'offline') return FALLBACK;
	cached ??= mode === 'example' ? Promise.resolve(exampleReleases(GITHUB)) : list();
	const releases = await cached;
	const found = releases && releasesOf(app, releases)[back];
	if (found) return { ...found, file: found.files[0] };
	if (back > 0 || (releases && !REQUIRED.includes(app))) return FALLBACK;
	const error = releases ? `no release has a Sukrara-<version>${KIND[app]}` : 'the list of releases could not be read';
	if (mode === 'required') throw new Error(`[release] ${app}'s newest release is required here: ${error}`);
	console.warn(`[release] ${app}'s newest release couldn't be looked up (${error}); the buttons open ${FALLBACK.page}`);
	return FALLBACK;
}

/** Whether Sukrara for Windows is out: THE answer for every page. */
export async function windowsReleased(): Promise<boolean> {
	return (await latestRelease('windows')).version !== undefined;
}

/** The newest 500 releases, 100 a page: every app's newest is among them, also of one that is released seldom. */
async function list(): Promise<GitHubRelease[] | undefined> {
	const headers: Record<string, string> = { Accept: 'application/vnd.github+json', 'User-Agent': 'sukrara-website' };
	if (process.env.GITHUB_TOKEN) headers.Authorization = `Bearer ${process.env.GITHUB_TOKEN}`;
	try {
		const releases: GitHubRelease[] = [];
		for (let page = 1; page <= 5; page++) {
			const response = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=100&page=${page}`, {
				headers,
				signal: AbortSignal.timeout(10_000),
			});
			if (!response.ok) throw new Error(`GitHub answered ${response.status}`);
			const these = (await response.json()) as GitHubRelease[];
			releases.push(...these);
			if (these.length < 100) break;
		}
		return releases;
	} catch (error) {
		console.warn(`[release] the releases couldn't be listed (${error})`);
		return undefined;
	}
}

/** `22 MB` */
export function megabytes(bytes: number): string {
	return `${Math.round(bytes / 1_000_000)} MB`;
}
