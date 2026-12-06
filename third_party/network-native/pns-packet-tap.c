#include "pns-packet-tap.h"

#include <pthread.h>
#include <string.h>

#define PNS_TAP_CAPACITY 512
#define PNS_TAP_MAX_PACKET 2048
#define PNS_TAP_HEADER_SIZE 4

typedef struct {
    uint16_t length;
    uint8_t direction;
    uint8_t flags;
    uint8_t bytes[PNS_TAP_MAX_PACKET];
} PnsTapSlot;

static PnsTapSlot slots[PNS_TAP_CAPACITY];
static size_t head;
static size_t count;
static uint64_t dropped;
static pthread_mutex_t tap_mutex = PTHREAD_MUTEX_INITIALIZER;

void
pns_packet_tap_reset(void)
{
    pthread_mutex_lock(&tap_mutex);
    memset(slots, 0, sizeof(slots));
    head = 0;
    count = 0;
    dropped = 0;
    pthread_mutex_unlock(&tap_mutex);
}

void
pns_packet_tap_record_pbuf(const struct pbuf *packet, uint8_t direction)
{
    uint8_t scratch[PNS_TAP_MAX_PACKET];
    size_t length;
    size_t copied;
    size_t index;
    PnsTapSlot *slot;

    if (!packet || packet->tot_len == 0)
        return;

    length = packet->tot_len;
    copied = length > PNS_TAP_MAX_PACKET ? PNS_TAP_MAX_PACKET : length;
    if ((size_t)pbuf_copy_partial((struct pbuf *)packet, scratch, (u16_t)copied, 0) != copied) {
        memset(scratch, 0, sizeof(scratch));
        return;
    }

    pthread_mutex_lock(&tap_mutex);
    if (count == PNS_TAP_CAPACITY) {
        memset(&slots[head], 0, sizeof(slots[head]));
        head = (head + 1) % PNS_TAP_CAPACITY;
        count--;
        dropped++;
    }

    index = (head + count) % PNS_TAP_CAPACITY;
    slot = &slots[index];
    slot->length = (uint16_t)copied;
    slot->direction = direction;
    slot->flags = length > PNS_TAP_MAX_PACKET ? 1 : 0;
    memcpy(slot->bytes, scratch, copied);
    count++;
    pthread_mutex_unlock(&tap_mutex);

    memset(scratch, 0, sizeof(scratch));
}

size_t
pns_packet_tap_drain(uint8_t *output, size_t capacity)
{
    size_t written = 0;

    if (!output || capacity < PNS_TAP_HEADER_SIZE)
        return 0;

    pthread_mutex_lock(&tap_mutex);
    while (count > 0) {
        PnsTapSlot *slot = &slots[head];
        size_t record_size = PNS_TAP_HEADER_SIZE + slot->length;
        if (written + record_size > capacity)
            break;

        output[written] = slot->direction;
        output[written + 1] = slot->flags;
        output[written + 2] = (uint8_t)(slot->length >> 8);
        output[written + 3] = (uint8_t)(slot->length & 0xff);
        memcpy(output + written + PNS_TAP_HEADER_SIZE, slot->bytes, slot->length);
        written += record_size;

        memset(slot, 0, sizeof(*slot));
        head = (head + 1) % PNS_TAP_CAPACITY;
        count--;
    }
    pthread_mutex_unlock(&tap_mutex);

    return written;
}

uint64_t
pns_packet_tap_dropped(void)
{
    uint64_t value;
    pthread_mutex_lock(&tap_mutex);
    value = dropped;
    pthread_mutex_unlock(&tap_mutex);
    return value;
}
