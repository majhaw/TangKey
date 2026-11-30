// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.vpnfixture;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;

/** Only the official Android consent activity may prepare this fixture. */
public final class ConsentActivity extends Activity {
    static boolean emulator() {
        return "ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE);
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!emulator()) { finish(); return; }
        if (state != null) return;
        String action = getIntent().getAction();
        // These commands are only for an already consented, running fixture
        // on the isolated emulator; they never invoke or bypass consent.
        if (FixtureVpnService.NO_UNDERLAY.equals(action) ||
                FixtureVpnService.RESTORE_UNDERLAY.equals(action)) {
            if (VpnService.prepare(this) == null)
                startForegroundService(new Intent(this, FixtureVpnService.class).setAction(action));
            finish();
            return;
        }
        Intent consent = VpnService.prepare(this);
        if (consent == null) startFixture();
        else startActivityForResult(consent, 1);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 1 && result == RESULT_OK) startFixture();
        else finish();
    }
    private void startFixture() {
        if (emulator() && VpnService.prepare(this) == null)
            startForegroundService(new Intent(this, FixtureVpnService.class));
        finish();
    }
}
