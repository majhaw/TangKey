/* SPDX-License-Identifier: GPL-3.0-only */
#include "wipe_bytes.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

int main(void) {
    unsigned char data[4098];
    const size_t lengths[] = {0, 1, 66, 133, 4095, 4096};
    for (size_t k = 0; k < sizeof(lengths) / sizeof(lengths[0]); ++k) {
        const size_t n = lengths[k];
        memset(data, 0xa5, sizeof(data));
        tangkey_wipe_bytes(data + 1, n);
        assert(data[0] == 0xa5);
        for (size_t i = 0; i < n; ++i) assert(data[i + 1] == 0);
        for (size_t i = n + 1; i < sizeof(data); ++i) assert(data[i] == 0xa5);
    }
    puts("Native wipe: six sizes and boundary checks passed");
    return 0;
}
