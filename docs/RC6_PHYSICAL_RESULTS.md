# RC6 physical acceptance results — completed 2026-12-15

Maintainer-reported results for TangKey 1.0.0-rc.6.1059 signed Release-test, SHA256 e877ea46f07eb1a19287d9e41ecc21836251fc6303ec5b7b30793a407e91dd74. Qualified main 52d8ada48f4d2400251332f2eb90fe666d16dc7c, tree b981d98736518e267b69a2b2ed2cb9e5024c7d78. Prior automated qualification 47103402099: 571 tracked checks PASS; main reuse 47111253344 and test signer 47111372265 SUCCESS. Physical observations are maintainer reports, not independently reproduced.

## RC6-01 — 6/6 PASS, no observations
1. PASS in-place installation without uninstall or error.
2. PASS About TangKey exact version/build.
3. PASS all cryptographic generations preserved.
4. PASS settings preserved.
5. PASS Recovery does not start automatically.
6. PASS Allow screenshots and text copying disabled after update.

## RC6-02 — 9 PASS, 2 FAIL, 1 NOT RUN
1. PASS F20 incorrect archive extension.
2. PASS F20 archive without extension.
3. PASS F20 incorrect credential extension.
4. FAIL F20 reproduction of RC5 collision. Maintainer reports the intended same-file selection could not be performed because Android created toto.tkb.txt as credential instead of the selected toto.tkb. Not evidence of an actual archive overwrite or of a successful exercise of the same-document guard.
5. PASS F20 export to two conforming files.
6. PASS F20 native replacement.
7. FAIL F20 uppercase extensions. Maintainer reports Android created toto (1).TKB and toto (1).TXT. Uppercase extension acceptance itself is not disproved; automatic name modification is rejected as a functional defect.
8. PASS F21 automatic clipboard transfer.
9. PASS F21 credential display.
10. PASS F21 display protection.
11. PASS F21 display cleared on background/resume.
12. NOT RUN F21 display expiry. Maintainer declines to wait five minutes and asked where timeout is configurable. Current code SecureBackupActivity.kt line 594 at frozen head 1bbe7fdc3487a8c0d26d9f496c161eb05d605a5c: handler.postDelayed(displayExpiry, 300_000L). No user-facing setting. Five-minute display timeout was an assistant implementation decision, not an explicit maintainer requirement. No request to change or remove it is inferred. No expiry PASS claimed.

During discussion, assistant initially proposed treating 4 as NOT RUN and 7 as PASS because native picker behavior prevented collision and uppercase extension was accepted. Maintainer explicitly rejected automatic suffix/extension modification as a bug; preserve original FAIL classifications for both. The collision itself was not executable in the reported scenario. Native naming behavior must no longer be dismissed as acceptable merely because Android supplies it.

## RC6-03 — 6/6 PASS, no observations
1. PASS F22 verification with clipboard credential.
2. PASS F22 active generation displayed.
3. PASS F22 retained generations displayed.
4. PASS F23 result screen.
5. PASS F22 verification with credential file.
6. PASS F23 result closure back to backup menu.

## RC6-04 — 5/5 PASS, no observations
1. PASS F24 archive authentication.
2. PASS F24 identical identity detection.
3. PASS F24 import refusal.
4. PASS F24 current identity integrity.
5. PASS F24 verification remains allowed.
No different-identity import or independent physical restore was performed or inferred from this case.

## Consolidated disposition
26 PASS / 2 FAIL / 1 NOT RUN = 29 checks, 89.7% PASS of total. F20 partial (5 PASS, 2 FAIL), F21 partial (4 PASS, 1 NOT RUN), F22/F23/F24 physical PASS without reservation. F12–F18 RC5 physical results remain historical acquired evidence; not newly executed on RC6. No blanket RC6 physical acceptance.

## F25 — strict preservation of user-selected filenames
Maintainer requirement: modifying a chosen filename by appending (1) or an extension is a bug. For both archive and credential destinations, accept a valid available name exactly, refuse invalid or unavailable names explicitly, or replace an existing file only with explicit user agreement. Refusal of replacement must not cause application writes. No automatic suffix, extension, silent rename or alternate-name creation. Keep F20 export extension policy (.tkb/.txt, case-insensitive); do not infer a change to legacy import/verification compatibility or other existing safeguards. This requirement supersedes acceptance of automatic renaming under the prior strict RC3 native-picker contract to the extent incompatible; the actual replacement selection architecture has not been chosen or implemented. Prior accepted native picker placeholders/cancellation effects are not silently redefined. Feasibility study must determine whether the user-entered name can be known and respected with ACTION_CREATE_DOCUMENT, and compare alternatives if the system/provider can rename without exposing the original requested name. Check exact name, explicit replacement consent, URI/document identity, deferred writes, cancellation, provider constraints and final authenticated readback. Avoid destructive tests on sole usable backups. Do not promise universal physical alias protection or transactional file operations. Record architecture decision before implementation. This is the next corrective investigation, not a request for immediate RC7 build.

## Remaining gates
Display expiry remains NOT RUN; timeout configuration question answered, no feature change authorized. SR-101/SR-203 unresolved, native reproducibility review remains open (four ECMR binaries differed RC5/RC6), independent recovery not established by backup verification, real Pi boot deferred / NOT RUN, no production approval. Dependabot PRs #3, #53 and #54 open targeting develop, separate and unreviewed. Documentation-only consolidation, no application code, merge, signature or workflow requested or triggered.

### Supplemental conversational confirmations — 2026-12-15
The maintainer also confirms all eight items of the expanded RC6-03 checklist (clipboard and file verification, all generations, signing/exchange fingerprints, current identity match, no Choose encrypted archive after success, Close, no generation mutation) and all seven items of the expanded RC6-04 checklist (archive authentication, explicit identical identity detection, refusal, no replacement confirmation offered, all generations preserved, settings preserved, verification still permitted). These are additional reported confirmations of F22–F24, not separately counted executions of the already consolidated six- and five-item checklists. Preserve the canonical 26 PASS / 2 FAIL / 1 NOT RUN across 29 checks, including explicit earlier arbitration of F20 failures and the specific five-minute expiry NOT RUN; do not infer a new expiry execution, independent restore, different-identity import or acceptance of automatic renaming. F25 feasibility decision remains pending. Documentation only; no code or CI change.
