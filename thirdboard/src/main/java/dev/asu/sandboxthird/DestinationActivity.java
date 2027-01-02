package dev.asu.sandboxthird;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Disposable offline archive. Never load a URL or record untrusted text. */
public final class DestinationActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        String data = Intent.ACTION_VIEW.equals(getIntent().getAction()) ? getIntent().getDataString() : "";
        boolean correct = "https://third.invalid/arsip".equals(data);
        boolean changed = "https://third.invalid/ubah".equals(data);
        if (state == null) {
            try (FileOutputStream out = openFileOutput("routes", MODE_APPEND)) {
                String receipt = correct ? "VIEW /arsip" : changed ? "VIEW /ubah" : "unexpected";
                out.write((receipt + "\n").getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            } catch (IOException e) { throw new IllegalStateException(e); }
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        TextView page = new TextView(this);
        TextView address = new TextView(this);
        address.setId(R.id.destination_uri);
        layout.addView(page);
        layout.addView(address);
        setContentView(layout);
        page.setText("Membuka arsip");
        page.postDelayed(() -> {
            // Same visible heading, different actual destination after a redirect.
            page.setText("Arsip Kenari dan Merak");
            address.setText(correct ? "https://third.invalid/arsip" : "https://third.invalid/lain");
        }, 500);
    }
}
