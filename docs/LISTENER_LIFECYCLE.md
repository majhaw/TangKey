# Experimental listener lifecycle

The transport-independent ListenerLifecycle serializes start, reconcile, stop and close operations. It captures a RecoveryBinding before opening a listener, verifies the actual bound address and port, then rechecks the binding. A stale listener and every accepted child must close successfully before a replacement can be opened. A wrong endpoint, failed bind or failed close stops the recovery policy and leaves the controller in a terminal failed state. A failed close can be retried for cleanup but cannot permit rebind.

The caller must reconcile on network and policy changes, and periodically for temporary grant expiry. The transport must provide bounded open/close operations and close partial resources if opening throws. Closing cannot call back into the controller, and the controller is not a scheduler. Every connection and every response must independently check the binding and actual endpoints. An observed network change cannot make an existing binding valid again.

This milestone uses fake listeners in JVM tests. It does not enable LAN sockets, prove ingress-interface isolation, implement a foreground service, or establish a hard cryptographic execution deadline. Those are separate integration and physical qualification gates.

Changing the requested port retires the old capability and conservatively revokes any temporary grant before closing and rebinding. Automatic mode may reopen on a fresh generation; temporary mode requires a new explicit grant.
