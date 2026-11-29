# Experimental Wi-Fi handshake diagnostic

Debug-only, explicitly started from the resumed Activity. One native worker owns the ephemeral IPv4 socket, uses SO_BINDTODEVICE before bind, checks option and exact endpoint, listens with backlog 1, verifies the accepted child's device and endpoint and directly connected private peer, closes both descriptors, and never reads or writes application data. No Tang protocol, keys or recovery. No persistent configuration. Single concurrent probe; maximum native poll deadline 30 seconds using CLOCK_BOOTTIME; checks cancellation and fresh Wi-Fi candidate before listening and acceptance, polls in <=100ms intervals. Activity pause/stop/disposal or explicit Stop requests cancellation. Android platform snapshot calls and scheduling can delay cancellation/closure; this is not an atomic network-change barrier or a production listener. No guarantee that a transient change between observations is detected. No root or hidden API.

Physical test: use the qualified debug APK, connect phone and Pi to the same private Wi-Fi, keep app visible, start Wi-Fi TCP test. Read displayed local endpoint privately; from Pi execute `nc -vz -w 3 PHONE_IP PORT` (replace placeholders). Expect ACCEPTED_BOUND and stage 0 errno 0. Repeat using an alternative independently routed interface if available; ensure the alternate path actually reaches the target address, do not assume failed routing proves isolation. A negative result requires controlled route evidence; do not enable LAN recovery if unavailable. Also test idle timeout and Stop/background/network change, verify connections to the old port fail and status reflects outcome. Do not publish addresses or identifiers. One attempt per diagnostic; no keys.

API29 instrumentation tests cover no candidate, simulated ready/success, observed revocation, cancellation/timeout, concurrent exclusion and native malformed/cancelled inputs. They do not exercise actual Wi-Fi ingress or timing; physical verification remains mandatory. Positive bind-only owner evidence on API36 does not establish listener behavior.


## Physical result — 2026-11-29

Owner-reported physical #25 TCP diagnostic (2026-11-29): ACCEPTED_BOUND, stage 0, errno 0. Positive connection acceptance, on-link peer validation, accepted-child device and local endpoint readback, and native close return values succeeded according to the diagnostic. No independent reproduction or external closure timing, timeout, cancellation, alternate-interface rejection, or actual Tang recovery evidence. No personal network/device identifiers retained.


Owner-reported physical #25 idle listener test (2026-11-29): TIMEOUT, stage 0, errno 0, following the no-client test procedure. Expected idle expiry status observed. Exact elapsed time and independent post-expiry port closure were not measured/reported; explicit Stop, background/network-change cancellation and alternate-interface rejection remain pending. No Tang recovery or personal network identifiers.


Owner-reported physical #25 explicit Stop test (2026-11-29): CANCELLED_OR_CHANGED, stage 0, errno 0, following the manual stop procedure. Expected cancellation status observed. External verification of old port closure, cancellation latency, background and network-change cancellation, and controlled alternate-interface rejection remain pending. No Tang recovery or personal network identifiers.
