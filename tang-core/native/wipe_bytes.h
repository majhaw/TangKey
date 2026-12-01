/* SPDX-License-Identifier: GPL-3.0-only */
#ifndef TANGKEY_WIPE_BYTES_H
#define TANGKEY_WIPE_BYTES_H
#include <stddef.h>

/* Memory hygiene only, not a cryptographic primitive. Volatile-qualified
 * stores cannot be discarded as dead ordinary stores. Compatible with API29;
 * do not assume erasure of compiler spills, copies, registers or kernel data. */
static inline void tangkey_wipe_bytes(void *memory, size_t size) {
    volatile unsigned char *p = (volatile unsigned char *)memory;
    while (size != 0) {
        *p++ = 0;
        --size;
    }
}
#endif
