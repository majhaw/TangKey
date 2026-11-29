# Experimental bound HTTP dispatch

BoundTangDispatcher connects the existing listener capability to one-request protocol sessions. The transport must provide actual local and remote socket addresses and a live ingress verifier bound to the socket. Default ingress verification denies all traffic. This abstraction is not evidence that Android can enforce an exclusive incoming interface.

The dispatcher checks binding validity and ingress at session creation, dispatch, recovery authorization and final delivery. Successful and error responses, including public advertisements, are guarded before delivery. The caller must discard provisional responses if the final guard fails on the actual I/O context. A shared RecoveryBudget is supplied explicitly; retain it across listener replacement rather than granting fresh budgets per connection. Each session is single-use.

No real LAN sockets, service, user interface or Android ingress verifier are introduced. Qualification of actual ingress isolation on physical Android devices, closure of listener children, deadlines and lifecycle integration remains mandatory. Android Network.bindSocket documents outbound routing; it does not prove incoming-interface isolation.

Any observed failure irreversibly revokes the individual session, even if evidence later appears valid again.
