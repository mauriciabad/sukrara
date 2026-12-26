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

typedef enum { APP_MSG_OK = 0, APP_MSG_NOT_CONNECTED = 8, APP_MSG_BUSY = 64 } AppMessageResult;
typedef void (*AppMessageInboxReceived)(DictionaryIterator *it, void *context);
AppMessageInboxReceived app_message_register_inbox_received(AppMessageInboxReceived f);
typedef void (*AppMessageOutboxSent)(DictionaryIterator *it, void *context);
typedef void (*AppMessageOutboxFailed)(DictionaryIterator *it, AppMessageResult why, void *context);
AppMessageOutboxSent app_message_register_outbox_sent(AppMessageOutboxSent f);
AppMessageOutboxFailed app_message_register_outbox_failed(AppMessageOutboxFailed f);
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
void vibes_cancel(void);

typedef struct AppTimer AppTimer;
typedef void (*AppTimerCallback)(void *data);
AppTimer *app_timer_register(uint32_t ms, AppTimerCallback f, void *data);
void app_timer_cancel(AppTimer *t);
uint16_t time_ms(time_t *s, uint16_t *ms);

typedef void (*ConnectionHandler)(bool connected);
typedef struct {
  ConnectionHandler pebble_app_connection_handler, pebblekit_connection_handler;
} ConnectionHandlers;
void connection_service_subscribe(ConnectionHandlers h);
void connection_service_unsubscribe(void);
bool connection_service_peek_pebble_app_connection(void);

const char *i18n_get_system_locale(void);
bool clock_is_24h_style(void);
struct tm *watch_localtime(const time_t *t);
#define localtime(t) watch_localtime(t)
void *watch_malloc(size_t n);
void watch_free(void *p);
#define malloc(n) watch_malloc(n)
#define free(p) watch_free(p)

#ifdef WATCH_DRAWS
#include "draws.h"
#endif
