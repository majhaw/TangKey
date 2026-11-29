# Android incoming-interface capability experiment

Status: diagnostic only; no production or LAN listener is enabled.

FR-302 requires binding authorized network addresses and re-evaluating policy. The Android Network.bindSocket API documents outgoing traffic routing; it is not an incoming-interface filter. Linux SO_BINDTODEVICE can constrain reception to one interface, but kernel version, capabilities and Android SELinux policy may prevent ordinary apps from using it. Unprivileged availability is not assumed on API 29 or any device.

The debug-only, separate JNI library opens an IPv4 loopback TCP listener, attempts SO_BINDTODEVICE for the literal interface lo, checks getsockopt, binds only 127.0.0.1 with an ephemeral port, connects locally and verifies the accepted socket's inherited device binding. The descriptors are nonblocking, wait operations are bounded, and every descriptor is closed. No application key, request data, external traffic, root, hidden Java API or privileges are used. The API 29 test records LOOPBACK_INHERITED or UNAVAILABLE; unexpected diagnostic failures fail CI. A denied option or absent inherited binding remains unavailable. The probe is not a release gate for loopback functionality.

A successful loopback result is not proof of Wi-Fi ingress isolation and does not authorize recovery. Integration still requires a supported listener transport with access to its actual socket descriptor, live interface evidence, tests on physical Android devices (including VPN, overlapping addresses, roaming and alternate interfaces) and explicit fail-closed behavior. Do not infer that Netty Java NIO exposes a supported Android socket descriptor API; no reflection or SELinux bypass is proposed. If ingress isolation is unavailable, retain disabled LAN recovery and review compatibility requirements.

References:
- https://developer.android.com/reference/android/net/Network
- https://man7.org/linux/man-pages/man7/socket.7.html
- https://source.android.com/docs/security/features/selinux
- https://android.googlesource.com/kernel/common/+/43a5ead9254d686c58a74762bc6e25438b2f8dd0%5E%21
