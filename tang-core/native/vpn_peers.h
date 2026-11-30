/* SPDX-License-Identifier: GPL-3.0-only */
#ifndef TANGKEY_VPN_PEERS_H
#define TANGKEY_VPN_PEERS_H
#include <stdint.h>
#include <stddef.h>

#define VPN_MAX_CLIENTS 64

/* Host-order IPv4; no subnet inference for a routed VPN endpoint. */
static inline int vpn_private(uint32_t ip) {
    return (ip >> 24) == 10u || (ip >> 20) == 0xac1u || (ip >> 16) == 0xc0a8u;
}

static inline int vpn_peers_valid(uint32_t local, int prefix,
                                  const uint32_t *peers, size_t count) {
    if (!vpn_private(local) || prefix < 1 || prefix > 32 ||
        !peers || count < 1 || count > VPN_MAX_CLIENTS) return 0;
    for (size_t i = 0; i < count; ++i) {
        if (!vpn_private(peers[i]) || peers[i] == local) return 0;
        for (size_t j = 0; j < i; ++j)
            if (peers[i] == peers[j]) return 0;
    }
    return 1;
}

static inline int vpn_peer_allowed(uint32_t remote, const uint32_t *peers, size_t count) {
    if (!peers || count < 1 || count > VPN_MAX_CLIENTS) return 0;
    for (size_t i = 0; i < count; ++i)
        if (remote == peers[i]) return 1;
    return 0;
}
#endif
