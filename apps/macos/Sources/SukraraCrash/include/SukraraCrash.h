// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#ifndef SUKRARA_CRASH_H
#define SUKRARA_CRASH_H

/// From now on a fault of this process (a Swift trap, a bad access, `abort`) first writes what stopped it to `fd`
/// (`CrashRaw` reads it at the next start), then goes on as if nobody had listened: macOS writes its own report and
/// the process ends by the same signal. `about` is kept as it is and written first ("app: 0.23.0 …\n"). Call once,
/// from the main thread.
///
/// In C because a signal handler may only do what can't wait for a lock or allocate: it reads what `install` prepared
/// and calls `write`. No text of the error is written, it may quote a glucose value or a name.
void sukrara_crash_install(int fd, const char *about);

/// An Objective-C exception nobody caught (AppKit's): its class name and where it was thrown, for the `abort` that
/// follows. Its reason stays out.
void sukrara_crash_exception(const char *name, void *const *frames, int count);

#endif
