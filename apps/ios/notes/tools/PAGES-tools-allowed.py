# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# allowed.py: what iOS on the 17e has for Sukrara's notifications: 1 = refused, 2 = allowed
import plistlib,os
v=plistlib.load(open(os.path.expanduser("~/Library/Developer/CoreSimulator/Devices/30A74534-B9FE-4FBB-87C7-B94BBAB37916/data/Library/BulletinBoard/VersionedSectionInfo.plist"),"rb"))
def walk(o):
    if isinstance(o,dict):
        for k,x in o.items():
            if k.startswith("app.mauri"): print(k,[y["authorizationStatus"] for y in plistlib.loads(x)["$objects"] if isinstance(y,dict) and "authorizationStatus" in y])
            else: walk(x)
walk(v)
