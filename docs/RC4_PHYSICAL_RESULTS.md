# RC4 physical results and RC5 correction scope

Maintainer-reported RC4 1.0.0-rc.4.1055 (signed Release-test, 558/558 automated checks). Physical results: RC4-01 6/6 PASS; RC4-02 9/10 PASS (7 FAIL); RC4-03 10/10 PASS with reservations; RC4-04 6/9 PASS (5, 6, 9 FAIL). Total 31/35. These are reported results, not independent reproduction.

F12: restore Settings scroll without visible intermediate movement. F13: Setup guide opens Backup & restore directly. F14: Network settings common label, remove Experimental. F15: restore Setup guide scroll without visible intermediate movement. F16: normal deselection. F17: continuous selection across text blocks. F18: explicit build/provider/diagnostic report copy independent of the generic capture/copy authorization. F19: strictly restore RC3 ACTION_CREATE_DOCUMENT picker, archive first, then credential method, no replacement checkboxes; Android alone handles name/collision/overwrite confirmation. No added cleanup, compensation, replacement UI or directory picker. Native picker side effects accepted as-is by maintainer. Explain the next destination before opening each picker; reject detectable identical documents; retain deferred app writes, automatic authenticated clipboard transfer and cryptographic readbacks from RC4. No guarantee of provider atomicity or independent restore.

Source increment: F18 and F19 implementation and existing test assertions updated; navigation and continuous selection still pending. No new test execution. No new production approval, SR-101/SR-203 unresolved, actual Pi boot deferred.

All F12–F19 now implemented in the RC5 candidate source; automated/physical qualification pending. See RC5 pre-compilation audit in QUALIFICATION.md.
