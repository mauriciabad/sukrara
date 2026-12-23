// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
/**
 * Closes a <dialog> with the motion its CSS gives the closed state (opacity 0…). Chrome does it alone, with `display`
 * and `overlay` in the transition; Firefox and Safari take a closed dialog off the screen at once, so there it stays
 * open with `data-closing`, which the CSS treats as closed, until the motion ends.
 */
export async function closeDialog(dialog: HTMLDialogElement): Promise<void> {
	if (!dialog.open || dialog.hasAttribute('data-closing')) return;
	if (CSS.supports('overlay', 'auto')) {
		dialog.close();
		return;
	}
	dialog.setAttribute('data-closing', '');
	const motion = dialog.getAnimations({ subtree: true }).map((animation) => animation.finished);
	// Never stuck open: the longest motion is far under a second.
	await Promise.race([Promise.allSettled(motion), new Promise((done) => setTimeout(done, 1000))]);
	dialog.close();
	// Gone in this frame, still with the attribute: its CSS drops the transition, or Safari would keep it, unseen.
	void dialog.offsetWidth;
	dialog.removeAttribute('data-closing');
}
