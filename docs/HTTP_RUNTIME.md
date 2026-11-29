# Experimental HTTP runtime qualification

Netty 4.2.21.Final is pinned as a candidate (Apache-2.0); no production engine is approved. The transport-netty module uses explicit Java NIO event loops and the maintained HTTP/1.x decoder. It has no configurable bind address: it binds only 127.0.0.1, verifies actual socket endpoints, accepts at most eight admitted connections with backlog 16, limits initial line to 256 bytes, header bytes to 8192 and header count to 32, uses the Tang recovery-body bound, rejects chunked/transfer-encoded input and ambiguous lengths, and closes after one request. No proxy headers, upgrades, expectations or content encodings are accepted. A five-second scheduled connection deadline is not a hard native/provider execution deadline; synchronous work on the event loop can delay it. No LAN or background service is started.

CI exercises the same disposable Debian 13 Clevis/LUKS2 fixture using both the original JDK HTTP server and this candidate, eight JVM socket tests, and one API 29 Android loopback smoke test using fake keys and default-deny policy. INTERNET is declared only in the debug manifest. Original Netty license/notice resources are copied per resolved artifact into debug APK assets; dependency locking, integrity verification, vulnerability review and SBOM are still release gates.

The runtime is intentionally separate from the Android network observer and listener capability. Actual ingress interface qualification, per-connection policy binding, immediate revocation/closure, dedicated bounded execution and physical Android API 29/31/37 interoperability remain open. Do not expose this experimental fixture on a LAN or use real disk credentials with it.

References: https://netty.io/news/2026/11/16/4-2-21-Final.html ; https://netty.io/4.2/api/io/netty/handler/codec/http/HttpDecoderConfig.html ; https://netty.io/wiki/netty-4.2-migration-guide.html .

The versioned upstream license, notice and complete license directory are retained even when individual JARs omit a standalone license. See transport-netty/licenses/PROVENANCE.md. The debug build also copies any JAR-specific attribution and verifies the upstream assets in the APK.
