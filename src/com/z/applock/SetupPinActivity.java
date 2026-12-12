package com.z.applock;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/** Set or change the numeric PIN (4-6 digits) with verify/confirm stages. */
public class SetupPinActivity extends Activity {

    public static final String EXTRA_MODE = "mode"; // "new" | "change"

    private static final int STAGE_VERIFY = 0;
    private static final int STAGE_NEW = 1;
    private static final int STAGE_CONFIRM = 2;

    private final StringBuilder entered = new StringBuilder();
    private TextView[] dots;
    private TextView title, error;
    private View dotsRow;
    private int stage = STAGE_NEW;
    private String firstEntry;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setup_pin);

        dots = new TextView[]{
                findViewById(R.id.dot0), findViewById(R.id.dot1), findViewById(R.id.dot2),
                findViewById(R.id.dot3), findViewById(R.id.dot4), findViewById(R.id.dot5)};
        title = findViewById(R.id.setup_title);
        error = findViewById(R.id.setup_error);
        dotsRow = findViewById(R.id.dots_row);

        int[] keyIds = {R.id.key1, R.id.key2, R.id.key3, R.id.key4, R.id.key5, R.id.key6,
                R.id.key7, R.id.key8, R.id.key9, R.id.key0};
        View.OnClickListener digitClick = v -> onDigit(String.valueOf(((TextView) v).getText()));
        for (int id : keyIds) findViewById(id).setOnClickListener(digitClick);
        findViewById(R.id.key_del).setOnClickListener(v -> {
            if (entered.length() > 0) {
                entered.deleteCharAt(entered.length() - 1);
                refreshDots();
            }
        });
        findViewById(R.id.key_ok).setOnClickListener(v -> onSubmit());
        findViewById(R.id.btn_cancel).setOnClickListener(v -> finish());

        boolean change = "change".equals(getIntent() != null ? getIntent().getStringExtra(EXTRA_MODE) : null);
        // Never ask the old PIN first: the owner is already inside AppLock.
        stage = STAGE_NEW;
        View removeBtn = findViewById(R.id.btn_remove_pin);
        if (change && LockStore.hasPin(this)) {
            removeBtn.setVisibility(View.VISIBLE);
            removeBtn.setOnClickListener(v -> removePin());
        }
        applyStage();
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

    private void removePin() {
        int type = LockStore.getLockType(this);
        if (type != LockStore.TYPE_FINGERPRINT) {
            if (fpReady()) {
                LockStore.setLockType(this, LockStore.TYPE_FINGERPRINT);
            } else {
                Toast.makeText(this, R.string.toast_fp_required, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
        }
        LockStore.clearPin(this);
        Toast.makeText(this, R.string.setup_pin_removed, Toast.LENGTH_SHORT).show();
        finish();
    }

    private void applyStage() {
        error.setVisibility(View.GONE);
        entered.setLength(0);
        refreshDots();
        switch (stage) {
            case STAGE_VERIFY:
                title.setText(R.string.setup_verify_title);
                break;
            case STAGE_NEW:
                title.setText(R.string.setup_new_title);
                break;
            default:
                title.setText(R.string.setup_confirm_title);
        }
    }

    private void onDigit(String d) {
        if (entered.length() >= 6) return;
        entered.append(d);
        refreshDots();
        if (entered.length() == 6) onSubmit();
    }

    private void onSubmit() {
        if (entered.length() < 4) {
            showError(getString(R.string.setup_pin_short));
            return;
        }
        String v = entered.toString();
        switch (stage) {
            case STAGE_VERIFY:
                if (LockStore.checkPin(this, v)) {
                    stage = STAGE_NEW;
                    applyStage();
                } else {
                    showError(getString(R.string.setup_wrong_current));
                }
                break;
            case STAGE_NEW:
                firstEntry = v;
                stage = STAGE_CONFIRM;
                applyStage();
                break;
            default:
                if (v.equals(firstEntry)) {
                    LockStore.setPin(this, v);
                    Toast.makeText(this, R.string.pin_saved, Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    showError(getString(R.string.setup_pin_mismatch));
                    stage = STAGE_NEW;
                    firstEntry = null;
                    title.setText(R.string.setup_new_title);
                    entered.setLength(0);
                    refreshDots();
                    ObjectAnimator.ofFloat(dotsRow, "translationX", 0, -18, 18, -10, 10, 0)
                            .setDuration(420).start();
                }
        }
    }

    private void showError(String msg) {
        error.setText(msg);
        error.setVisibility(View.VISIBLE);
    }

    private void refreshDots() {
        for (int i = 0; i < dots.length; i++) {
            dots[i].setTextColor(i < entered.length()
                    ? getColor(R.color.lock_accent) : getColor(R.color.lock_dot_off));
        }
    }
}
