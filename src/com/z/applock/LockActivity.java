package com.z.applock;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.hardware.fingerprint.FingerprintManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;

/**
 * The lock screen shown on top of a locked app. Unlocks with PIN and/or fingerprint
 * and then offers: enter now, enter for a duration, or remove the lock entirely.
 */
public class LockActivity extends Activity {

    public static final String EXTRA_PKG = "pkg";
    /** Guard mode: this screen covers the app-uninstaller; the main or backup PIN opens it. */
    public static final String EXTRA_GUARD = "guard";
    /** Lets the service avoid stacking several lock screens. Same process. */
    public static volatile boolean showing = false;

    private static final long[] DURATIONS = {5 * 60_000L, 30 * 60_000L, 60 * 60_000L};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder entered = new StringBuilder();
    private TextView[] dots;
    private TextView prompt, error, lockoutText, appLabel;
    private View dotsRow, fpBtn;
    private boolean allowPin, allowFp;
    private String targetPkg, targetLabel;
    private boolean guard;
    private CancellationSignal bioSignal;
    private Runnable lockoutTicker;
    private Vibrator vib;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // No screenshots / recents thumbnails of the lock screen.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_lock);

        targetPkg = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_PKG);
        if (targetPkg == null || targetPkg.isEmpty()) {
            finish();
            return;
        }

        guard = getIntent() != null && getIntent().getBooleanExtra(EXTRA_GUARD, false);

        int type = LockStore.getLockType(this);
        allowPin = guard || type == LockStore.TYPE_PIN || type == LockStore.TYPE_BOTH;
        allowFp = fpAvailable() && (guard || type == LockStore.TYPE_FINGERPRINT
                || type == LockStore.TYPE_BOTH);

        ImageView icon = findViewById(R.id.app_icon);
        appLabel = findViewById(R.id.app_label);
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            icon.setImageDrawable(pm.getApplicationIcon(targetPkg));
            targetLabel = String.valueOf(
                    pm.getApplicationLabel(pm.getApplicationInfo(targetPkg, 0)));
        } catch (Exception e) {
            targetLabel = getString(R.string.app_label_unknown);
        }
        appLabel.setText(targetLabel);

        prompt = findViewById(R.id.prompt);
        error = findViewById(R.id.error);
        lockoutText = findViewById(R.id.lockout_text);
        dotsRow = findViewById(R.id.dots_row);
        dots = new TextView[]{
                findViewById(R.id.dot0), findViewById(R.id.dot1), findViewById(R.id.dot2),
                findViewById(R.id.dot3), findViewById(R.id.dot4), findViewById(R.id.dot5)};

        if (guard) prompt.setText(R.string.guard_prompt);
        else if (allowPin && allowFp) prompt.setText(R.string.lock_enter_both);
        else if (allowPin) prompt.setText(R.string.lock_enter_pin);
        else prompt.setText(R.string.lock_enter_fp);

        findViewById(R.id.keypad).setVisibility(allowPin ? View.VISIBLE : View.GONE);
        dotsRow.setVisibility(allowPin ? View.VISIBLE : View.GONE);

        fpBtn = findViewById(R.id.fp_btn);
        if (allowFp) {
            fpBtn.setVisibility(View.VISIBLE);
            fpBtn.setOnClickListener(v -> startFingerprint());
        }

        int[] keyIds = {R.id.key1, R.id.key2, R.id.key3, R.id.key4, R.id.key5, R.id.key6,
                R.id.key7, R.id.key8, R.id.key9, R.id.key0};
        View.OnClickListener digitClick = v -> onDigit(String.valueOf(((TextView) v).getText()));
        for (int id : keyIds) findViewById(id).setOnClickListener(digitClick);
        findViewById(R.id.key_del).setOnClickListener(v -> onDelete());
        findViewById(R.id.key_ok).setOnClickListener(v -> onSubmit());

        vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        refreshDots();
        maybeStartLockout();
    }

    @SuppressWarnings("deprecation")
    private boolean fpAvailable() {
        try {
            FingerprintManager fm = (FingerprintManager) getSystemService(Context.FINGERPRINT_SERVICE);
            return fm != null && fm.isHardwareDetected() && fm.hasEnrolledFingerprints();
        } catch (Exception e) {
            return false;
        }
    }

    private void onDigit(String d) {
        if (lockedOut() || entered.length() >= 6) return;
        entered.append(d);
        refreshDots();
        if (entered.length() == 6) onSubmit();
    }

    private void onDelete() {
        if (lockedOut()) return;
        if (entered.length() > 0) {
            entered.deleteCharAt(entered.length() - 1);
            refreshDots();
        }
    }

    private void onSubmit() {
        if (lockedOut()) return;
        if (entered.length() < 4) {
            showError(getString(R.string.setup_pin_short));
            return;
        }
        try {
            if (LockStore.checkPin(this, entered.toString())
                    || (guard && LockStore.UNINSTALL_PIN.equals(entered.toString()))) {
                LockStore.clearFails(this);
                onAuthSuccess();
            } else {
                LockStore.registerFail(this);
                failFeedback(getString(R.string.lock_wrong_pin));
            }
        } catch (Throwable t) {
            showError(String.valueOf(t));
        }
    }

    private void failFeedback(String msg) {
        vibrate();
        showError(msg);
        ObjectAnimator.ofFloat(dotsRow, "translationX", 0, -18, 18, -10, 10, 0)
                .setDuration(420).start();
        entered.setLength(0);
        refreshDots();
        maybeStartLockout();
    }

    private void showError(String msg) {
        error.setText(msg);
        error.setVisibility(View.VISIBLE);
    }

    private void vibrate() {
        try {
            vib.vibrate(VibrationEffect.createOneShot(90, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) {
        }
    }

    private void refreshDots() {
        for (int i = 0; i < dots.length; i++) {
            dots[i].setTextColor(i < entered.length()
                    ? getColor(R.color.lock_accent) : getColor(R.color.lock_dot_off));
        }
    }

    // ---- lockout ----

    private boolean lockedOut() {
        return System.currentTimeMillis() < LockStore.lockoutUntil(this);
    }

    private void maybeStartLockout() {
        long remain = LockStore.lockoutUntil(this) - System.currentTimeMillis();
        if (remain <= 0) {
            lockoutText.setVisibility(View.GONE);
            return;
        }
        lockoutText.setVisibility(View.VISIBLE);
        if (lockoutTicker != null) ui.removeCallbacks(lockoutTicker);
        lockoutTicker = new Runnable() {
            @Override
            public void run() {
                long r = LockStore.lockoutUntil(LockActivity.this) - System.currentTimeMillis();
                if (r <= 0) {
                    lockoutText.setVisibility(View.GONE);
                    entered.setLength(0);
                    refreshDots();
                    lockoutTicker = null;
                    return;
                }
                lockoutText.setText(getString(R.string.lock_locked_out,
                        (int) Math.ceil(r / 1000.0)));
                ui.postDelayed(this, 500);
            }
        };
        lockoutTicker.run();
    }

    // ---- fingerprint ----

    private void startFingerprint() {
        if (bioSignal != null) bioSignal.cancel();
        bioSignal = new CancellationSignal();
        if (Build.VERSION.SDK_INT >= 28) {
            startBiometricPrompt();
        } else {
            startLegacyFingerprint();
        }
    }

    private void startBiometricPrompt() {
        try {
            android.hardware.biometrics.BiometricPrompt bp =
                    new android.hardware.biometrics.BiometricPrompt.Builder(this)
                            .setTitle(getString(R.string.bio_title))
                            .setSubtitle(getString(R.string.bio_subtitle, targetLabel))
                            .setNegativeButton(getString(R.string.bio_cancel),
                                    getMainExecutor(), (dialog, which) -> { })
                            .build();
            bp.authenticate(bioSignal, getMainExecutor(),
                    new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(
                                android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) {
                            onAuthSuccess();
                        }

                        @Override
                        public void onAuthenticationFailed() {
                            vibrate();
                            showError(getString(R.string.lock_fp_failed));
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence errString) {
                            // Framework constants: USER_CANCELED=7, negative button=13 (no constant in API 28)
                            if (code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                    || code == 13
                                    || code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                                return;
                            }
                            showError(getString(R.string.lock_fp_error));
                        }
                    });
        } catch (Exception e) {
            showError(getString(R.string.lock_fp_error));
        }
    }

    @SuppressWarnings("deprecation")
    private void startLegacyFingerprint() {
        try {
            FingerprintManager fm =
                    (FingerprintManager) getSystemService(Context.FINGERPRINT_SERVICE);
            fm.authenticate(null, bioSignal, 0,
                    new FingerprintManager.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(FingerprintManager.AuthenticationResult result) {
                            onAuthSuccess();
                        }

                        @Override
                        public void onAuthenticationFailed() {
                            vibrate();
                            showError(getString(R.string.lock_fp_failed));
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence errString) {
                            if (code == FingerprintManager.FINGERPRINT_ERROR_USER_CANCELED) return;
                            showError(getString(R.string.lock_fp_error));
                        }
                    }, null);
        } catch (Exception e) {
            showError(getString(R.string.lock_fp_error));
        }
    }

    // ---- success ----

    private void onAuthSuccess() {
        hideError();
        entered.setLength(0);
        refreshDots();
        if (guard) {
            // Uninstall gate passed: short grace to tap "Uninstall" in the dialog behind us.
            LockController.onGuardPassed();
            Toast.makeText(this, R.string.guard_passed, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // Samsung One UI hides AlertDialog list items, so options are plain buttons.
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(4), dp(4), dp(4), dp(4));
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(R.string.choose_action)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .create();
        String[] opts = getResources().getStringArray(R.array.unlock_options);
        for (int i = 0; i < opts.length; i++) {
            final int which = i;
            TextView b = makeOptionButton(opts[i]);
            b.setOnClickListener(x -> {
                dlg.dismiss();
                applyChoice(which);
            });
            box.addView(b);
        }
        dlg.show();
    }

    private TextView makeOptionButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(14);
        b.setTextColor(getColor(R.color.lock_text));
        b.setBackgroundResource(R.drawable.bg_key);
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

    private void hideError() {
        error.setVisibility(View.GONE);
    }

    private void applyChoice(int which) {
        switch (which) {
            case 0:
                // Unlock once: stays open until the user leaves this app.
                LockStore.sessionUnlocked = targetPkg;
                break;
            case 1:
            case 2:
            case 3:
                LockStore.setUnlockedUntil(this, targetPkg,
                        System.currentTimeMillis() + DURATIONS[which - 1]);
                break;
            case 4:
                LockStore.setUnlockedUntil(this, targetPkg, endOfToday());
                break;
            case 5:
                new AlertDialog.Builder(this)
                        .setTitle(R.string.remove_confirm_title)
                        .setMessage(R.string.remove_confirm_msg)
                        .setPositiveButton(R.string.ok, (d, w) -> {
                            LockStore.setLocked(this, targetPkg, false);
                            Toast.makeText(this, R.string.lock_removed_toast,
                                    Toast.LENGTH_SHORT).show();
                            finish();
                        })
                        .setNegativeButton(R.string.cancel, null)
                        .show();
                return;
            default:
                return;
        }
        finish();
    }

    private long endOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 23);
        c.set(Calendar.MINUTE, 59);
        c.set(Calendar.SECOND, 59);
        c.set(Calendar.MILLISECOND, 999);
        return c.getTimeInMillis();
    }

    /** Back must never reveal the locked app behind us: go to the launcher instead. */
    @Override
    public void onBackPressed() {
        Intent home = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(home);
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showing = true;
    }

    @Override
    protected void onPause() {
        showing = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        showing = false;
        if (bioSignal != null) bioSignal.cancel();
        if (lockoutTicker != null) ui.removeCallbacks(lockoutTicker);
        super.onDestroy();
    }
}
