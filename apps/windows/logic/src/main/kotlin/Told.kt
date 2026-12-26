// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.SourceKind

/**
 * With what the person said of who [whom] is: the one whose history is here ([same]), somebody else, or null = nobody was asked. [reads]:
 * their source is the one that is read, so their history opens next; else it counts whenever that is chosen, and nothing changes here.
 */
fun HistoryIndex.told(
    whom: Whom,
    same: Boolean?,
    reads: Boolean,
): HistoryIndex {
    if (!reads && same == true) return copy(all = all.map { it.copy(people = if (it.id == now) it.people + whom.key else it.people - whom.key) })
    // somebody else, whatever was said before: what is here is nobody's from now on, and never whom that brings
    val parted = if (same == false) with(current.copy(people = current.people - whom.key)) else this
    // nor is what was said of a pump beside the person before about them: they get an id of their own once they are read
    if (!reads) return if (same == false) parted.copy(shown = parted.shown - whom.key) else parted
    // nobody asked now: what was said as the source was chosen still waits for whom it reads
    return parted.changed().let { if (same == null) it else it.copy(said = SaidOf(whom.kind.id, same, of = whom.key)) }
}

/** Whom the history that is here was read of through [kind]: the first of [likely] that it was, else who came last; null = nobody. */
fun HistoryIndex.readThrough(
    kind: SourceKind,
    vararg likely: String,
): String? {
    val all = Whom(kind, "").key
    // before the first start there is no history yet
    val here = this.all.firstOrNull { it.id == now }?.people.orEmpty().filter { it.startsWith(all) }.map { it.removePrefix(all) }
    return likely.firstOrNull { it in here } ?: here.lastOrNull()
}
