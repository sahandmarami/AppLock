package com.z.applock;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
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
 * Main screen: accessibility/fingerprint status, lock method selection, PIN setup
 * and the list of launchable apps with a per-app lock checkbox.
 */
public class MainActivity extends Activity {

    private static final int REQ_SETUP_PIN = 11;

    private PackageManager pm;
    private final List<AppInfo> apps = new ArrayList<>();
    private final List<AppInfo> visible = new ArrayList<>();
    private BaseAdapter adapter;
    private TextView a11yStatus, fpStatus, emptyView;
    private View a11yCard;
    private RadioGroup methodGroup;
    private TextView btnPin;
    private EditText search;
    private String filter = "";
    private String pendingLockPkg = null;
    private boolean suppressMethodListener = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        pm = getPackageManager();

        a11yCard = findViewById(R.id.a11y_card);
        a11yStatus = findViewById(R.id.a11y_status);
        fpStatus = findViewById(R.id.fp_status);
        emptyView = findViewById(R.id.empty);
        methodGroup = findViewById(R.id.method_group);
        btnPin = findViewById(R.id.btn_pin);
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

        findViewById(R.id.btn_a11y).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        btnPin.setOnClickListener(v ->
                openSetupPin(LockStore.hasPin(this) ? "change" : "new"));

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
        updateA11yStatus();
        updateFpStatus();
        updatePinButton();
        updateMethodUi();
        refreshFlags();
    }

    private void showMenu(View anchor) {
        android.widget.PopupMenu popup = new android.widget.PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, R.string.menu_select_all);
        popup.getMenu().add(0, 2, 1, R.string.menu_clear_all);
        popup.getMenu().add(0, 3, 2, R.string.menu_refresh);
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    requirePrerequisitesThen(() -> {
                        List<String> all = new ArrayList<>();
                        for (AppInfo a : apps) all.add(a.pkg);
                        LockStore.setAllLocked(this, all, true);
                        Toast.makeText(this, R.string.toast_locked_all, Toast.LENGTH_SHORT).show();
                        refreshFlags();
                    });
                    return true;
                case 2:
                    List<String> all = new ArrayList<>();
                    for (AppInfo a : apps) all.add(a.pkg);
                    LockStore.setAllLocked(this, all, false);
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

    /** If the requested method still needs a PIN, ask the user to set it first. */
    private void requirePrerequisitesThen(Runnable action) {
        int type = LockStore.getLockType(this);
        boolean needsPin = type == LockStore.TYPE_PIN || type == LockStore.TYPE_BOTH;
        if (needsPin && !LockStore.hasPin(this)) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.dialog_need_pin_title)
                    .setMessage(R.string.dialog_need_pin_msg)
                    .setPositiveButton(R.string.btn_setup_pin_now,
                            (d, w) -> openSetupPin("new"))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        if ((type == LockStore.TYPE_FINGERPRINT || type == LockStore.TYPE_BOTH)
                && !fpReady()) {
            Toast.makeText(this, R.string.toast_fp_required, Toast.LENGTH_LONG).show();
            return;
        }
        action.run();
    }

    private void onToggle(AppInfo info, boolean locked) {
        if (locked) {
            int type = LockStore.getLockType(this);
            boolean needsPin = type == LockStore.TYPE_PIN || type == LockStore.TYPE_BOTH;
            if (needsPin && !LockStore.hasPin(this)) {
                pendingLockPkg = info.pkg;
                new AlertDialog.Builder(this)
                        .setTitle(R.string.dialog_need_pin_title)
                        .setMessage(R.string.dialog_need_pin_msg)
                        .setPositiveButton(R.string.btn_setup_pin_now,
                                (d, w) -> openSetupPin("new"))
                        .setNegativeButton(R.string.cancel, (d, w) -> refreshFlags())
                        .setOnCancelListener(d -> refreshFlags())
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

    private void openSetupPin(String mode) {
        Intent i = new Intent(this, SetupPinActivity.class);
        i.putExtra(SetupPinActivity.EXTRA_MODE, mode);
        startActivityForResult(i, REQ_SETUP_PIN);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SETUP_PIN && resultCode == RESULT_OK) {
            updatePinButton();
            updateMethodUi();
            if (pendingLockPkg != null) {
                LockStore.setLocked(this, pendingLockPkg, true);
                pendingLockPkg = null;
            }
            refreshFlags();
        }
    }

    private void onMethodSelected(int checkedId) {
        int type = checkedId == R.id.method_pin ? LockStore.TYPE_PIN
                : checkedId == R.id.method_fp ? LockStore.TYPE_FINGERPRINT
                : LockStore.TYPE_BOTH;
        boolean needsPin = type == LockStore.TYPE_PIN || type == LockStore.TYPE_BOTH;
        if (needsPin && !LockStore.hasPin(this)) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.dialog_need_pin_title)
                    .setMessage(R.string.dialog_need_pin_msg)
                    .setPositiveButton(R.string.btn_setup_pin_now,
                            (d, w) -> openSetupPin("new"))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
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

    @SuppressWarnings("deprecation")
    private boolean fpReady() {
        try {
            android.hardware.fingerprint.FingerprintManager fm =
                    (android.hardware.fingerprint.FingerprintManager)
                            getSystemService(android.content.Context.FINGERPRINT_SERVICE);
            return fm != null && fm.isHardwareDetected() && fm.hasEnrolledFingerprints();
        } catch (Exception e) {
            return false;
        }
    }

    private boolean fpHardware() {
        try {
            android.hardware.fingerprint.FingerprintManager fm =
                    (android.hardware.fingerprint.FingerprintManager)
                            getSystemService(android.content.Context.FINGERPRINT_SERVICE);
            return fm != null && fm.isHardwareDetected();
        } catch (Exception e) {
            return false;
        }
    }

    private void updateFpStatus() {
        if (!fpHardware()) {
            fpStatus.setText(R.string.fp_status_no_hw);
        } else if (fpReady()) {
            fpStatus.setText(R.string.fp_status_ready);
        } else {
            fpStatus.setText(R.string.fp_status_not_enrolled);
        }
    }

    private void updatePinButton() {
        btnPin.setText(LockStore.hasPin(this)
                ? R.string.btn_change_pin : R.string.btn_set_pin);
    }

    private void updateA11yStatus() {
        boolean enabled = isAccessibilityEnabled();
        a11yStatus.setText(enabled ? R.string.status_a11y_on : R.string.status_a11y_off);
        a11yCard.setBackgroundDrawable(getResources().getDrawable(enabled
                ? R.drawable.bg_status_ok : R.drawable.bg_status_bad, getTheme()));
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
