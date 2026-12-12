package com.z.applock;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Simplified main screen: one status card with the active access path,
 * lock method + PIN setup, language switch (fa/en) and the app list.
 */
public class MainActivity extends Activity {

    private PackageManager pm;
    private final List<AppInfo> apps = new ArrayList<>();
    private final List<AppInfo> visible = new ArrayList<>();
    private BaseAdapter adapter;
    private TextView statusText, emptyView, btnEnable, btnPin, btnFa, btnEn;
    private View statusDot;
    private RadioGroup methodGroup;
    private EditText search;
    private String filter = "";
    private String pendingLockPkg = null;
    private boolean pinJustRequested = false;
    private boolean suppressMethodListener = false;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        pm = getPackageManager();

        statusText = findViewById(R.id.status_text);
        statusDot = findViewById(R.id.status_dot);
        emptyView = findViewById(R.id.empty);
        btnEnable = findViewById(R.id.btn_enable);
        btnPin = findViewById(R.id.btn_pin);
        btnFa = findViewById(R.id.btn_lang_fa);
        btnEn = findViewById(R.id.btn_lang_en);
        methodGroup = findViewById(R.id.method_group);
        search = findViewById(R.id.search);
        ListView list = findViewById(R.id.list);

        adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return visible.size();
            }

            @Override
            public Object getItem(int position) {
                return visible.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = convertView;
                if (v == null) {
                    v = getLayoutInflater().inflate(R.layout.item_app, parent, false);
                }
                AppInfo info = visible.get(position);
                ImageView icon = v.findViewById(R.id.app_icon);
                TextView label = v.findViewById(R.id.app_label);
                TextView pkg = v.findViewById(R.id.app_pkg);
                CheckBox locked = v.findViewById(R.id.app_locked);
                icon.setImageDrawable(info.icon);
                label.setText(info.label);
                pkg.setText(info.pkg);
                locked.setOnCheckedChangeListener(null);
                locked.setChecked(info.locked);
                locked.setOnCheckedChangeListener((b, isChecked) -> onToggle(info, isChecked));
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            AppInfo info = visible.get(position);
            onToggle(info, !info.locked);
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                filter = s.toString().trim().toLowerCase(Locale.ROOT);
                refilter();
            }
        });

        btnEnable.setOnClickListener(v -> showAccessDialog());
        btnPin.setOnClickListener(v -> openSetupPin());
        btnFa.setOnClickListener(v -> switchLang(false));
        btnEn.setOnClickListener(v -> switchLang(true));
        findViewById(R.id.btn_menu).setOnClickListener(v -> showMenu(v));

        methodGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (suppressMethodListener) return;
            onMethodSelected(checkedId);
        });

        loadApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateLangButtons();
        updateStatus();
        updatePinButton();
        updateMethodUi();
        maybeStartWatcher();
        applyPendingLock();
        refreshFlags();
    }

    // ---- language ----

    private void switchLang(boolean english) {
        String cur = Lang.isEnglish(this) ? Lang.EN : Lang.FA;
        String next = english ? Lang.EN : Lang.FA;
        if (cur.equals(next)) return;
        Lang.set(this, next);
        if (Build.VERSION.SDK_INT < 33) {
            recreate(); // Android 13+ recreates automatically
        }
    }

    private void updateLangButtons() {
        boolean en = Lang.isEnglish(this);
        btnFa.setTypeface(null, en ? android.graphics.Typeface.NORMAL : android.graphics.Typeface.BOLD);
        btnEn.setTypeface(null, en ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        btnFa.setAlpha(en ? 0.55f : 1f);
        btnEn.setAlpha(en ? 1f : 0.55f);
    }

    // ---- access status / permissions ----

    private boolean hasUsageAccess() {
        try {
            android.app.AppOpsManager ao =
                    (android.app.AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = ao.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(), getPackageName());
            return mode == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isAccessibilityEnabled() {
        String flat = getPackageName() + "/" + AppLockService.class.getName();
        String s = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        TextUtils.SimpleStringSplitter sp = new TextUtils.SimpleStringSplitter(':');
        sp.setString(s);
        while (sp.hasNext()) {
            if (sp.next().equalsIgnoreCase(flat)) return true;
        }
        return false;
    }

    private void updateStatus() {
        boolean usage = hasUsageAccess();
        boolean a11y = isAccessibilityEnabled();
        boolean overlay = Settings.canDrawOverlays(this);
        boolean active = usage || a11y;
        statusDot.setBackgroundResource(active ? R.drawable.bg_dot_ok : R.drawable.bg_dot_bad);
        if (a11y && usage) {
            statusText.setText(R.string.status_on_both);
        } else if (usage) {
            statusText.setText(overlay ? R.string.status_on_usage : R.string.status_on_usage_warn);
        } else if (a11y) {
            statusText.setText(R.string.status_on_a11y);
        } else {
            statusText.setText(R.string.status_off);
        }
        btnEnable.setText(R.string.btn_manage);
    }

    private void showAccessDialog() {
        // Samsung One UI hides AlertDialog list items, so options are plain buttons.
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(4), dp(4), dp(4), dp(4));
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(R.string.access_title)
                .setMessage(R.string.access_msg)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .create();
        String[] opts = {
                getString(R.string.access_usage),
                getString(R.string.access_overlay),
                getString(R.string.access_a11y),
                getString(R.string.access_battery)};
        for (int i = 0; i < opts.length; i++) {
            final int which = i;
            TextView b = makeOptionButton(opts[i]);
            b.setOnClickListener(x -> {
                dlg.dismiss();
                if (which == 0) openSettings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                else if (which == 1) openSettings(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                else if (which == 2) openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                else requestIgnoreBatteryOptimization();
            });
            box.addView(b);
        }
        dlg.show();
    }

    private void openSettings(Intent i) {
        try {
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private TextView makeOptionButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(14);
        b.setTextColor(getColor(R.color.text));
        b.setBackgroundResource(R.drawable.bg_search);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setClickable(true);
        b.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void requestIgnoreBatteryOptimization() {
        try {
            PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (power.isIgnoringBatteryOptimizations(getPackageName())) return;
            @SuppressWarnings("BatteryLife")
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private void maybeStartWatcher() {
        if (!hasUsageAccess() || UsageWatcherService.running) return;
        if (Build.VERSION.SDK_INT >= 33) {
            boolean asked = getSharedPreferences("applock_prefs", MODE_PRIVATE)
                    .getBoolean("notif_asked", false);
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED && !asked) {
                getSharedPreferences("applock_prefs", MODE_PRIVATE)
                        .edit().putBoolean("notif_asked", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
            }
        }
        try {
            startForegroundService(new Intent(this, UsageWatcherService.class));
        } catch (Throwable ignored) {
        }
    }

    // ---- PIN setup (plain startActivity; state applied on resume) ----

    private void openSetupPin() {
        try {
            Intent i = new Intent(this, SetupPinActivity.class);
            i.putExtra(SetupPinActivity.EXTRA_MODE,
                    LockStore.hasPin(this) ? "change" : "new");
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, String.valueOf(t), Toast.LENGTH_LONG).show();
        }
    }

    private void applyPendingLock() {
        if (!pinJustRequested) return;
        pinJustRequested = false;
        if (pendingLockPkg != null && LockStore.hasPin(this)) {
            LockStore.setLocked(this, pendingLockPkg, true);
        }
        pendingLockPkg = null;
        refreshFlags();
    }

    // ---- lock method ----

    private void onMethodSelected(int checkedId) {
        int type = checkedId == R.id.method_pin ? LockStore.TYPE_PIN
                : checkedId == R.id.method_fp ? LockStore.TYPE_FINGERPRINT
                : LockStore.TYPE_BOTH;
        boolean needsPin = type == LockStore.TYPE_PIN || type == LockStore.TYPE_BOTH;
        if (needsPin && !LockStore.hasPin(this)) {
            Toast.makeText(this, R.string.dialog_need_pin_msg, Toast.LENGTH_SHORT).show();
            openSetupPin();
            updateMethodUi(); // revert the radio to the stored method
            return;
        }
        if ((type == LockStore.TYPE_FINGERPRINT || type == LockStore.TYPE_BOTH)
                && !fpReady()) {
            Toast.makeText(this, R.string.toast_fp_required, Toast.LENGTH_LONG).show();
            updateMethodUi();
            return;
        }
        LockStore.setLockType(this, type);
    }

    private void updateMethodUi() {
        suppressMethodListener = true;
        int type = LockStore.getLockType(this);
        int id = type == LockStore.TYPE_FINGERPRINT ? R.id.method_fp
                : type == LockStore.TYPE_BOTH ? R.id.method_both : R.id.method_pin;
        ((RadioButton) findViewById(id)).setChecked(true);
        suppressMethodListener = false;
    }

    private void updatePinButton() {
        btnPin.setText(LockStore.hasPin(this)
                ? R.string.btn_change_pin : R.string.btn_set_pin);
    }

    @SuppressWarnings("deprecation")
    private boolean fpReady() {
        try {
            android.hardware.fingerprint.FingerprintManager fm =
                    (android.hardware.fingerprint.FingerprintManager)
                            getSystemService(Context.FINGERPRINT_SERVICE);
            return fm != null && fm.isHardwareDetected() && fm.hasEnrolledFingerprints();
        } catch (Exception e) {
            return false;
        }
    }

    // ---- per-app toggling ----

    private void onToggle(AppInfo info, boolean locked) {
        if (locked) {
            int type = LockStore.getLockType(this);
            boolean needsPin = type == LockStore.TYPE_PIN || type == LockStore.TYPE_BOTH;
            if (needsPin && !LockStore.hasPin(this)) {
                pendingLockPkg = info.pkg;
                pinJustRequested = true;
                new AlertDialog.Builder(this)
                        .setTitle(R.string.dialog_need_pin_title)
                        .setMessage(R.string.dialog_need_pin_msg)
                        .setPositiveButton(R.string.btn_setup_pin_now,
                                (d, w) -> openSetupPin())
                        .setNegativeButton(R.string.cancel, (d, w) -> {
                            pinJustRequested = false;
                            pendingLockPkg = null;
                            refreshFlags();
                        })
                        .setOnCancelListener(d -> {
                            pinJustRequested = false;
                            pendingLockPkg = null;
                            refreshFlags();
                        })
                        .show();
                return;
            }
            if ((type == LockStore.TYPE_FINGERPRINT || type == LockStore.TYPE_BOTH)
                    && !fpReady()) {
                Toast.makeText(this, R.string.toast_fp_required, Toast.LENGTH_LONG).show();
                refreshFlags();
                return;
            }
        }
        LockStore.setLocked(this, info.pkg, locked);
        info.locked = locked;
        adapter.notifyDataSetChanged();
    }

    // ---- menu ----

    private void showMenu(View anchor) {
        android.widget.PopupMenu popup = new android.widget.PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, R.string.menu_select_all);
        popup.getMenu().add(0, 2, 1, R.string.menu_clear_all);
        popup.getMenu().add(0, 3, 2, R.string.menu_refresh);
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    List<String> all = new ArrayList<>();
                    for (AppInfo a : apps) all.add(a.pkg);
                    if (LockStore.getLockType(this) != LockStore.TYPE_FINGERPRINT
                            && !LockStore.hasPin(this)) {
                        new AlertDialog.Builder(this)
                                .setTitle(R.string.dialog_need_pin_title)
                                .setMessage(R.string.dialog_need_pin_msg)
                                .setPositiveButton(R.string.btn_setup_pin_now,
                                        (d, w) -> openSetupPin())
                                .setNegativeButton(R.string.cancel, null)
                                .show();
                        return true;
                    }
                    LockStore.setAllLocked(this, all, true);
                    Toast.makeText(this, R.string.toast_locked_all, Toast.LENGTH_SHORT).show();
                    refreshFlags();
                    return true;
                case 2:
                    List<String> all2 = new ArrayList<>();
                    for (AppInfo a : apps) all2.add(a.pkg);
                    LockStore.setAllLocked(this, all2, false);
                    Toast.makeText(this, R.string.toast_unlocked_all, Toast.LENGTH_SHORT).show();
                    refreshFlags();
                    return true;
                default:
                    loadApps();
                    return true;
            }
        });
        popup.show();
    }

    // ---- app list ----

    private void refreshFlags() {
        for (AppInfo a : apps) a.locked = LockStore.isLocked(this, a.pkg);
        adapter.notifyDataSetChanged();
    }

    private void refilter() {
        visible.clear();
        for (AppInfo a : apps) {
            if (filter.isEmpty()
                    || a.label.toLowerCase(Locale.ROOT).contains(filter)
                    || a.pkg.toLowerCase(Locale.ROOT).contains(filter)) {
                visible.add(a);
            }
        }
        adapter.notifyDataSetChanged();
        emptyView.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void loadApps() {
        final PackageManager pmFinal = pm;
        final String self = getPackageName();
        new Thread(() -> {
            List<AppInfo> loaded = new ArrayList<>();
            try {
                List<ApplicationInfo> installed =
                        pmFinal.getInstalledApplications(0);
                Collator collator = Collator.getInstance(Locale.getDefault());
                for (ApplicationInfo info : installed) {
                    if (self.equals(info.packageName)) continue;
                    if (pmFinal.getLaunchIntentForPackage(info.packageName) == null) continue;
                    AppInfo a = new AppInfo(info.packageName);
                    a.label = String.valueOf(pmFinal.getApplicationLabel(info));
                    try {
                        a.icon = info.loadIcon(pmFinal);
                    } catch (Exception e) {
                        a.icon = pmFinal.getDefaultActivityIcon();
                    }
                    a.locked = LockStore.isLocked(MainActivity.this, info.packageName);
                    loaded.add(a);
                }
                loaded.sort((x, y) -> collator.compare(x.label, y.label));
            } catch (Exception ignored) {
            }
            final List<AppInfo> result = loaded;
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(result);
                refilter();
                refreshFlags();
            });
        }, "app-list-loader").start();
    }
}
