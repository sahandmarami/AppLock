package com.z.applock;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

/** Shown instead of a crash dialog: displays the actual exception text. */
public class CrashActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_crash);
        String trace = getIntent() != null ? getIntent().getStringExtra("trace") : null;
        if (trace == null || trace.isEmpty()) {
            try {
                trace = new String(java.nio.file.Files.readAllBytes(
                        new java.io.File(getFilesDir(), "crash.txt").toPath()), "UTF-8");
            } catch (Exception e) {
                trace = String.valueOf(e);
            }
        }
        TextView tv = findViewById(R.id.crash_trace);
        tv.setText(trace);
        findViewById(R.id.btn_restart).setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
            finish();
        });
        findViewById(R.id.btn_close).setOnClickListener((View v) -> {
            android.os.Process.killProcess(android.os.Process.myPid());
        });
    }
}
