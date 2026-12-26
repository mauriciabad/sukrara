#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""The screens of a Pebble app, drawn by each watch's own software in its emulator (no window, no sound, no open port) and compared,
pixel by pixel, with the ones approved: their fingerprints are in pictures.json. It also fails when a scene, a button or a timer
leaves less than 256 bytes of stack on a watch that gives an app 2,016, when a text is cut, and when the app closes.

  apps/pebble/build.sh <app> --screens
  <the pebble tool's python> apps/pebble/test/screens/screens.py <app> <watch>[,<watch>…] <folder> [--record] [--jobs <n>] [scene…]

The pictures go to <folder>/<app>/<watch>/, what the watch said to log.txt there. --record writes the fingerprints instead of
comparing them. The tool's python: ~/.local/share/uv/tools/pebble-tool/bin/python."""
import argparse
import hashlib
import json
import os
import re
import signal
import struct
import subprocess
import sys
import tempfile
import threading
import time
import uuid

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "../../../..")
PEBBLE = os.path.join(HERE, "../..")
PICTURES = os.path.join(HERE, "pictures.json")
sys.path[:0] = [HERE, os.path.join(PEBBLE, "tools")]
import gen  # noqa: E402
from scenes import KINDS, SCENES  # noqa: E402

SMALL = {"aplite", "basalt", "chalk", "diorite", "flint"}  # 2,016 bytes of stack
EVENTS = {"basalt", "diorite", "emery", "flint"}  # a timeline event can cover the face
FREE = 256
# Pebble's emulator of the Time and the Time Round freezes or starts anew now and then (coredevices/qemu#26, their flash). On the
# others, which have never done it, it would be the app's fault
FREEZE = {"basalt", "chalk"}
FROZEN = 4  # so many emulators may do it under one watch's pictures
PAYLOAD, RING, SETUP, KEYS, SAID = 1, 4, 100, 101, 102
NIGHT, SPANISH, TWELVE, WALK, FAR, CLEAR, LARGE = 1, 2, 4, 8, 16, 32, 64


def pebble(*args, **kw):
    # never --vnc, which their guide names for a machine without a screen: every emulator then wants the same port, so only one of
    # those that run side by side starts. tools/qemu-quiet.sh gives it no window, which needs no screen either
    return subprocess.run(["pebble", *args], stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=kw.get("timeout", 150))


def gone(temporary):
    """ends the emulators that began with this temporary folder (tools/qemu-quiet.sh writes them down): one that never answered isn't in
    the tool's own list, and stays"""
    path = os.path.join(temporary, "qemu.pids")
    if os.path.exists(path):
        with open(path) as f:
            for pid in f.read().split():
                if "qemu-pebble" in subprocess.run(["ps", "-p", pid, "-o", "comm="], capture_output=True, text=True).stdout:
                    os.kill(int(pid), signal.SIGKILL)
        os.remove(path)


def own():
    """what one watch runs with: a temporary folder of its own, and there the numbers of its emulators"""
    temporary = tempfile.mkdtemp(prefix="screens-")
    return dict(os.environ, TMPDIR=temporary, QEMU_PIDS=os.path.join(temporary, "qemu.pids"))


class Watch:
    def __init__(self, app, watch, folder):
        # in its own temporary folder: the tool's list of emulators is there, so only this one is ever stopped
        from libpebble2.communication import PebbleConnection
        from libpebble2.communication.transports.websocket import WebsocketTransport
        from libpebble2.protocol.logs import AppLogMessage, AppLogShippingControl
        from libpebble2.services.appmessage import AppMessageService
        from pebble_tool.sdk.emulator import get_emulator_info
        self.watch, self.folder = watch, folder
        self.log = open(os.path.join(folder, "log.txt"), "a")
        self.lines, self.heard, self.silent = [], threading.Condition(), False
        with open(os.path.join(ROOT, "contracts/watchface/payload/pebble.json"), encoding="utf-8") as f:
            self.id = uuid.UUID(next(a["id"] for a in json.load(f)["apps"] if a["app"] == app))
        for _ in range(3):
            r = pebble("install", "--emulator", watch, os.path.join(PEBBLE, "build/%s-screens.pbw" % app))
            self.say("install", r.returncode, (r.stdout + r.stderr).strip()[-600:])
            if r.returncode == 0:
                break
            self.stop()  # another emulator, with other ports: one of those that start side by side may have taken this one's
        info = get_emulator_info(watch)
        if r.returncode or not info:
            raise SystemExit("%s %s: no emulator: %s/log.txt" % (app, watch, folder))
        self.pb = PebbleConnection(WebsocketTransport("ws://localhost:%s/" % info["pypkjs"]["port"]))
        self.pb.connect()
        self.pb.run_async()
        self.pb.register_endpoint(AppLogMessage, self.logged)
        self.pb.send_packet(AppLogShippingControl(enable=True))
        self.messages = AppMessageService(self.pb)
        time.sleep(1.5)

    def say(self, *a):
        print(time.strftime("%H:%M:%S"), *a, file=self.log, flush=True)

    def logged(self, m):
        t = m.message.decode("utf-8", "replace") if isinstance(m.message, bytes) else str(m.message)
        t = t.strip("\0")
        self.say("watch:", t)
        with self.heard:
            self.lines.append(t)
            self.heard.notify_all()

    def send(self, parts):
        from libpebble2.services.appmessage import ByteArray
        for _ in range(3):
            done = threading.Event()
            h = self.messages.register_handler("ack", lambda *a: done.set())
            self.messages.send_message(self.id, {k: ByteArray(v) for k, v in parts.items()})
            ok = done.wait(5)
            self.messages.unregister_handler(h)
            if ok:
                return True
        return False

    def drawn(self, number):
        """waits until this scene has been drawn, after its buttons"""
        ready, want = "scene %d ready" % number, "scene %d drawn" % number

        def there():
            at = next((i for i, l in enumerate(self.lines) if l.startswith(ready)), None)
            return at is not None and any(l.startswith(want) for l in self.lines[at:])
        with self.heard:
            return self.heard.wait_for(there, 10)

    def opens(self):
        """closes the app and opens it again, with nothing kept"""
        from libpebble2.protocol.apps import AppRunState, AppRunStateStart, AppRunStateStop
        self.send({SETUP: struct.pack("<BHiH", CLEAR, 0, 0, 0)})
        self.pb.send_packet(AppRunState(data=AppRunStateStop(uuid=self.id)))
        time.sleep(.5)
        self.pb.send_packet(AppRunState(data=AppRunStateStart(uuid=self.id)))
        time.sleep(.9)

    def still(self):
        """the picture once nothing moves"""
        rows = None
        for _ in range(12):
            time.sleep(.1)
            before, rows = rows, self.picture()
            if rows == before:
                break
        return rows

    def frozen(self):
        """the watch itself answers nothing any more, or didn't for a while: then it has started anew, and the app isn't open. After an app
        that has crashed it answers all the time: that is never taken for this"""
        return self.watch in FREEZE and (self.silent or self.picture(1) is None)  # only there: see FREEZE

    def picture(self, tries=4):
        from libpebble2.services.screenshot import Screenshot
        for _ in range(tries):
            try:
                return [bytes(r) for r in Screenshot(self.pb).grab_image()]
            except Exception as e:  # noqa: BLE001 the tool's own errors, whatever they are: asked again
                self.say("again", repr(e))
                self.silent |= self.watch in FREEZE and type(e).__name__ == "TimeoutError"  # libpebble2's own
                time.sleep(1)
        return None

    def stop(self):
        pebble("kill")
        gone(tempfile.gettempdir())


def save(rows, path, round_):
    from PIL import Image
    w, h = len(rows[0]) // 3, len(rows)
    im = Image.frombytes("RGB", (w, h), b"".join(rows)).convert("RGBA")
    if round_:
        px, r = im.load(), w / 2
        for y in range(h):
            for x in range(w):
                if (x + .5 - r) ** 2 + (y + .5 - r) ** 2 > r * r:
                    px[x, y] = (0, 0, 0, 0)
    im.save(path)


def moments(s, number):
    """what a scene sends, one after another, each with a number of its own; the last one is the scene's"""
    steps = list(getattr(s, "steps", ()))
    all_ = ([(s.before, None)] if s.before else []) + [(s, None)] + [(s, step) for step in steps] + ([(s, None)] if getattr(s, "again", False) else [])
    return [(x, step, number + 1000 * (len(all_) - 1 - i)) for i, (x, step) in enumerate(all_)]


def run(app, watch, folder, only):
    """one watch: {scene: fingerprint}, and what is wrong"""
    os.makedirs(folder, exist_ok=True)
    m = gen.model(gen.from_disk)
    scenes = [s for s in SCENES[app](watch) if (not only or s.name in only) and (not s.event or watch in EVENTS)]
    if os.path.exists(os.path.join(folder, "log.txt")):
        os.remove(os.path.join(folder, "log.txt"))
    prints, wrong, w = {}, [], Watch(app, watch, folder)
    try:
        event = fresh = False
        closed = frozen = 0
        left = list(enumerate(scenes, 1))
        while left:
            number, s = left[0]
            if s.event and not event:
                event = True
                w.say("a timeline event over the face", pebble("emu-set-timeline-quick-view", "on", "--emulator", watch).returncode)
                time.sleep(3)
            steps = getattr(s, "steps", ())
            # the first one of the app too: a watch keeps what the run before has left
            if s.payload["p"] == "app" and (number == 1 or steps or s.payload["ring"] or not s.has_payload) or steps and number > 1:
                fresh = True
            if fresh:
                w.opens()
            fresh = bool(steps) or s.payload["p"] == "app" and bool(s.payload["ring"])  # what a button did stays until the app closes
            fault = rows = None
            for x, step, n in moments(s, number):
                w.say("scene", n, x.name)
                flags = (NIGHT if x.night else 0) | (SPANISH if x.es else 0) | (TWELVE if x.twelve else 0)
                if x.payload["p"] == "app":
                    flags |= WALK | (FAR if x.far or step and step.far else 0) | (LARGE if x.large else 0)
                parts = {SETUP: struct.pack("<BHiH", flags, n, x.now, step.ms if step else 0 if flags & WALK else x.ms)}
                sent = step.then if step else x if x.has_payload else None
                if sent:
                    parts[PAYLOAD] = sent.bytes(gen, m)
                    if getattr(sent, "announce", None):
                        parts[RING] = bytes([sum(1 << KINDS.index(k) for k in sent.announce[0]), sent.announce[1]])
                if step and step.keys:
                    parts[KEYS] = step.keys.encode()
                if step and step.said is not None:
                    parts[SAID] = bytes([step.said])
                    time.sleep(.3)  # a held dose is logged a frame after its last picture, and an answer before that is to nothing
                if not w.send(parts) or not w.drawn(n):
                    fault = "the app has closed or doesn't draw"
                    break
            else:
                if s.payload["p"] == "app":
                    rows = w.still()
                else:
                    time.sleep(.12)  # the screen follows the drawing
                    rows = w.picture()
                fault = "the watch gives no picture" if not rows else "the watch didn't answer for a while" if w.silent else None
            if fault and frozen < FROZEN and w.frozen():
                # the same scene once more, on another one. A fault of the app's own comes again there
                frozen += 1
                w.say("frozen: another emulator")
                before = [l for l in w.lines if not re.match(r"scene (%s) " % "|".join(str(n) for _, _, n in moments(s, number)), l)]
                w.stop()
                w = Watch(app, watch, folder)
                w.lines[:0] = before
                event, fresh = False, s.payload["p"] == "app"
                continue
            left.pop(0)
            if fault:
                wrong.append("%s: %s" % (s.name, fault))
                closed += 1
                if s.payload["p"] != "app" or closed > 3:  # it doesn't come back
                    return prints, wrong
                fresh = True  # an app with buttons is opened anew, and the other scenes are still worth their pictures
                continue
            closed = 0
            prints[s.name] = hashlib.sha256(b"".join(rows)).hexdigest()[:16]
            save(rows, os.path.join(folder, s.name + ".png"), watch in ("chalk", "gabbro"))
        names = {n: s.name for n, s in enumerate(scenes, 1)}
        most, memory = (0, ""), (0, "")
        for l in w.lines:
            q = re.match(r"scene (\d+) (.*)", l)
            if not q or int(q[1]) % 1000 not in names:
                continue
            name = names[int(q[1]) % 1000]
            if q[2].startswith("CUT"):
                wrong.append("%s: %s" % (name, q[2]))
            k = re.search(r"stack (\d+) of (\d+)", q[2])
            if k:
                most = max(most, (int(k[1]), name + (" (its message)" if "message" in q[2] else "")))
            k = re.search(r"buttons (\d+), memory (\d+)", q[2])
            if k:
                most, memory = max(most, (int(k[1]), name + " (its buttons and timers)")), max(memory, (int(k[2]), name))
        w.say("the most of the stack:", *most)
        print("%s %s: %d screens; stack %d at the most (%s); memory %d (%s)%s" % (
            app, watch, len(prints), *most, *memory, "; %d frozen emulators replaced" % frozen if frozen else ""), flush=True)
        if watch in SMALL and 2016 - most[0] < FREE:
            wrong.append("%s: %d bytes of stack, less than %d free" % (most[1], most[0], FREE))
    finally:
        w.stop()
    return prints, sorted(set(wrong))


def again(app, watch, folder, scenes):
    """The pictures of these scenes, once more by themselves: on a busy machine a press of the test's is lost now and then (one scene of
    2,129, another each time), and the picture is of the step before. What has really changed is so the second time as well."""
    os.makedirs(folder, exist_ok=True)
    env = own()
    try:
        subprocess.run([sys.executable, os.path.abspath(__file__), "--one", app, watch, folder, *scenes], env=env, timeout=300 + 20 * len(scenes))
    except subprocess.TimeoutExpired:
        return {}
    finally:
        gone(env["TMPDIR"])
    path = os.path.join(folder, "result.json")
    return json.load(open(path))["prints"] if os.path.exists(path) else {}


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("app", choices=sorted(SCENES))
    p.add_argument("watches")
    p.add_argument("folder")
    p.add_argument("scenes", nargs="*")
    p.add_argument("--record", action="store_true")
    p.add_argument("--jobs", type=int, default=1)
    p.add_argument("--one", action="store_true", help=argparse.SUPPRESS)
    a = p.parse_args()
    os.environ.setdefault("PEBBLE_QEMU_PATH", os.path.join(PEBBLE, "tools/qemu-quiet.sh"))
    os.environ["PYTHONUNBUFFERED"] = "1"
    if a.one:
        prints, wrong = run(a.app, a.watches, a.folder, a.scenes)
        with open(os.path.join(a.folder, "result.json"), "w", encoding="utf-8") as f:
            json.dump({"prints": prints, "wrong": wrong}, f)
        os._exit(0)  # the connection's threads don't end by themselves
    if subprocess.run(["pgrep", "-x", "qemu-pebble"], capture_output=True).returncode == 0:
        sys.exit("screens.py: another Pebble emulator is running: wait until it has ended")
    left, going, results = a.watches.split(","), {}, {}
    limit = 300 + 8 * len(SCENES[a.app](""))  # seconds: an emulator's start, then what a slow machine takes for a scene
    while left or going:
        while left and len(going) < a.jobs:
            w = left.pop(0)
            folder = os.path.abspath(os.path.join(a.folder, a.app, w))
            os.makedirs(folder, exist_ok=True)
            env = own()
            going[w] = (subprocess.Popen([sys.executable, os.path.abspath(__file__), "--one", a.app, w, folder, *a.scenes], env=env), folder, env["TMPDIR"], time.time())
        for w, (process, folder, temporary, began) in list(going.items()):
            if process.poll() is None and time.time() - began < limit:
                continue
            ended = process.poll() is not None
            process.kill()
            gone(temporary)
            path = os.path.join(folder, "result.json")
            results[w] = json.load(open(path)) if os.path.exists(path) else {"prints": {}, "wrong": ["it %s: %s/log.txt" % ("ended by itself" if ended else "didn't finish in %d s" % limit, folder)]}
            del going[w]
        time.sleep(.5)
    known = json.load(open(PICTURES)) if os.path.exists(PICTURES) else {}
    bad = 0
    for w, r in results.items():
        old = known.setdefault(a.app, {}).get(w, {})
        if a.record:
            known[a.app][w] = dict(old, **r["prints"]) if a.scenes else r["prints"]
        else:
            differ = [s for s, f in r["prints"].items() if s in old and old[s] != f]
            if 0 < len(differ) <= 3:
                r["prints"].update(again(a.app, w, os.path.abspath(os.path.join(a.folder, a.app, w + "-again")), differ))
            r["wrong"] += ["%s: %s" % (s, "not the approved picture" if s in old else "new, no approved picture") for s, f in r["prints"].items() if old.get(s) != f]
        for x in r["wrong"]:
            print("FAIL %s %s: %s" % (a.app, w, x))
        bad += len(r["wrong"])
    if a.record:
        known = {x: {w: dict(sorted(known[x][w].items())) for w in sorted(known[x])} for x in sorted(known)}
        with open(PICTURES, "w", encoding="utf-8") as f:
            f.write(json.dumps(known, indent=1) + "\n")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
