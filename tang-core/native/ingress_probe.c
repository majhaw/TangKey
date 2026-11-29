/* SPDX-License-Identifier: GPL-3.0-only */
#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include <jni.h>
#include <errno.h>
#include <net/if.h>
#include <netinet/in.h>
#include <poll.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

/* Disposable loopback-only capability probe. No privileged operations or
 * external packets, application keys, caller-provided interfaces or addresses.
 * Return stage*1000+errno; zero means the loopback option was inherited.
 * A successful probe is NOT proof of physical Wi-Fi ingress isolation. */
enum {
    STAGE_LISTENER = 1, STAGE_SET_DEVICE = 2, STAGE_READ_DEVICE = 3,
    STAGE_BIND = 4, STAGE_CLIENT = 5, STAGE_CONNECT = 6,
    STAGE_ACCEPT = 7, STAGE_CHILD_DEVICE = 8
};

static int failure(int stage, int code) {
    return stage * 1000 + (code > 0 && code < 1000 ? code : EIO);
}

static int device_is_loopback(int fd, int stage) {
    char name[IFNAMSIZ] = {0};
    socklen_t length = sizeof(name);
    if (getsockopt(fd, SOL_SOCKET, SO_BINDTODEVICE, name, &length) != 0)
        return failure(stage, errno);
    if (length < 3 || length > (socklen_t)sizeof(name) ||
        name[0] != 'l' || name[1] != 'o' || name[2] != '\0')
        return stage * 1000; /* readable but not the expected device */
    return 0;
}

static int wait_for(int fd, short events) {
    struct pollfd item = {.fd = fd, .events = events, .revents = 0};
    int ready = poll(&item, 1, 2000);
    if (ready < 0) return errno;
    if (ready == 0) return ETIMEDOUT;
    if (!(item.revents & events)) return EIO;
    return 0;
}

JNIEXPORT jint JNICALL
Java_io_github_majhaw_tangkey_security_IngressCapabilityProbe_probeLoopbackNative(
    JNIEnv *env, jobject self)
{
    (void)env;
    (void)self;
    int listener = -1, client = -1, child = -1, result = 0;
    struct sockaddr_in address = {0};
    address.sin_family = AF_INET;
    address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    socklen_t length = sizeof(address);

    listener = socket(AF_INET, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (listener < 0) { result = failure(STAGE_LISTENER, errno); goto cleanup; }
    if (setsockopt(listener, SOL_SOCKET, SO_BINDTODEVICE, "lo", sizeof("lo")) != 0) {
        result = failure(STAGE_SET_DEVICE, errno); goto cleanup;
    }
    result = device_is_loopback(listener, STAGE_READ_DEVICE);
    if (result != 0) goto cleanup;

    if (bind(listener, (struct sockaddr *)&address, sizeof(address)) != 0 ||
        listen(listener, 1) != 0 ||
        getsockname(listener, (struct sockaddr *)&address, &length) != 0) {
        result = failure(STAGE_BIND, errno); goto cleanup;
    }
    if (length != (socklen_t)sizeof(address) || address.sin_family != AF_INET ||
        address.sin_addr.s_addr != htonl(INADDR_LOOPBACK) || address.sin_port == 0) {
        result = failure(STAGE_BIND, EIO); goto cleanup;
    }

    client = socket(AF_INET, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (client < 0) { result = failure(STAGE_CLIENT, errno); goto cleanup; }
    if (connect(client, (struct sockaddr *)&address, sizeof(address)) != 0) {
        if (errno != EINPROGRESS) { result = failure(STAGE_CONNECT, errno); goto cleanup; }
        int status = wait_for(client, POLLOUT);
        if (status != 0) { result = failure(STAGE_CONNECT, status); goto cleanup; }
        int socket_error = 0;
        socklen_t size = sizeof(socket_error);
        if (getsockopt(client, SOL_SOCKET, SO_ERROR, &socket_error, &size) != 0) {
            result = failure(STAGE_CONNECT, errno); goto cleanup;
        }
        if (socket_error != 0) { result = failure(STAGE_CONNECT, socket_error); goto cleanup; }
    }
    int status = wait_for(listener, POLLIN);
    if (status != 0) { result = failure(STAGE_ACCEPT, status); goto cleanup; }
    child = accept4(listener, NULL, NULL, SOCK_CLOEXEC | SOCK_NONBLOCK);
    if (child < 0) { result = failure(STAGE_ACCEPT, errno); goto cleanup; }
    result = device_is_loopback(child, STAGE_CHILD_DEVICE);
cleanup:
    if (child >= 0) close(child);
    if (client >= 0) close(client);
    if (listener >= 0) close(listener);
    return result;
}

/* No listen, connect, accept or traffic. Check native endpoint and option readback. */
JNIEXPORT jint JNICALL
Java_io_github_majhaw_tangkey_security_IngressCapabilityProbe_probeWifiBindNative(
    JNIEnv *env, jobject self, jbyteArray device, jbyteArray ipv4)
{
    (void)self;
    char name[IFNAMSIZ] = {0}, actual[IFNAMSIZ] = {0};
    unsigned char ip[4] = {0};
    struct sockaddr_in address = {0}, bound = {0};
    if (!device || !ipv4) return failure(9, EINVAL);
    jsize size = (*env)->GetArrayLength(env, device);
    if (size < 1 || size >= IFNAMSIZ || (*env)->GetArrayLength(env, ipv4) != 4)
        return failure(9, EINVAL);
    (*env)->GetByteArrayRegion(env, device, 0, size, (jbyte *)name);
    if ((*env)->ExceptionCheck(env)) return failure(9, EINVAL);
    (*env)->GetByteArrayRegion(env, ipv4, 0, 4, (jbyte *)ip);
    if ((*env)->ExceptionCheck(env)) return failure(9, EINVAL);
    for (jsize i = 0; i < size; ++i) {
        char c = name[i];
        if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
              (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.'))
            return failure(9, EINVAL);
    }
    if (strcmp(name, "lo") == 0 || strcmp(name, ".") == 0 ||
        strcmp(name, "..") == 0 ||
        !(ip[0] == 10 || (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31) ||
          (ip[0] == 192 && ip[1] == 168)))
        return failure(9, EINVAL);
    address.sin_family = AF_INET;
    memcpy(&address.sin_addr.s_addr, ip, 4);
    int fd = socket(AF_INET, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (fd < 0) return failure(STAGE_LISTENER, errno);
    int result = 0;
    if (setsockopt(fd, SOL_SOCKET, SO_BINDTODEVICE, name, (socklen_t)(size + 1)) != 0) {
        result = failure(STAGE_SET_DEVICE, errno); goto cleanup;
    }
    if (bind(fd, (struct sockaddr *)&address, sizeof(address)) != 0) {
        result = failure(STAGE_BIND, errno); goto cleanup;
    }
    socklen_t length = sizeof(bound);
    if (getsockname(fd, (struct sockaddr *)&bound, &length) != 0) {
        result = failure(STAGE_BIND, errno); goto cleanup;
    }
    if (length != (socklen_t)sizeof(bound) || bound.sin_family != AF_INET ||
        bound.sin_addr.s_addr != address.sin_addr.s_addr || bound.sin_port == 0) {
        result = failure(STAGE_BIND, EIO); goto cleanup;
    }
    length = sizeof(actual);
    if (getsockopt(fd, SOL_SOCKET, SO_BINDTODEVICE, actual, &length) != 0) {
        result = failure(STAGE_READ_DEVICE, errno); goto cleanup;
    }
    if (length != (socklen_t)(size + 1) || memcmp(actual, name, (size_t)(size + 1)) != 0)
        result = STAGE_READ_DEVICE * 1000;
cleanup:
    if (close(fd) != 0 && result == 0) result = failure(10, errno);
    return result;
}
