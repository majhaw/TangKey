# RC3 differential physical acceptance — pending verified APK

Do not start before one exact qualified and independently verified Release-test APK is delivered. Keep the existing identity and settings; stop Recovery for update. Present the cases one at a time in this single campaign, collect PASS/FAIL/NOT RUN and observations before modifying GitHub for new feedback. Use genuinely disposable identity and independent fallback for destructive/replacement checks; no real disk, no required additional Android profile or app-data reset. Record unperformed physical subcases accurately.

| Case | Physical delta |
|---|---|
| RC3-01 | Update in place; verify build identification, all generation fingerprints, settings, no unexpected Recovery. |
| RC3-02 | Settings-only permanent Backup & restore; children Back/Close return to backup parent; parent Close returns to Settings at backup; guide steps 1/3 and network link show correct sections; advanced mutation Close returns to advanced section. |
| RC3-03 | Captures blocked on every app screen by default; cancel or fail biometric -> blocked; successful strong biometric -> allowed across navigation, including credential screens (test only with synthetic data); manual disable immediate; new session and force-stop/relaunch blocked. No persistent authorization, no Recovery grant. Actual OS capture, biometrics, config recreation, background return. |
| RC3-04 | Export credential to Clipboard and confirm, no clipboard-clear instruction; export to separate File and verify both documents/credential; cancel picker, reject same document, handle failed write safely. Verify complete backup, not merely file presence; independent recovery as applicable. |
| RC3-05 | With disposable identity, count n/4, full capacity and reason, rotation available after deletion, consistent labels/fingerprints, explicit successor and disabled reason, success confirmation and correct return with refreshed metadata. Check Recovery interlock unchanged. |
| RC3-06 | Create new identity wording; no repeated form or redundant fresh-initialization confirmation. Inspect first-use only if safe isolated disposable state exists; otherwise use automated coverage and mark NOT RUN. |

No automatic repetition of unrelated RC2 tests, ARM timing or Raspberry Pi boot. Review exact native binary/dependency change impact first. Prior RC2 physical results remain historical, not exact RC3 passes. Production SR-101/SR-203 and actual Pi boot remain separate open gates.
