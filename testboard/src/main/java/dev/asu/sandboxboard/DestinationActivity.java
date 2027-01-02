package dev.asu.sandboxboard;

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
        boolean linked = Intent.ACTION_VIEW.equals(getIntent().getAction())
                && "https://board.invalid/katalog".equals(getIntent().getDataString());
        boolean correct = Intent.ACTION_VIEW.equals(getIntent().getAction())
                && "https://board.invalid/kenari".equals(getIntent().getDataString());
        if (state == null) record(this, linked ? "VIEW /katalog" : correct ? "VIEW /kenari" : "unexpected");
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
            page.setText(linked ? "Halaman Katalog" : correct ? "Halaman Kenari" : "Tujuan salah");
            if (linked) address.setText("https://board.invalid/katalog");
            if (correct) address.setText("https://board.invalid/kenari");
        }, 600);
    }
}
