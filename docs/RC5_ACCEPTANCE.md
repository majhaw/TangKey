# RC5 targeted physical acceptance — single Release-test APK

Candidate 1.0.0-rc.5.1057; exact qualified tree c19812834fba3ae4e0b1a1415713a817aeae1a9a, full run 47003317611. Do not execute until isolated signer and signed payload verification are complete and exact APK delivered. One grouped differential campaign, present one case at a time; collect results before changing source. Prior physical RC4 31/35 remains historical; all new subcases pending. Stop Recovery before updating over RC4, no uninstall or app-data clearing. No real disk action, Pi reboot or new Android profile. Use disposable files only; do not overwrite the sole usable backup. Never transmit credentials, fingerprints or network details in feedback. PASS/FAIL/NOT RUN per item, with observations. No unreported pass inferred.

## RC5-01 — In-place update and continuity
1. Stop Recovery and record public active/retained generation fingerprints and saved network/settings locally before update. Install the exact verified Release-test APK over RC4. PASS if Android accepts the update without uninstall/reset.
2. Settings > About TangKey: verify 1.0.0-rc.5.1057 and build 1057. PASS if exact.
3. Confirm all generations and saved settings preserved. PASS only if all match local pre-update reference.
4. Confirm no unexpected Recovery start and Allow screenshots and text copying is disabled. PASS if both conditions hold.

## RC5-02 — Navigation F12–F15
1. Settings: scroll so Backup & restore is not at the top. Open and Close or Android Back. PASS if previous position appears directly, no visible jump.
2. Settings > Advanced key management > Open secure key management; close parent without changing identity. PASS if previous Settings position returns directly, no visible jump.
3. Home > Setup guide > Open backup settings. PASS if directly opens Backup & restore, no intermediary Settings screen; Close or Back returns to guide at original position without visible jump.
4. Setup guide: check Advanced key management, Review Android permissions and Network settings; use Android Back after each. PASS if each destination is correctly reached and guide reappears at previous scroll position without visible jump. Scroll manually to test a nonzero offset.
5. Network settings wording is identical in Setup guide and Settings. PASS if former Configure network and Experimental server settings absent.

## RC5-03 — Selection and explicit report copy F16–F18
1. With generic grant off, try read-only selection: blocked, screenshots blocked. Use Copy build information (report loaded), Run provider self-check with Recovery stopped then Copy provider report (report ready), and Copy diagnostic report after a sanitized journal entry exists. PASS if each copies available report without requiring generic grant. Do not share reports containing private identifiers.
2. Enable Allow screenshots and text copying through strong biometric. On a harmless read-only Compose area, long press a word and extend selection into another paragraph or block. Copy and paste into a safe local input; PASS if continuous selection spans intended text. Tap a blank area or other control without side effects: PASS if selection/handles disappear. Ordinary buttons must remain operable.
3. On native backup review screen, select successive static paragraphs (no credential disclosure); tap outside. PASS if selection spans adjacent paragraphs and is cleared by outside tap. Native controls/dynamic status views are separate selectable surfaces. Close without export.
4. Disable grant; PASS if generic selection/copy and screenshot return to blocked state, but explicit report buttons still work. Do not confuse prior clipboard contents with a new copy. No automatic clipboard clear. No grant to Recovery.

## RC5-04 — Strict RC3 selection F19
1. Settings > Backup & restore > Export identity. Review all generations, select Confirm identity and choose archive; PASS if instructions precede native archive picker, no replacement checkbox and no credential method choice until archive selected. Cancel the picker and verify no successful export is claimed.
2. Select a disposable archive destination, then Export to Clipboard. PASS if one automatic verified clipboard transfer, no second picker or redundant copy/reentry. Verify through Verify current identity backup > Choose encrypted archive > Paste recovery credential > Verify current backup. Compare all generations. Save credential separately; never send it.
3. Select a disposable archive, then Export to File. PASS if explanatory text precedes native credential picker and no replacement checkbox, select separate file. Check exact archive/credential verification via Verify current identity backup > Choose encrypted archive > Import recovery credential file > Verify current backup. Compare generations. Never share secret.
4. Repeat with disposable existing destinations using native picker behavior: naming/replacement confirmation belongs to Android exactly as RC3; no custom replacement mechanism. If picker permits detectable same destination, PASS if refused before writing data. If provider does not offer replacement/same destination, mark subcase NOT RUN and note behavior. No reliance on empty/partial files. Cancel second picker and then cancel export: no TangKey-written data or completion; provider-created placeholders are accepted, no app cleanup. Do not require absence of native side effects or cross-provider atomicity. No destructive identity operation, no independent restore inferred from current backup verification.

## Remaining gates
Collect only this differential scope, not the entire prior physical suite. Exact signed APK and certificate required first; actual Pi boot deferred / NOT RUN, SR-101/SR-203 unresolved, no production approval. A current-identity backup comparison is not independent recovery proof. Do not turn skipped/unavailable device cases into PASS.
