# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""TEMPORARY. In the checkout of windows-app, the C# driver starts the logic of $SUKRARA_LOGIC as an installed one, not its stand-in:
the one line that names the program, nothing else of theirs."""
import pathlib
import sys

file = pathlib.Path(sys.argv[1])
text = file.read_text(encoding="utf-8")
theirs = 'LogicCommand.Of(LogicRig.Program, kills ? "--test disk" : "--test")'
ours = (
    'new LogicCommand(Path.Combine(Environment.GetEnvironmentVariable("SUKRARA_LOGIC")!, @"bin\\java.exe"), '
    '@"-jar lib\\logic.jar " + (kills ? "--test disk" : "--test"), Environment.GetEnvironmentVariable("SUKRARA_LOGIC")!)'
)
assert text.count(theirs) == 1, "their driver starts the logic another way now"
file.write_text(text.replace(theirs, ours), encoding="utf-8")
