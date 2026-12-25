// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * Which of GitHub's releases is an app's, and which files of it the site offers: pure, so it is tested (npm test).
 * lib/release.ts asks GitHub and gives the pages their answer.
 */
export interface Asset {
	url: string;
	/** Bytes. */
	size: number;
	name: string;
	/** The SHA-256 GitHub recorded when the file was uploaded (hex), if it did. */
	sha256?: string;
}

export interface GitHubRelease {
	tag_name: string;
	html_url: string;
	published_at: string;
	draft: boolean;
	prerelease: boolean;
	immutable?: boolean;
	assets: { name: string; size: number; browser_download_url: string; digest?: string | null }[];
}

/** The apps with a file the site offers. */
export type App = 'android' | 'mac' | 'windows';

/**
 * An app's files, by name (the version inside): the one its button downloads first. Windows has an installer per kind of
 * processor, named by tools/release/windows-release.py; a Windows release is one that has the first.
 */
const FILES: Record<App, [RegExp, ...RegExp[]]> = {
	android: [/^Sukrara-(\d+\.\d+\.\d+)\.apk$/],
	mac: [/^Sukrara-(\d+\.\d+\.\d+)\.dmg$/],
	windows: [/^Sukrara-(\d+\.\d+\.\d+)-x64-Setup\.exe$/, /^Sukrara-(\d+\.\d+\.\d+)-arm64-Setup\.exe$/],
};

export interface AppRelease {
	version: string;
	/** `v0.14.5`, `mac-v0.17.2`, `windows-v0.1.0` */
	tag: string;
	date: Date;
	/** The release's page on GitHub (its notes). */
	page: string;
	/** An immutable release: its files can't change, and `gh release verify-asset` checks one against it. */
	immutable: boolean;
	/** The app's files, the button's first. */
	files: [Asset, ...Asset[]];
}

/** An app's releases, newest version first, never a draft or a pre-release. */
export function releasesOf(app: App, releases: GitHubRelease[]): AppRelease[] {
	const [first, ...others] = FILES[app];
	return releases
		.filter((r) => !r.draft && !r.prerelease)
		.flatMap((r) => {
			const main = r.assets.find((a) => first.test(a.name));
			if (!main) return [];
			const version = first.exec(main.name)![1];
			const more = others.flatMap((name) => r.assets.filter((a) => name.exec(a.name)?.[1] === version));
			return [
				{
					version,
					tag: r.tag_name,
					date: new Date(r.published_at),
					page: r.html_url,
					immutable: r.immutable === true,
					files: [asset(main), ...more.map(asset)] as [Asset, ...Asset[]],
				},
			];
		})
		.sort((x, y) => compare(y.version, x.version));
}

function asset(a: GitHubRelease['assets'][number]): Asset {
	const sha256 = a.digest?.startsWith('sha256:') ? a.digest.slice(7) : undefined;
	return { url: a.browser_download_url, size: a.size, name: a.name, sha256 };
}

/** `0.17.10` > `0.17.9`. */
export function compare(a: string, b: string): number {
	const x = a.split('.').map(Number);
	const y = b.split('.').map(Number);
	for (let i = 0; i < 3; i++) if (x[i] !== y[i]) return x[i] - y[i];
	return 0;
}

/**
 * Made-up releases of every app (SUKRARA_RELEASE=example): the pages as they are once each app is out, to look at and
 * check before a first release. Nothing in them can be downloaded.
 */
export function exampleReleases(repo: string): GitHubRelease[] {
	const release = (tag: string, date: string, files: string[]): GitHubRelease => ({
		tag_name: tag,
		html_url: `${repo}/releases/tag/${tag}`,
		published_at: date,
		draft: false,
		prerelease: false,
		immutable: true,
		assets: files.map((name, i) => ({
			name,
			size: 90_000_000 + i,
			browser_download_url: `${repo}/releases/download/${tag}/${name}`,
			digest: `sha256:${String(i).repeat(64)}`,
		})),
	});
	const windows = (v: string) => [`Sukrara-${v}-x64-Setup.exe`, `Sukrara-${v}-arm64-Setup.exe`, `Sukrara-${v}-x64.nupkg`];
	return [
		release('v0.0.2', '2026-01-02T12:00:00Z', ['Sukrara-0.0.2.apk']),
		release('mac-v0.0.2', '2026-01-02T12:00:00Z', ['Sukrara-0.0.2.dmg']),
		release('windows-v0.0.2', '2026-01-02T12:00:00Z', windows('0.0.2')),
		release('windows-v0.0.1', '2026-01-01T12:00:00Z', windows('0.0.1')),
	];
}
