// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The value with its arrow and the line under it, drawn: what pb_say.h worked out
#pragma once
#include "pb_kit.h"
#include "pb_say.h"

int partsw(const Part *p, int n, int font);
// the largest type, from [font] down, in which the line has [room]. When it needs more, a mute gives up its time and keeps its bell,
// then the age goes: a value that turns old has nothing else in its line. What is left may take [most], up to a round screen's rim,
// in the thinnest type if it must; only then the line's end goes. What it says first is never cut
int parts_fit(Part *p, int n, int font, int room, int most);
// [own]: marks in their own colours
void parts_at(const Part *p, int n, int x, int y, int at, int font, GColor c, GColor ground, bool own);
// both: gives the type it took
int parts(Part *p, int n, int x, int y, int at, int room, int font, GColor c, GColor ground, bool own);

void trend(int x, int y, int len, const Value *v, GColor c);
// the value with its arrow at its right, centred on x; y is the top of the digits
void valrow(int x, int y, NumFont f, const Value *v, GColor c, GColor ground);
