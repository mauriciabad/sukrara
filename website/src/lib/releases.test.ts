// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Which release is an app's (releases.ts), and that the Windows installers are named as the release tool names them.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { test } from 'node:test';
import { compare, exampleReleases, type GitHubRelease, releasesOf } from './releases.ts';

const release = (tag: string, files: string[], more: Partial<GitHubRelease> = {}): GitHubRelease => ({
	tag_name: tag,
	html_url: `https://example.test/${tag}`,
	published_at: '2026-12-01T10:00:00Z',
	draft: false,
	prerelease: false,
	assets: files.map((name) => ({ name, size: 1, browser_download_url: `https://example.test/${name}`, digest: 'sha256:ab' })),
	...more,
});
const windows = (v: string) => [`Sukrara-${v}-x64-Setup.exe`, `Sukrara-${v}-x64.nupkg`, `Sukrara-${v}-arm64-Setup.exe`, 'SHA256SUMS.txt'];

test('each app finds its own releases, the newest version first', () => {
	const all = [
		release('v0.27.0', ['Sukrara-0.27.0.apk']),
		release('mac-v0.23.0', ['Sukrara-0.23.0.dmg']),
		release('windows-v0.1.9', windows('0.1.9')),
		release('windows-v0.1.10', windows('0.1.10')),
		release('v0.17.1', ['Sukrara-0.17.1.apk', 'Sukrara-0.17.1.dmg']),
	];
	assert.deepEqual(releasesOf('android', all).map((r) => r.tag), ['v0.27.0', 'v0.17.1']);
	assert.deepEqual(releasesOf('mac', all).map((r) => r.version), ['0.23.0', '0.17.1']);
	const [newest, before] = releasesOf('windows', all);
	assert.equal(newest.tag, 'windows-v0.1.10');
	assert.deepEqual(newest.files.map((f) => f.name), ['Sukrara-0.1.10-x64-Setup.exe', 'Sukrara-0.1.10-arm64-Setup.exe']);
	assert.equal(newest.files[0].sha256, 'ab');
	assert.equal(before.version, '0.1.9');
});

test('Windows is out only with an installer in a published release', () => {
	assert.deepEqual(releasesOf('windows', []), []);
	assert.deepEqual(releasesOf('windows', [release('windows-v0.1.0', ['Sukrara-0.1.0-x64.nupkg'])]), []);
	assert.deepEqual(releasesOf('windows', [release('windows-v0.1.0', windows('0.1.0'), { draft: true })]), []);
	assert.deepEqual(releasesOf('windows', [release('windows-v0.1.0', windows('0.1.0'), { prerelease: true })]), []);
});

test('the installers are named as the release tool names them', () => {
	const tool = fs.readFileSync(new URL('../../../tools/release/windows-release.py', import.meta.url), 'utf8');
	assert.ok(tool.includes('name = "Sukrara-%s-%s%s" % (version, arch, ".nupkg" if kind == "nupkg" else "-Setup.exe")'));
	assert.ok(tool.includes('ARCHS = {"x64":') && tool.includes('"arm64":'));
});

test('the example has every app, and a Windows version before', () => {
	const example = exampleReleases('https://example.test');
	for (const app of ['android', 'mac', 'windows'] as const) assert.ok(releasesOf(app, example).length > 0, app);
	assert.equal(releasesOf('windows', example).length, 2);
});

test('versions compare by number', () => {
	assert.ok(compare('0.17.10', '0.17.9') > 0);
	assert.equal(compare('1.0.0', '1.0.0'), 0);
});
