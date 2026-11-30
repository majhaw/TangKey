// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.vpnfixture;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.VpnService;
import android.net.Network;
import android.os.ParcelFileDescriptor;
import android.util.Log;

/** No packet forwarding, network sockets, keys or real VPN protocol. */
public final class FixtureVpnService extends VpnService {
    static final String NO_UNDERLAY = "io.github.majhaw.tangkey.vpnfixture.NO_UNDERLAY";
    static final String RESTORE_UNDERLAY = "io.github.majhaw.tangkey.vpnfixture.RESTORE_UNDERLAY";
    private ParcelFileDescriptor tun;
    private boolean revoked;
    @Override public synchronized int onStartCommand(Intent intent, int flags, int id) {
        if (!ConsentActivity.emulator() || revoked || intent == null || prepare(this) != null) {
            stopSelf(); return START_NOT_STICKY;
        }
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("fixture", "CI VPN fixture",
                NotificationManager.IMPORTANCE_LOW));
            Notification notice = new Notification.Builder(this, "fixture")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("TangKey CI-only VPN fixture")
                .setOngoing(true).build();
            startForeground(1, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            String action = intent.getAction();
            if (NO_UNDERLAY.equals(action) || RESTORE_UNDERLAY.equals(action)) {
                if (tun == null || !setUnderlyingNetworks(NO_UNDERLAY.equals(action)
                        ? new Network[0] : null)) {
                    Log.e("TangKeyVpnFixture", "Underlying network change refused");
                    closeTun(); stopSelf();
                }
                return START_NOT_STICKY;
            }
            if (tun == null) {
                tun = new Builder().setSession("TangKey CI VPN fixture")
                    .addAllowedApplication("io.github.majhaw.tangkey.debug")
                    .addAddress("10.77.0.2", 32).addRoute("10.77.0.1", 32)
                    .setMtu(1280).setBlocking(false).setMetered(false).establish();
                if (tun == null) stopSelf();
            }
        } catch (Exception e) {
            Log.e("TangKeyVpnFixture", "Fixture failed: " + e.getClass().getSimpleName());
            closeTun(); stopSelf();
        }
        return START_NOT_STICKY;
    }
    private void closeTun() {
        ParcelFileDescriptor old = tun;
        tun = null;
        if (old != null) try { old.close(); } catch (java.io.IOException ignored) { }
    }
    @Override public synchronized void onRevoke() {
        revoked = true; closeTun(); stopSelf();
    }
    @Override public synchronized void onDestroy() {
        revoked = true; closeTun(); super.onDestroy();
    }
}
