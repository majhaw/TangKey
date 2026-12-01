/* SPDX-License-Identifier: GPL-3.0-only */
#include <jni.h>
#include <openssl/bn.h>
#include <openssl/crypto.h>
#include <openssl/ec.h>
#include <openssl/obj_mac.h>

enum { SCALAR_SIZE = 66, POINT_SIZE = 133 };

JNIEXPORT jbyteArray JNICALL
Java_io_github_majhaw_tangkey_core_OpenSslEcmrCandidate_multiplyNative(
    JNIEnv *env, jobject self, jbyteArray scalar, jbyteArray point)
{
    (void)self;
    unsigned char secret[SCALAR_SIZE] = {0};
    unsigned char input[POINT_SIZE] = {0};
    unsigned char output[POINT_SIZE] = {0};
    EC_GROUP *group = NULL;
    EC_POINT *peer = NULL, *result = NULL;
    BIGNUM *d = NULL;
    BN_CTX *ctx = NULL;
    jbyteArray ret = NULL;
    const char *error = "ECMR operation failed";

    if (!scalar || !point || (*env)->GetArrayLength(env, scalar) != SCALAR_SIZE ||
        (*env)->GetArrayLength(env, point) != POINT_SIZE) {
        error = "Invalid ECMR input";
        goto cleanup;
    }

    (*env)->GetByteArrayRegion(env, scalar, 0, SCALAR_SIZE, (jbyte *)secret);
    if ((*env)->ExceptionCheck(env)) goto cleanup;
    (*env)->GetByteArrayRegion(env, point, 0, POINT_SIZE, (jbyte *)input);
    if ((*env)->ExceptionCheck(env)) goto cleanup;

    group = EC_GROUP_new_by_curve_name(NID_secp521r1);
    ctx = BN_CTX_secure_new();
    d = BN_secure_new();
    if (!group || !ctx || !d) goto cleanup;
    /* Reserve the entire public input width before importing the scalar.
     * BN_clear retains allocated capacity and clears unused words. In the
     * reviewed OpenSSL 4.1.1 implementation BN_copy with CONSTTIME uses
     * this capacity rather than the secret-dependent significant width.
     * Import and range comparison themselves are not constant-time. */
    if (BN_set_bit(d, SCALAR_SIZE * 8 - 1) != 1) goto cleanup;
    BN_clear(d);
    BN_set_flags(d, BN_FLG_CONSTTIME);
    if (!BN_bin2bn(secret, SCALAR_SIZE, d)) goto cleanup;
    OPENSSL_cleanse(secret, sizeof(secret));
    const BIGNUM *order = EC_GROUP_get0_order(group);
    if (!order) goto cleanup;
    if (BN_is_zero(d) || BN_cmp(d, order) >= 0) {
        error = "Invalid ECMR scalar";
        goto cleanup;
    }

    peer = EC_POINT_new(group);
    result = EC_POINT_new(group);
    if (!peer || !result) goto cleanup;
    if (input[0] != 4 ||
        EC_POINT_oct2point(group, peer, input, sizeof(input), ctx) != 1 ||
        EC_POINT_is_at_infinity(group, peer) != 0 ||
        EC_POINT_is_on_curve(group, peer, ctx) != 1) {
        error = "Invalid ECMR point";
        goto cleanup;
    }

    /* One variable-point multiplication; scalar strictly within group order. */
    if (EC_POINT_mul(group, result, NULL, peer, d, ctx) != 1 ||
        EC_POINT_is_at_infinity(group, result) != 0 ||
        EC_POINT_point2oct(group, result, POINT_CONVERSION_UNCOMPRESSED,
                           output, sizeof(output), ctx) != sizeof(output))
        goto cleanup;

    ret = (*env)->NewByteArray(env, POINT_SIZE);
    if (ret) (*env)->SetByteArrayRegion(env, ret, 0, POINT_SIZE, (jbyte *)output);

cleanup:
    OPENSSL_cleanse(secret, sizeof(secret));
    OPENSSL_cleanse(output, sizeof(output));
    BN_clear_free(d);
    EC_POINT_clear_free(result);
    EC_POINT_free(peer);
    EC_GROUP_free(group);
    BN_CTX_free(ctx);
    if (!ret && !(*env)->ExceptionCheck(env)) {
        jclass ex = (*env)->FindClass(env, "java/lang/IllegalArgumentException");
        if (ex) (*env)->ThrowNew(env, ex, error);
    }
    return ret;
}

JNIEXPORT jstring JNICALL
Java_io_github_majhaw_tangkey_core_OpenSslEcmrCandidate_versionNative(
    JNIEnv *env, jobject self)
{
    (void)self;
    return (*env)->NewStringUTF(env, OpenSSL_version(OPENSSL_VERSION));
}
