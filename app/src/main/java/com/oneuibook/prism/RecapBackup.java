package com.oneuibook.prism;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Saves the listening log to Downloads as one JSON file, and merges such a file back in. */
final class RecapBackup {
    private RecapBackup() {}

    static final int REQ_IMPORT = 79;

    static void export(MainActivity m) {
        Spotify.IO.execute(() -> {
            String name = "nowandthen-listening-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".json";
            Uri uri = null;
            String err = null;
            try {
                byte[] data = Listen.exportAll(m).toString().getBytes(StandardCharsets.UTF_8);
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/");
                uri = m.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri != null) try (OutputStream os = m.getContentResolver().openOutputStream(uri)) { os.write(data); }
            } catch (Exception e) {
                err = String.valueOf(e);
            }
            final Uri saved = uri;
            final String error = err;
            m.runOnUiThread(() -> {
                if (m.isFinishing()) return;
                if (saved == null) {
                    Toast.makeText(m, m.getString(R.string.backup_failed, error == null ? "" : error), Toast.LENGTH_LONG).show();
                    return;
                }
                new AlertDialog.Builder(m)
                        .setTitle(R.string.backup_saved_title)
                        .setMessage(m.getString(R.string.diag_saved_msg, name))
                        .setPositiveButton(R.string.diag_share, (d, w) -> {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("application/json");
                            i.putExtra(Intent.EXTRA_STREAM, saved);
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            m.startActivity(Intent.createChooser(i, name));
                        })
                        .setNegativeButton(android.R.string.ok, null)
                        .show();
            });
        });
    }

    @SuppressWarnings("deprecation")
    static void pickImport(MainActivity m) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try { m.startActivityForResult(i, REQ_IMPORT); } catch (Exception e) { Toast.makeText(m, R.string.action_failed, Toast.LENGTH_SHORT).show(); }
    }

    static void onPicked(MainActivity m, Uri uri) {
        Spotify.IO.execute(() -> {
            int added = -1;
            String err = null;
            try (InputStream in = m.getContentResolver().openInputStream(uri)) {
                added = Listen.importAll(m, new JSONObject(Spotify.read(in)));
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            final int n = added;
            final String error = err;
            m.runOnUiThread(() -> Toast.makeText(m, n >= 0 ? m.getString(R.string.backup_imported, n)
                    : m.getString(R.string.backup_import_failed, error), Toast.LENGTH_LONG).show());
        });
    }
}
