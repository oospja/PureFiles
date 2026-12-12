package com.purefiles.explorer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.widget.TextView;
import java.io.*;
import java.nio.charset.StandardCharsets;

// Standalone test APK process without storage access or the target app's Kotlin runtime.
public final class DocumentProbeActivity extends Activity {
    private static final String AUTHORITY = "com.purefiles.explorer.documents";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                    DocumentsContract.buildDocumentUri(AUTHORITY, "downloads")), 1);
        }
    }

    @Override public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (data == null || data.getData() == null) { finish(); return; }
        TextView label = new TextView(this);
        setContentView(label);
        new Thread(() -> {
            String status = verify(data.getData());
            runOnUiThread(() -> label.setText(status));
        }).start();
    }

    private String verify(Uri uri) {
        try {
            if (!AUTHORITY.equals(uri.getAuthority()) ||
                !DocumentsContract.getDocumentId(uri).endsWith("/pf7-selected.txt")) return "PF7 wrong source";
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                byte[] bytes = new byte[8];
                new DataInputStream(input).readFully(bytes);
                if (!"pf7-read".equals(new String(bytes, StandardCharsets.UTF_8))) return "PF7 unexpected content";
            }
            if (!denied(uri, "rw")) return "PF7 write allowed";
            String neighbor = getIntent().getStringExtra("neighbor");
            if (neighbor == null || !neighbor.endsWith("/pf7-neighbor.txt") ||
                !denied(DocumentsContract.buildDocumentUri(AUTHORITY, neighbor), "r")) return "PF7 sibling failed";
            return "PF7 READ OK / WRITE DENIED / SIBLING DENIED";
        } catch (Exception e) { return "PF7 FAILED " + e.getClass().getSimpleName(); }
    }

    private boolean denied(Uri uri, String mode) throws IOException {
        try (ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(uri, mode)) {
            return false;
        } catch (SecurityException | FileNotFoundException expected) { return true; }
    }
}
