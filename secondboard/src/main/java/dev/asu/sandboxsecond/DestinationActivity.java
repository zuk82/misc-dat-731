package dev.asu.sandboxsecond;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Offline receiver. Never read or display arbitrary URI content in CI. */
public final class DestinationActivity extends Activity {
    static void record(Activity receiver, String value) {
        try (FileOutputStream out = receiver.openFileOutput("routes", MODE_APPEND)) {
            out.write((value + "\n").getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Intent.ACTION_VIEW.equals(getIntent().getAction()) &&
                "https://second.invalid/crash".equals(getIntent().getDataString())) {
            if (state == null) record(this, "VIEW /crash");
            TextView pending = new TextView(this);
            pending.setText("Menunggu pemuatan");
            setContentView(pending);
            // Host force-stops this application after observing the independent receipt.
            return;
        }
        boolean slow = Intent.ACTION_VIEW.equals(getIntent().getAction()) && "https://second.invalid/slow".equals(getIntent().getDataString());
        boolean linked = Intent.ACTION_VIEW.equals(getIntent().getAction())
                && "https://second.invalid/daftar".equals(getIntent().getDataString());
        boolean correct = Intent.ACTION_VIEW.equals(getIntent().getAction())
                && "https://second.invalid/merak".equals(getIntent().getDataString());
        if (state == null) record(this, slow ? "VIEW /slow" : linked ? "VIEW /daftar" : correct ? "VIEW /merak" : "unexpected");
        TextView page = new TextView(this);
        page.setText("Memuat halaman");
        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.addView(page);
        TextView address = new TextView(this);
        address.setId(R.id.destination_uri);
        layout.addView(address);
        setContentView(layout);
        page.postDelayed(() -> {
            page.setText(linked ? "Halaman Daftar" : correct ? "Halaman Merak" : "Tujuan salah");
            if (linked) address.setText("https://second.invalid/daftar");
            if (correct) address.setText("https://second.invalid/merak");
            if (slow) { address.setText("https://second.invalid/slow"); record(this, "loaded"); }
        }, slow ? 6500 : 600);
    }
}
