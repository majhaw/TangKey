/* SPDX-License-Identifier: GPL-3.0-only */
#include "vpn_peers.h"
#include <assert.h>
#include <stdio.h>

int main(void) {
    const uint32_t local = 0x0a080002u;
    const uint32_t peers[] = {0xc0a80114u, 0xac100005u};
    assert(vpn_peers_valid(local, 32, peers, 2));
    assert(vpn_peers_valid(local, 31, peers, 2));
    assert(vpn_peers_valid(local, 24, peers, 2));
    assert(vpn_peer_allowed(peers[0], peers, 2));
    assert(vpn_peer_allowed(peers[1], peers, 2));
    assert(!vpn_peer_allowed(0xc0a80115u, peers, 2));
    assert(!vpn_peer_allowed(local, peers, 2));
    assert(!vpn_peers_valid(local, 0, peers, 2));
    assert(!vpn_peers_valid(local, 33, peers, 2));
    assert(!vpn_peers_valid(local, 32, NULL, 1));
    assert(!vpn_peers_valid(local, 32, peers, 0));
    assert(!vpn_peers_valid(local, 32, peers, 65));
    assert(!vpn_peer_allowed(peers[0], peers, 65));
    const uint32_t same[] = {local};
    const uint32_t dup[] = {peers[0], peers[0]};
    const uint32_t public_ip[] = {0x08080808u};
    const uint32_t loopback[] = {0x7f000001u};
    assert(!vpn_peers_valid(local, 32, same, 1));
    assert(!vpn_peers_valid(local, 32, dup, 2));
    assert(!vpn_peers_valid(local, 32, public_ip, 1));
    assert(!vpn_peers_valid(local, 32, loopback, 1));
    assert(!vpn_peers_valid(public_ip[0], 32, peers, 2));
    uint32_t maximum[VPN_MAX_CLIENTS];
    for (size_t i = 0; i < VPN_MAX_CLIENTS; ++i) maximum[i] = 0xc0a80101u + (uint32_t)i;
    assert(vpn_peers_valid(local, 32, maximum, VPN_MAX_CLIENTS));
    assert(vpn_peer_allowed(maximum[63], maximum, VPN_MAX_CLIENTS));
    puts("VPN native peer policy: 20 assertions passed");
    return 0;
}
