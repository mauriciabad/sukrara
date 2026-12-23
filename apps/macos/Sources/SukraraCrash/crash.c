// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#include "SukraraCrash.h"

#include <dlfcn.h>
#include <mach-o/dyld.h>
#include <mach-o/loader.h>
#include <pthread.h>
#include <signal.h>
#include <stdatomic.h>
#include <stdint.h>
#include <string.h>
#include <sys/ucontext.h>
#include <time.h>
#include <unistd.h>

enum { FRAMES = 60, IMAGES = 2048, OUT = 16 * 1024 };

struct image {
  uintptr_t start, end;
  const uint8_t *uuid;
  const char *path;
};

static struct image images[IMAGES];
static atomic_int image_count;
static atomic_flag writing = ATOMIC_FLAG_INIT;
static int out_fd = -1;
static char about_text[512];
static struct timespec started;
static pthread_t main_thread;
static char exception_name[128];
static uintptr_t exception_frames[FRAMES];
static atomic_int exception_count;
static char out[OUT];
static size_t used;
static uint8_t alt_stack[64 * 1024];

/// dyld calls it for every library loaded now and later: the handler finds a frame's library without asking dyld,
/// which could be waiting on a lock the crashed thread holds.
static void image_added(const struct mach_header *header, intptr_t slide) {
  if (header->magic != MH_MAGIC_64) return;
  const struct mach_header_64 *h = (const struct mach_header_64 *)header;
  struct image found = {.start = (uintptr_t)h};
  const uint8_t *at = (const uint8_t *)(h + 1);
  for (uint32_t i = 0; i < h->ncmds; i++) {
    const struct load_command *c = (const struct load_command *)at;
    if (c->cmd == LC_SEGMENT_64) {
      const struct segment_command_64 *s = (const struct segment_command_64 *)c;
      if (strcmp(s->segname, "__TEXT") == 0) found.end = (uintptr_t)(s->vmaddr + (uintptr_t)slide + s->vmsize);
    } else if (c->cmd == LC_UUID) {
      found.uuid = ((const struct uuid_command *)c)->uuid;
    }
    at += c->cmdsize;
  }
  int n = atomic_load(&image_count);
  if (n >= IMAGES || !found.end) return;
  // safe here, not in the handler: dladdr takes dyld's lock
  Dl_info info;
  if (dladdr(header, &info)) found.path = info.dli_fname;
  images[n] = found;
  atomic_store(&image_count, n + 1);
}

static void put(const char *s) {
  while (*s && used < OUT - 1) out[used++] = *s++;
}

static void put_number(uint64_t v, unsigned base) {
  char digits[24];
  int n = 0;
  do {
    digits[n++] = "0123456789abcdef"[v % base];
    v /= base;
  } while (v);
  while (n > 0 && used < OUT - 1) out[used++] = digits[--n];
}

/// "frame: <library> <uuid> <offset>": enough to name the function later, also after an update.
static void put_frame(uintptr_t address) {
  put("frame: ");
  int count = atomic_load(&image_count);
  for (int i = 0; i < count; i++) {
    const struct image *m = &images[i];
    if (address < m->start || address >= m->end) continue;
    const char *name = m->path ? strrchr(m->path, '/') : NULL;
    put(name ? name + 1 : "?");
    put(" ");
    for (int b = 0; m->uuid && b < 16; b++) {
      if (m->uuid[b] < 16) put("0");
      put_number(m->uuid[b], 16);
    }
    put(" ");
    put_number(address - m->start, 16);
    put("\n");
    return;
  }
  put("? ? 0\n");
}

/// Without arm64e's pointer signature, which system libraries put on their return addresses.
static uintptr_t plain(uintptr_t address) { return address & 0x00007fffffffffffULL; }

/// The crashed thread's frames, from its registers along the frame pointers, never outside its own stack.
static void put_stack(const ucontext_t *context) {
#if defined(__arm64__)
  uintptr_t pc = plain((uintptr_t)__darwin_arm_thread_state64_get_pc(context->uc_mcontext->__ss));
  uintptr_t lr = plain((uintptr_t)__darwin_arm_thread_state64_get_lr(context->uc_mcontext->__ss));
  uintptr_t fp = plain((uintptr_t)__darwin_arm_thread_state64_get_fp(context->uc_mcontext->__ss));
#else
  uintptr_t pc = context->uc_mcontext->__ss.__rip, lr = 0, fp = context->uc_mcontext->__ss.__rbp;
#endif
  uintptr_t top = (uintptr_t)pthread_get_stackaddr_np(pthread_self());
  uintptr_t bottom = top - pthread_get_stacksize_np(pthread_self());
  put_frame(pc);
  for (int n = 1; n < FRAMES && fp >= bottom && fp + 16 <= top && fp % 8 == 0; n++) {
    uintptr_t next = plain(((uintptr_t *)fp)[0]);
    uintptr_t back = plain(((uintptr_t *)fp)[1]);
    // a function that hasn't saved its caller yet: only the link register knows it
    if (n == 1 && lr && lr != back && lr != pc) put_frame(lr - 1);
    if (back < 4096) break;
    put_frame(back - 1);
    if (next <= fp) break;
    fp = next;
  }
}

static void crashed(int number, siginfo_t *info, void *context) {
  if (!atomic_flag_test_and_set(&writing)) {
    struct timespec now;
    clock_gettime(CLOCK_REALTIME, &now);
    put("at: ");
    put_number((uint64_t)now.tv_sec, 10);
    clock_gettime(CLOCK_MONOTONIC, &now);
    put("\nup: ");
    put_number((uint64_t)(now.tv_sec - started.tv_sec), 10);
    put("\n");
    put(about_text);
    put("signal: ");
    put_number((uint64_t)number, 10);
    put("\nthread: ");
    put(pthread_equal(pthread_self(), main_thread) ? "main\n" : "background\n");
    int thrown = number == SIGABRT ? atomic_load(&exception_count) : 0;
    if (thrown > 0) {
      put("exception: ");
      put(exception_name);
      put("\n");
      for (int i = 0; i < thrown; i++) put_frame(exception_frames[i]);
    } else {
      put_stack(context);
    }
    for (size_t done = 0; done < used;) {
      ssize_t n = write(out_fd, out + done, used - done);
      if (n <= 0) break;
      done += (size_t)n;
    }
  } else {
    // another thread is writing its crash: ending now would cut it
    sleep(2);
  }
  // The handler goes, so going back runs the faulty instruction again and the process ends as it would have. By hand:
  // macOS never resets SIGTRAP and SIGILL by itself (SA_RESETHAND, sigaction(2)), and a Swift trap would come back
  // here for ever. A signal that was sent (`abort`, `kill`) has no such instruction: sent again. macOS doesn't say so of
  // a sent SIGSEGV, SIGBUS, SIGILL or SIGFPE: the first is only written down, the second ends the process.
  signal(number, SIG_DFL);
  if (info->si_pid != 0) raise(number);
}

void sukrara_crash_install(int fd, const char *about) {
  if (out_fd >= 0) return;
  out_fd = fd;
  strlcpy(about_text, about, sizeof about_text);
  clock_gettime(CLOCK_MONOTONIC, &started);
  main_thread = pthread_self();
  _dyld_register_func_for_add_image(image_added);
  // the main thread's own stack may be what ran out
  stack_t alt = {.ss_sp = alt_stack, .ss_size = sizeof alt_stack};
  sigaltstack(&alt, NULL);
  struct sigaction action = {.sa_sigaction = crashed, .sa_flags = SA_SIGINFO | SA_ONSTACK};
  sigemptyset(&action.sa_mask);
  const int faults[] = {SIGABRT, SIGBUS, SIGFPE, SIGILL, SIGSEGV, SIGSYS, SIGTRAP};
  for (size_t i = 0; i < sizeof faults / sizeof *faults; i++) sigaction(faults[i], &action, NULL);
}

void sukrara_crash_exception(const char *name, void *const *frames, int count) {
  strlcpy(exception_name, name, sizeof exception_name);
  int n = count < FRAMES ? count : FRAMES;
  for (int i = 0; i < n; i++) exception_frames[i] = plain((uintptr_t)frames[i]);
  atomic_store(&exception_count, n);
}
