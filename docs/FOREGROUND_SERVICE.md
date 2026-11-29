# Experimental foreground service qualification

Debug-only loopback service exercises explicit foreground start, persistent notification, emergency stop and asynchronous socket cleanup. It uses a dummy advertisement, default-deny recovery policy and an ephemeral IPv4 loopback port, never the real identity or LAN. The service is not exported, is non-sticky and stops with the task. No boot receiver or background start is implemented.

The connectedDevice type is selected as the candidate for eventual external-device network interaction. Android requires FOREGROUND_SERVICE_CONNECTED_DEVICE and a qualifying permission on API 34+; CHANGE_NETWORK_STATE is declared in the debug manifest only for the platform prerequisite, not used to modify network settings. API 29 instrumentation checks explicit start, local HTTP response and listener closure. Notification visibility on API 33+ and start restrictions on API 31+ require separate qualification. The final service type and least-privilege permissions remain subject to review. This is not an implementation of production FR-501 and no real recovery is enabled.

Reference: https://developer.android.com/develop/background-work/services/fgs/service-types
