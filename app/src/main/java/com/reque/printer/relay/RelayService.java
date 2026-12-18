package com.reque.printer.relay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Base64;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.reque.printer.R;
import com.reque.printer.transport.TcpTransport;

/** Foreground service that keeps the relay socket open and prints jobs to network printers. */
public class RelayService extends Service {
    public static final String ACTION_SIGN_OUT = "com.reque.printer.relay.SIGN_OUT";
    private static final String CHANNEL = "relay";
    private static final int NOTIF_ID = 4201;

    private RelayStore store;
    private RelayClient client;
    private final RelayState state = RelayState.INSTANCE;
    private final RelayState.Listener listener = this::updateNotification;

    public static void start(Context c) {
        ContextCompat.startForegroundService(c, new Intent(c, RelayService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        store = new RelayStore(this);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "ReQue print relay", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Must go foreground at once, before anything slow.
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTIF_ID, buildNotification());
        if (intent != null && ACTION_SIGN_OUT.equals(intent.getAction())) {
            new Thread(this::doSignOut).start();
            return START_NOT_STICKY;
        }
        if (client != null) return START_STICKY;
        RelayConfig cfg = store.load();
        if (cfg == null || !store.enabled()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        state.reset(RelayState.Status.CONNECTING, cfg.branchName);
        state.addListener(listener);
        client = new RelayClient(cfg, state, this::printJob, this::onFinal);
        try {
            client.start();
        } catch (Exception e) {
            state.set(RelayState.Status.OFFLINE, "Bad server address");
        }
        return START_STICKY;
    }

    private String printJob(PrintJob j) {
        byte[] bytes;
        try {
            bytes = Base64.decode(j.escposBase64, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            return "The ticket data was damaged";
        }
        TcpTransport t = new TcpTransport(j.targetAddress.trim(), j.port);
        try {
            t.connect();
            t.write(bytes);
            return null;
        } catch (Exception e) {
            return "Can't reach the printer at " + j.targetAddress + ":" + j.port;
        } finally {
            t.close();
        }
    }

    /** Replaced: keep the sign-in but don't restart at boot. Signed out / token refused: forget it. */
    private void onFinal(RelayProtocol.Decision why) {
        if (RelayProtocol.clearsToken(why)) store.clear(); else store.setEnabled(false);
        shutDown(false);
    }

    private void doSignOut() {
        if (client != null) client.signOut();
        store.clear();
        state.reset(RelayState.Status.STOPPED, "");
        shutDown(true);
    }

    /** Replaced / token refused leave a final notice; a user sign-out removes the notification. */
    private void shutDown(boolean removeNotification) {
        state.removeListener(listener);
        Notification last = buildNotification();
        stopForeground(removeNotification ? STOP_FOREGROUND_REMOVE : STOP_FOREGROUND_DETACH);
        if (!removeNotification) getSystemService(NotificationManager.class).notify(NOTIF_ID, last);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        state.removeListener(listener);
        if (client != null) client.stop();
        client = null;
        if (!RelayState.isFinal(state.status())) state.reset(RelayState.Status.STOPPED, "");
        super.onDestroy();
    }

    private void updateNotification() {
        getSystemService(NotificationManager.class).notify(NOTIF_ID, buildNotification());
    }

    private Notification buildNotification() {
        String text;
        boolean ongoing = true;
        switch (state.status()) {
            case ONLINE: text = "ReQue Print connected - " + state.branch(); break;
            case OFFLINE: text = "Offline"; break;
            case REPLACED: text = "Stopped: another device took over"; ongoing = false; break;
            case SIGNED_OUT: text = "Signed out. Sign in again"; ongoing = false; break;
            default: text = "Connecting..."; break;
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, RelayActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher).setContentTitle("ReQue Print").setContentText(text)
                .setOngoing(ongoing).setOnlyAlertOnce(true).setContentIntent(pi).setPriority(NotificationCompat.PRIORITY_LOW).build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
