# Experimental transport security contract

Status: design and JVM qualification; no production listener is enabled.

## Listener and connection capabilities

RecoveryAuthorization.openBinding returns an internal-process capability for one authorized local IPv4 address, network snapshot and policy generation. Temporary mode requires an unexpired explicit grant. The earlier bindingAddress method remains advisory only; it must not be used to authorize a listener. Re-evaluate bindingCurrent, close the listener and all accepted connections when it becomes false, and obtain a fresh capability before rebinding. A replaced grant, policy change or network epoch invalidates the old capability even when the local IP is unchanged.

On acceptance obtain the actual local and remote addresses from the socket; reject mismatches using connectionCurrent. Never use forwarding headers or a client-supplied address. Construct a separate TangProtocol connection policy with connectionPolicy for those endpoints. Check connectionCurrent before dispatch and immediately before emitting any response, including public advertisements. The per-connection policy rechecks the captured peer and generation before and after recovery. Do not queue a successful recovery for later emission. A connection's capability cannot upgrade to a newer listener generation. An expired temporary grant closes the listener when re-evaluated.

These checks enforce the authorized local address and observed network epoch, not a cryptographic proof of ingress interface. Android Network.bindSocket documents outgoing network routing, not exclusive incoming-interface filtering. Bind a concrete IPv4 address, never a wildcard or an IPv6 dual-stack wildcard. Before enabling LAN recovery, qualify the actual ingress/interface behavior on Android (including VPN, multiple interfaces and overlapping subnets), close sockets on revocation and confirm that no unqualified configuration can recover. Callback delivery, platform snapshots and network emission are not atomic.

## HTTP transport candidate

Evaluate a maintained HTTP/1.x codec and transport before exposing a listener. Netty 4.2.21.Final (Apache-2.0, released 2026-11-16) is a candidate for a loopback-only runtime experiment; Ktor Netty remains another candidate. Direct Netty offers explicit decoder, connection and channel lifecycle controls but Android runtime and packaging must be tested; no new dependency is selected or added in this milestone. The JDK HttpServer fixture remains host-only.

Require bounded connection count, backlog, initial line and headers, body, concurrent work, write buffering and per-connection lifetime. Reject ambiguous message framing, duplicate lengths, transfer encoding, unsupported expectations, upgrades and unqualified protocols. Do not expose an HTTP proxy, TLS termination, discovery or wildcard listener. Exercise official Debian 13 Clevis and actual Android API 29+ instrumentation before selection. Review dependency integrity, license notices, known vulnerabilities and transitive modules; no production dependency approval is implied.

References:
- https://developer.android.com/reference/android/net/Network
- https://netty.io/news/2026/11/16/4-2-21-Final.html
- https://netty.io/4.2/api/io/netty/handler/codec/http/HttpDecoderConfig.html
- https://ktor.io/docs/faq.html
