package com.thedynamiclinker.yhwh.health;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDate;

/** Keep the parsed preview in memory across rotation, never in the saved-state bundle. */
final class BackupPicker {
    private static final int IMPORT = 311;
    private static final int EXPORT = 312;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Activity activity;
    private AlertDialog dialog;
    private Runnable refresh;
    private int progress;
    private int title;
    private String message;
    private HealthBackup pending;

    BackupPicker(Context context) {
        this.context = context.getApplicationContext();
    }

    void attach(Activity activity, Runnable refresh) {
        this.activity = activity;
        this.refresh = refresh;
        Button action = activity.findViewById(R.id.walk_backup);
        action.setOnClickListener(view -> choose());
        render();
    }

    void detach() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        activity = null;
        refresh = null;
    }

    private void choose() {
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.backup_action)
                .setMessage(R.string.backup_description)
                .setNeutralButton(R.string.backup_export, (d, which) -> pick(EXPORT))
                .setPositiveButton(R.string.backup_import, (d, which) -> pick(IMPORT))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pick(int request) {
        Intent intent = new Intent(request == EXPORT ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");
        if (request == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "yhwh-health-" + LocalDate.now() + ".json");
        try {
            activity.startActivityForResult(intent, request);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            finish(R.string.backup_error, context.getString(R.string.backup_no_picker), null);
        }
    }

    void result(int request, int result, Intent data) {
        if ((request != IMPORT && request != EXPORT) || result != Activity.RESULT_OK || progress != 0) return;
        Uri uri = data == null ? null : data.getData();
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            finish(R.string.backup_error, context.getString(R.string.backup_unavailable), null);
            return;
        }
        run(request == EXPORT ? R.string.backup_writing : R.string.backup_reading, uri, null);
    }

    private void run(int operation, Uri uri, HealthBackup confirmed) {
        clear();
        progress = operation;
        render();
        new Thread(() -> {
            ContentResolver files = context.getContentResolver();
            try {
                if (confirmed != null) {
                    // Apply exactly what was previewed, even if the provider changed the file.
                    String report = confirmed.apply(context);
                    main.post(() -> finish(R.string.backup_imported, report, null));
                } else if (operation == R.string.backup_writing) {
                    try (OutputStream out = files.openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException();
                        HealthBackup.write(context, out);
                    }
                    main.post(() -> finish(R.string.backup_export, context.getString(R.string.backup_saved), null));
                } else {
                    HealthBackup preview;
                    try (InputStream in = files.openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        preview = HealthBackup.read(in);
                    }
                    String summary = preview.summary();
                    main.post(() -> finish(R.string.backup_confirm, summary, preview));
                }
            } catch (IOException | RuntimeException failure) {
                int detail = confirmed != null ? R.string.backup_apply_failed
                        : operation == R.string.backup_writing ? R.string.backup_write_failed : R.string.backup_read_failed;
                main.post(() -> finish(R.string.backup_error, context.getString(detail), null));
            }
        }, "Health backup").start();
    }

    private void finish(int heading, String text, HealthBackup preview) {
        if (progress == R.string.backup_applying) {
            StepWidget.refresh(context);
            if (refresh != null) refresh.run();
        }
        progress = 0;
        title = heading;
        message = text;
        pending = preview;
        render();
    }

    private void clear() {
        title = 0;
        message = null;
        pending = null;
    }

    private void render() {
        if (activity == null) return;
        Button action = activity.findViewById(R.id.walk_backup);
        action.setEnabled(progress == 0);
        action.setText(progress == 0 ? R.string.backup_action : progress);
        if (title == 0) return;

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(title).setMessage(message).setOnCancelListener(d -> clear());
        if (pending == null) {
            builder.setPositiveButton(android.R.string.ok, (d, which) -> clear());
        } else {
            builder.setNegativeButton(android.R.string.cancel, (d, which) -> clear())
                    .setPositiveButton(R.string.backup_import, (d, which) ->
                            run(R.string.backup_applying, null, pending));
        }
        dialog = builder.show();
    }
}
