# Key lifecycle and backup evolution

Status: experimental single-identity backup boundary implemented on develop, unqualified; isolated keyring codec and operations implemented; durable V2 keyring migration and all-generation backup implemented; rotation UI and retirement design only. FR-204/205, SR-201/203. No real disk binding or recovery.

## Reference behavior
Tang rotation generates new keys and hides old keys from ordinary advertisement while retaining their recovery capability. Removing old keys is a separate operation after clients have migrated. Reference tests also distinguish explicit hidden-signing-key advertisement from default advertisement; do not assume that the single-key Advertisement implementation supports this contract.

References: https://github.com/latchset/tang/blob/master/README.md#key-rotation ; https://github.com/latchset/tang/blob/master/tests/adv ; https://github.com/latchset/clevis/blob/master/README.md .

## Backup v1 implemented boundary
Single signing/exchange pair only. Authenticated fixed-size 428-byte envelope, fresh independent random 256-bit credential, standard AES-GCM. Export explicitly confirmed; caller must hold and clear credential, store archive and credential separately. Restore authenticates and validates both pairs before changing pristine storage; creates a new Keystore wrapper. No overwrite of existing or unavailable identity. Do not claim interrupted restore repair or rollback protection. Do not use this experimental format for actual disks.

## Storage design (durable integration proposed)
- A bounded authenticated keyring record carries one active generation and zero or more retained generations. Each validated generation has distinct signing/exchange pairs and globally unique public key thumbprints. All changes are serialized with the repository; no independently committed active pointer and key files. Version and length bound precede decoding; authenticate before accepting entries.
- Preserve the v1 identity byte-for-byte until a new version has been written atomically, read back, validated and qualified. Missing/corrupt/interrupted state is unavailable, never an instruction to generate replacement keys. Migration must retain every existing recovery key; reject unsupported versions and ambiguous state.
- Rotation generates a fresh active generation and retains the old one as hidden, never deletes on capacity exhaustion. Stop and invalidate authorization before changing keys. Existing recovery routes must remain unavailable until explicit reactivation and fresh network proof.
- Ordinary advertisements contain only advertised public keys and signatures. Targeted advertisement by old signing kid must follow reference behavior, verified against official Tang and unmodified Clevis. Recover by exact exchange kid across retained generations; unknown or wrong-role kid denied. No private fields in responses.
- Retirement requires explicit confirmation, validated offline backup, tested independent LUKS passphrase and documented client migration evidence. Tang cannot enumerate every dependent disk; never infer migration from inactivity. No automatic deletion or time-based retirement.
- A future backup version must include all retained generations. Do not silently export only active keys when a ring contains retained keys. Restore retains thumbprints and roles and refuses an existing target. No downgrade/rollback claims until a specific mechanism is designed.

## UI and qualification
Use Android document picker for encrypted archive only; explicit credential transfer is a separate operation. Avoid clipboard, logs, saved instance state, auto backup and screenshots of credentials. Require explicit cloning warning and proof the operator has independently retained the credential. Do not claim document provider atomicity or secure erase; verify exported bytes before indicating success. Any restore failure must report unavailable without automated repair.
Before adding production UI, qualify tamper, interruption, wrong credentials, old/new version handling, capacity, old recovery continuity, default/targeted advertisements, explicit retirement and Clevis/LUKS2 migration/fallback with disposable fixtures. Keep real service disabled pending ingress and lifecycle gates.


## Implemented isolated keyring increment
Four-generation bound, active-first TKR v1 exact-length plaintext format (401–1589 bytes), no in-place mutation, duplicate key rejection, fresh rotation retains old bytes, no retirement. The default and active-targeted advertisement use the active signing key and active exchange key only. Retained-targeted advertisement uses the same active payload with active and requested retained signatures; verified contract from reference tests and https://github.com/latchset/tang/blob/master/src/keys.c . Existing protocol supports SHA-256 thumbprints only. Recovery by exact exchange kid includes retained generations. This isolated increment precedes the repository V2 integration below. Eight JVM tests pending; no new CI claimed.


## Implemented repository V2 increment
The existing single-file TKI v1 format remains readable and new initialization remains v1. Explicit confirmed rotation with exact public snapshot upgrades to TKI v2 under existing nonexportable wrapper with fresh IV, authenticated header and bounded full keyring plaintext. The complete candidate is validated before writing; AtomicFile readback and complete public-state validation required. No fallback to earlier generation if current record is invalid. V2 backup (TKB v2) authenticates distinct domain/version, includes every pair, supports only pristine-target restore. V1 archives continue to work. No automatic rotation, retirement, file/UI workflow or service activation. No rollback or power-loss guarantees beyond platform AtomicFile semantics; testing and reference Clevis migration remain required. Six new instrumented tests pending.


## Reference rotation fixture implemented
Existing Debian 13 Clevis/LUKS2 checks now run an additional rotation phase for both HTTP engines with ephemeral in-memory keyring and a local FIFO control command. Old JWE/keyslot remains recoverable; new active thumbprint pins new JWE/keyslot; fallback passphrase remains usable and both Tang slots fail offline. Targeted old advertisement signature verification covered by JVM tests. No private files or HTTP admin endpoint. All new checks pending full CI.


## Archive IO preparation
Separate develop increment after freezing #27: encrypted archive IO supports bounded V1/V2 shapes and content:// provider documents only. Verify byte-for-byte after output close; failures are reported without retry or deletion. No credential or decrypted payload is passed. Real picker and credential transfer remain disabled until review; provider durability is not guaranteed by readback. Read-only retained public fingerprints can be displayed. Seven tests pending.


## Backup action boundary (unqualified develop)
Confirm exact observed Ready before export; repository rechecks all generations under lock. Verified ciphertext write first, then display 64 lowercase hex credential once in mutable characters; re-entry required for completion. Clear session on close/failure/observed 5-minute expiry; caller must explicitly wipe display copy. Never persist credential in UI state, use clipboard or log. Expiry is call-driven and IO may block. Restore preview authenticates full archive and returns public generations plus digest; require explicit confirmation and fresh credential, exact archive digest and pristine repository. Actual picker, protected dialog, lifecycle cleanup and recovery proof pending. No backup-completeness claim beyond exact readback/re-entry; keep separate offline fallback. Eight tests pending.


Provider IO runs outside session lock in explicit WRITING state; cancellation may wipe recovery credential while provider remains blocked. Late completion is denied. Orphan ciphertext may exist. Actual UI design: dedicated nonexported debug screen with secure window, select document before generating credential, never retain secret across external picker/Activity pause, no clipboard or saved state, mask re-entry; close session and wipe display/input arrays on loss of foreground, expiry, completion or cancel. Platform text rendering, accessibility, screenshots on modified devices and provider copies are residual risks. Restore preview is public-only; select archive first, authenticate and preview, fresh explicit confirmation and re-entry, repository pristine check. No auto-retry, no silent overwrite, no rotation before backup workflow qualified. Three additional tests pending; actual screen remains unimplemented.


## Secure export screen increment (unqualified)
Debug-only nonexported secure Activity, launched from Compose diagnostics. Explicit full public snapshot confirmation, ACTION_CREATE_DOCUMENT before generation, transient content URI only, background verified ciphertext write, one-time custom Canvas credential rendering, in-app masked hexadecimal keypad with no IME, clipboard, autofill or saved secret state. FLAG_SECURE, obscured touch rejection, foreground epoch gate, pause/destruction cleanup, observed 500 ms expiry checks while active. Late worker registration is rejected and wiped; blocked provider may leave ciphertext and block that Activity's single worker. Android UI/rendering and accessibility copies cannot be guaranteed cleared; no independent recovery proof. Four additional instrumentation tests for epoch and keypad (111 instrumented expected; 215 application + 8 CI), not compiled or executed. Restore UI, real picker/device lifecycle tests and rotation remain pending. No actual recovery or retirement.
