# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""What the process's tests printed, from their JUnit XML."""
import glob, sys
import xml.etree.ElementTree as ET

for f in glob.glob(sys.argv[1] + "/**/*Process*Test.xml", recursive=True):
    for o in ET.parse(f).getroot().iter("system-out"):
        print(o.text or "")
