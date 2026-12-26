#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""take-app.py: the desk's app, copied while nobody compiles (desk/lock), into pictures/<commit>/app/Sukrara.app. Only if the desk's last build was
ios-wave's, passed, and the desk still stands clean at that commit."""
import fcntl, os, subprocess, sys
H=os.path.expanduser("~/sukrara-backups/ios-foundation"); W="~/Projects/sukrara/.claude/worktrees/ios-desk"
with open(H+"/desk/lock","a") as lock:
    fcntl.flock(lock, fcntl.LOCK_EX)
    c=open(H+"/desk/ios-wave/commit").read().strip(); r=open(H+"/desk/ios-wave/result.txt").read()
    git=lambda *a: subprocess.run(["git","-C",W,*a],capture_output=True,text=True,check=True).stdout.strip()
    app=H+"/desk/DerivedData/Build/Products/Debug-iphonesimulator/Sukrara.app"
    if not r.startswith("PASS"): sys.exit("the last build didn't pass: "+r[:200])
    if git("rev-parse","HEAD")!=c or git("status","--porcelain","--untracked-files=no"): sys.exit("the desk isn't clean at %s (it is at %s)"%(c[:9],git("rev-parse","--short=9","HEAD")))
    newest=max((os.path.getmtime(H+"/desk/"+d+"/commit"),d) for d in os.listdir(H+"/desk") if os.path.exists(H+"/desk/"+d+"/commit"))[1]
    if newest!="ios-wave": sys.exit("the desk last built %s, not ios-wave"%newest)
    to=H+"/pictures/%s/app"%c[:9]; subprocess.run(["rm","-rf",to]); os.makedirs(to)
    subprocess.run(["cp","-cR",app,to+"/"],check=True)
    print(c[:9], to+"/Sukrara.app")
