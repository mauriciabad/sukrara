// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Stands in for Pebble's own <pebble.h> on a computer: the few calls the link, the storage and the words make (shared/pb_link.c,
// pb_store.c, pb_say.c), with a storage that can be full, a clock and a language the test sets. test/link.c and test/say.c have them.
#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

extern int32_t watch_clock;
#define time(t) watch_clock

typedef enum { TUPLE_BYTE_ARRAY = 0, TUPLE_CSTRING, TUPLE_UINT, TUPLE_INT } TupleType;
typedef struct {
  uint32_t key;
  TupleType type;
  uint16_t length;
  union {
    uint8_t data[1];
  } value[];
} Tuple;
typedef struct DictionaryIterator DictionaryIterator;
Tuple *dict_find(const DictionaryIterator *it, uint32_t key);
int dict_write_data(DictionaryIterator *it, uint32_t key, const uint8_t *data, uint16_t size);
// as the SDK counts it: a byte, then 7 and its own length for each
#define dict_calc_buffer_size(n, ...) dict_size(n, (const uint32_t[]){__VA_ARGS__})
uint32_t dict_size(int n, const uint32_t *lengths);

typedef enum { APP_MSG_OK = 0, APP_MSG_BUSY = 64 } AppMessageResult;
typedef void (*AppMessageInboxReceived)(DictionaryIterator *it, void *context);
AppMessageInboxReceived app_message_register_inbox_received(AppMessageInboxReceived f);
AppMessageResult app_message_open(uint32_t inbox, uint32_t outbox);
AppMessageResult app_message_outbox_begin(DictionaryIterator **it);
AppMessageResult app_message_outbox_send(void);
void app_message_deregister_callbacks(void);

#define PERSIST_DATA_MAX_LENGTH 256
bool persist_exists(uint32_t key);
int32_t persist_read_int(uint32_t key);
int persist_write_int(uint32_t key, int32_t v);
int persist_read_data(uint32_t key, void *b, size_t n);
int persist_write_data(uint32_t key, const void *b, size_t n);
int persist_delete(uint32_t key);

typedef struct {
  const uint32_t *durations;
  uint32_t num_segments;
} VibePattern;
void vibes_enqueue_custom_pattern(VibePattern p);
bool quiet_time_is_active(void);
const char *i18n_get_system_locale(void);
