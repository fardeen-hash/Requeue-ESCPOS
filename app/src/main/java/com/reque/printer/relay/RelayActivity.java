package com.reque.printer.relay;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;

import com.reque.printer.R;
import com.reque.printer.Ui;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Sign in, pick a branch, start/stop the server printing relay and watch its status. */
public class RelayActivity extends AppCompatActivity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final RelayState state = RelayState.INSTANCE;
    private final RelayState.Listener listener = () -> ui.post(this::render);
    private RelayStore store;

    private LinearLayout signIn, branchPick, running;
    private EditText etUrl, etUser, etPass;
    private Button btnSignIn, btnStart, btnToggle;
    private Spinner spBranch;
    private TextView tvMsg, tvStatus, tvChip, tvBranchStamp, tvTotal, tvBranch, tvServer, tvJobCount;
    private LinearLayout jobs;
    private View shown;

    // Held in memory only between "Sign in" and "Start".
    private RelayProtocol.Login login;
    private String normalizedUrl;
    private List<RelayProtocol.Branch> branches;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new RelayStore(this);
        build();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        state.addListener(listener);
        render();
    }

    @Override
    protected void onStop() {
        state.removeListener(listener);
        super.onStop();
    }

    // ---- layout (code, so there is no second layout file to keep in step) ----

    private int dp(int v) { return Ui.dp(this, v); }

    private TextView text(LinearLayout p, String s, int style) {
        TextView t = Ui.font(new TextView(this, null, 0, style), style);
        t.setText(s);
        p.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private TextView stamp(LinearLayout p, String s, int colorRes) {
        TextView t = text(p, s, R.style.T_Stamp);
        t.setTextColor(ContextCompat.getColor(this, colorRes));
        return t;
    }

    private EditText field(LinearLayout p, String label, int type) {
        text(p, label, R.style.FieldLabel);
        EditText e = Ui.font(new EditText(this, null, 0, R.style.Field_Text), R.style.Field_Text);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setContentDescription(label);
        p.addView(e, new LinearLayout.LayoutParams(-1, dp(44)));
        return e;
    }

    private Button button(LinearLayout p, String s, int style, View.OnClickListener l) {
        Button b = Ui.font(new Button(this, null, 0, style), style);
        b.setText(s);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(8);
        lp.leftMargin = lp.rightMargin = -dp(4); // the 4dp inset holds the focus ring; keep the body on the content edge
        p.addView(b, lp);
        return b;
    }

    private LinearLayout tile(LinearLayout parent, int bg) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundResource(bg);
        l.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        parent.addView(l, lp);
        return l;
    }

    private LinearLayout section(LinearLayout root) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        root.addView(l, new LinearLayout.LayoutParams(-1, -2));
        return l;
    }

    private void rule(LinearLayout p, int colorRes) {
        View v = new View(this);
        v.setBackgroundColor(ContextCompat.getColor(this, colorRes));
        p.addView(v, new LinearLayout.LayoutParams(-1, 1));
    }

    /** Spec table row: label left in ink-2, mono value right. Returns the value view. */
    private TextView specRow(LinearLayout p, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(44));
        TextView l = Ui.font(new TextView(this, null, 0, R.style.T_Small), R.style.T_Small);
        l.setText(label);
        row.addView(l, new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = Ui.font(new TextView(this, null, 0, R.style.T_Value), R.style.T_Value);
        v.setGravity(Gravity.END);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(v, new LinearLayout.LayoutParams(0, -2, 2));
        p.addView(row);
        return v;
    }

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(ContextCompat.getColor(this, R.color.paper));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(16));
        sv.addView(root);
        setContentView(sv);
        setTitle("ReQue server printing");

        stamp(root, "REQUE PRINT / RELAY", R.color.ink3);
        TextView title = text(root, "Server printing", R.style.T_Title);
        title.setPadding(0, dp(4), 0, dp(4));
        tvMsg = text(root, "", R.style.T_Small);
        tvMsg.setVisibility(View.GONE);
        tvMsg.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        signIn = section(root);
        LinearLayout form = tile(signIn, R.drawable.bg_tile);
        text(form, "Sign in with the owner's or a manager's ReQue account. The password is not saved.", R.style.T_Small);
        etUrl = field(form, "Server address", InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_CLASS_TEXT);
        etUser = field(form, "Email or phone", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        etPass = field(form, "Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        View gap = new View(this);
        form.addView(gap, new LinearLayout.LayoutParams(-1, dp(8)));
        btnSignIn = button(form, "Sign in", R.style.Btn_Primary, v -> doSignIn());

        LinearLayout how = tile(signIn, R.drawable.bg_tile);
        TextView hh = stamp(how, "HOW IT WORKS", R.color.ink3);
        hh.setPadding(0, 0, 0, dp(12));
        rule(how, R.color.ruleStrong);
        step(how, "01", "Sign in with an owner or manager account");
        rule(how, R.color.rule);
        step(how, "02", "Pick the branch this phone prints for. One phone per branch");
        rule(how, R.color.rule);
        step(how, "03", "Keep it running on the same Wi-Fi as the branch's network printers. Tickets from ReQue print through this phone");

        branchPick = section(root);
        LinearLayout pick = tile(branchPick, R.drawable.bg_tile);
        text(pick, "Which branch should this phone print for?", R.style.T_Body);
        spBranch = new Spinner(this);
        spBranch.setBackgroundResource(R.drawable.bg_field);
        spBranch.setPopupBackgroundResource(R.color.tileActive);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, dp(44));
        sp.topMargin = dp(12);
        sp.bottomMargin = dp(8);
        pick.addView(spBranch, sp);
        btnStart = button(pick, "Start", R.style.Btn_Primary, v -> doStart());

        running = section(root);
        // The one night tile: the live relay and its job counter (hero figure).
        LinearLayout live = tile(running, R.drawable.bg_night);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        live.addView(top);
        tvBranchStamp = Ui.font(new TextView(this, null, 0, R.style.T_Stamp), R.style.T_Stamp);
        tvBranchStamp.setTextColor(ContextCompat.getColor(this, R.color.nightInk3));
        tvBranchStamp.setSingleLine(true);
        tvBranchStamp.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(tvBranchStamp, new LinearLayout.LayoutParams(0, -2, 1));
        tvChip = Ui.font(new TextView(this, null, 0, R.style.Chip), R.style.Chip);
        tvChip.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        top.addView(tvChip);
        tvTotal = new AppCompatTextView(this, null, 0);
        Ui.font(tvTotal, R.style.T_Hero);
        tvTotal.setFontFeatureSettings("tnum");
        tvTotal.setIncludeFontPadding(false);
        tvTotal.setTextColor(ContextCompat.getColor(this, R.color.nightInk));
        tvTotal.setMaxLines(1);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(tvTotal, 40, 96, 2, TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, dp(112));
        hp.topMargin = dp(16);
        live.addView(tvTotal, hp);
        stamp(live, "JOBS PRINTED", R.color.nightInk3);
        tvStatus = text(live, "", R.style.T_Small);
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.nightInk));
        tvStatus.setPadding(0, dp(12), 0, 0);

        LinearLayout spec = tile(running, R.drawable.bg_tile);
        rule(spec, R.color.ruleStrong);
        tvBranch = specRow(spec, "Branch");
        rule(spec, R.color.rule);
        tvServer = specRow(spec, "Server");

        LinearLayout log = tile(running, R.drawable.bg_tile);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, dp(12));
        TextView ht = Ui.font(new TextView(this, null, 0, R.style.T_Stamp), R.style.T_Stamp);
        ht.setText("RECENT JOBS");
        head.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
        tvJobCount = Ui.font(new TextView(this, null, 0, R.style.T_Stamp), R.style.T_Stamp);
        head.addView(tvJobCount);
        log.addView(head);
        rule(log, R.color.ruleStrong);
        jobs = new LinearLayout(this);
        jobs.setOrientation(LinearLayout.VERTICAL);
        log.addView(jobs);

        btnToggle = button(running, "Stop", R.style.Btn_Primary, v -> doToggle());
        ((LinearLayout.LayoutParams) btnToggle.getLayoutParams()).topMargin = dp(12);
        button(running, "Allow background running", R.style.Btn_Secondary, v -> askBattery());
        button(running, "Sign out", R.style.Btn_Quiet, v -> doSignOut());
    }

    /** Numbered list row: mono index in ink-3, sentence in ink. */
    private void step(LinearLayout p, String n, String s) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(12), 0, dp(12));
        TextView num = Ui.font(new TextView(this, null, 0, R.style.T_Value), R.style.T_Value);
        num.setTextColor(ContextCompat.getColor(this, R.color.ink3));
        num.setText(n);
        row.addView(num, new LinearLayout.LayoutParams(dp(32), -2));
        TextView t = Ui.font(new TextView(this, null, 0, R.style.T_Small), R.style.T_Small);
        t.setTextColor(ContextCompat.getColor(this, R.color.ink));
        t.setText(s);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        p.addView(row);
    }

    /** One log line: time stamp, station, result. */
    private void jobRow(RelayState.Entry e, DateFormat tf) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(40));
        TextView at = Ui.font(new TextView(this, null, 0, R.style.T_Value), R.style.T_Value);
        at.setTextColor(ContextCompat.getColor(this, R.color.ink2));
        at.setText(tf.format(new Date(e.at)));
        row.addView(at);
        TextView st = Ui.font(new TextView(this, null, 0, R.style.T_Value), R.style.T_Value);
        st.setText(e.station);
        st.setSingleLine(true);
        st.setEllipsize(android.text.TextUtils.TruncateAt.END);
        st.setPadding(dp(12), 0, dp(12), 0);
        row.addView(st, new LinearLayout.LayoutParams(0, -2, 1));
        TextView res = Ui.font(new TextView(this, null, 0, R.style.T_Value), R.style.T_Value);
        res.setText(e.ok ? "OK" : "FAILED");
        res.setTextColor(ContextCompat.getColor(this, e.ok ? R.color.ok : R.color.danger));
        row.addView(res);
        if (jobs.getChildCount() > 0) rule(jobs, R.color.rule);
        jobs.addView(row);
        if (!e.ok && e.error != null && !e.error.isEmpty()) {
            TextView err = Ui.font(new TextView(this, null, 0, R.style.T_Small), R.style.T_Small);
            err.setText(e.error);
            err.setPadding(0, 0, 0, dp(8));
            jobs.addView(err);
        }
    }

    // ---- state -> screen ----

    private void render() {
        RelayConfig cfg = store.load();
        boolean signedIn = cfg != null;
        boolean picking = !signedIn && branches != null;
        signIn.setVisibility(!signedIn && !picking ? View.VISIBLE : View.GONE);
        branchPick.setVisibility(picking ? View.VISIBLE : View.GONE);
        running.setVisibility(signedIn ? View.VISIBLE : View.GONE);
        View now = signedIn ? running : picking ? branchPick : signIn;
        if (now != shown) { shown = now; Ui.settle((LinearLayout) now); }
        if (etUrl.getText().length() == 0) etUrl.setText(store.lastUrl());
        if (!signedIn) {
            RelayState.Status s = state.status();
            if (s == RelayState.Status.SIGNED_OUT) msg("Signed out. Sign in again.");
            return;
        }
        RelayState.Status s = state.status();
        String line;
        switch (s) {
            case ONLINE: line = "Connected. Printing for " + cfg.branchName + "."; Ui.chip(tvChip, "ONLINE", R.color.ok); break;
            case OFFLINE: line = "Offline: " + state.detail(); Ui.chip(tvChip, "OFFLINE", R.color.danger); break;
            case CONNECTING: line = "Connecting..."; Ui.chip(tvChip, "CONNECTING", R.color.ink3); break;
            case REPLACED: line = "Stopped: another device took over printing for this branch."; Ui.chip(tvChip, "REPLACED", R.color.danger); break;
            default: line = "Stopped"; Ui.chip(tvChip, "STOPPED", R.color.ink3); break;
        }
        boolean on = s != RelayState.Status.STOPPED && s != RelayState.Status.REPLACED;
        tvStatus.setText(line);
        tvBranchStamp.setText(cfg.branchName.toUpperCase(java.util.Locale.ROOT));
        Ui.roll(tvTotal, String.valueOf(state.total()));
        tvBranch.setText(cfg.branchName);
        tvServer.setText(cfg.serverUrl);
        btnToggle.setText(on ? "Stop" : "Start");
        List<RelayState.Entry> list = state.jobs();
        tvJobCount.setText("[" + String.format(java.util.Locale.ROOT, "%02d", list.size()) + "]");
        jobs.removeAllViews();
        DateFormat tf = DateFormat.getTimeInstance(DateFormat.MEDIUM);
        for (RelayState.Entry e : list) jobRow(e, tf);
        if (list.isEmpty()) {
            TextView none = text(jobs, "No jobs yet", R.style.T_Small);
            none.setPadding(0, dp(12), 0, 0);
        }
    }

    /** Status line under the title; takes no space while empty. */
    private void msg(String m) {
        tvMsg.setText(m);
        tvMsg.setVisibility(m.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void busy(boolean b, String msg) {
        btnSignIn.setEnabled(!b);
        btnStart.setEnabled(!b);
        btnSignIn.setAlpha(b ? 0.4f : 1f);
        btnStart.setAlpha(b ? 0.4f : 1f);
        msg(msg);
    }

    // ---- actions ----

    private void doSignIn() {
        String user = etUser.getText().toString(), pass = etPass.getText().toString();
        if (user.trim().isEmpty() || pass.isEmpty()) {
            msg("Enter your email or phone and password.");
            return;
        }
        busy(true, "Signing in...");
        String rawUrl = etUrl.getText().toString();
        io.execute(() -> {
            try {
                String url = RelayProtocol.normalizeUrl(rawUrl);
                RelayApi api = new RelayApi(url);
                RelayProtocol.Login l = api.login(user, pass);
                List<RelayProtocol.Branch> list = api.branches(l);
                ui.post(() -> {
                    busy(false, "");
                    if (list.isEmpty()) { msg("No branch is available for this account."); return; }
                    login = l;
                    normalizedUrl = url;
                    branches = list;
                    etPass.setText("");
                    ArrayAdapter<RelayProtocol.Branch> ad = new ArrayAdapter<>(this, R.layout.spinner_item, list);
                    ad.setDropDownViewResource(R.layout.spinner_dropdown);
                    spBranch.setAdapter(ad);
                    render();
                });
            } catch (RelayException e) {
                ui.post(() -> busy(false, e.getMessage()));
            }
        });
    }

    private void doStart() {
        RelayProtocol.Branch br = (RelayProtocol.Branch) spBranch.getSelectedItem();
        if (br == null || login == null) return;
        busy(true, "Starting...");
        io.execute(() -> {
            try {
                String[] t = new RelayApi(normalizedUrl).issueRelayToken(login, br.id, Build.MODEL);
                boolean saved = store.save(new RelayConfig(normalizedUrl, br.id, br.name, t[0], t[1]), true);
                ui.post(() -> {
                    busy(false, "");
                    if (!saved) { msg("Couldn't store the sign-in securely on this phone."); return; }
                    login = null; // the session is not kept
                    branches = null;
                    RelayService.start(this);
                    render();
                    askBattery();
                });
            } catch (RelayException e) {
                ui.post(() -> busy(false, e.getMessage()));
            }
        });
    }

    private void doToggle() {
        boolean on = state.status() != RelayState.Status.STOPPED && state.status() != RelayState.Status.REPLACED;
        if (on) {
            store.setEnabled(false);
            stopService(new Intent(this, RelayService.class));
        } else {
            store.setEnabled(true);
            RelayService.start(this);
        }
        ui.postDelayed(this::render, 300);
    }

    private void doSignOut() {
        Intent i = new Intent(this, RelayService.class).setAction(RelayService.ACTION_SIGN_OUT);
        ContextCompat.startForegroundService(this, i);
        msg("Signing out...");
        ui.postDelayed(() -> { msg(""); render(); }, 1200);
    }

    private void askBattery() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "Already allowed to run in the background.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }
}
