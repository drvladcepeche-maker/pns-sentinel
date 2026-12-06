#ifndef PNS_PACKET_TAP_H
#define PNS_PACKET_TAP_H

#include <stddef.h>
#include <stdint.h>
#include <lwip/pbuf.h>

void pns_packet_tap_reset(void);
void pns_packet_tap_record_pbuf(const struct pbuf *packet, uint8_t direction);
size_t pns_packet_tap_drain(uint8_t *output, size_t capacity);
uint64_t pns_packet_tap_dropped(void);

#endif
