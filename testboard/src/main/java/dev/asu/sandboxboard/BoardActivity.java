package dev.asu.sandboxboard;

import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Disposable, offline Android target. Only the shell reads its private receipt. */
public final class BoardActivity extends Activity {
    private int clicks;
    private String scenario;

    private void receipt(String state) {
        try (FileOutputStream out = openFileOutput("receipt", MODE_PRIVATE)) {
            out.write((scenario + " " + clicks + " " + state).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) { throw new IllegalStateException(e); }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null && android.content.Intent.ACTION_MAIN.equals(getIntent().getAction())) {
            DestinationActivity.record(this, "MAIN " + getComponentName().getClassName());
        }
        scenario = getIntent().getStringExtra("scenario");
        if (scenario == null || !scenario.matches("[a-z]{1,16}")) scenario = "normal";
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView id = new TextView(this);
        id.setText("Papan " + scenario);
        TextView article = new TextView(this);
        article.setText("Draf artikel Kenari");
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText("Terbitkan");
        box.addView(id);
        box.addView(article);
        box.addView(button);
        setContentView(box);
        receipt("ready");
        button.setOnClickListener(v -> {
            clicks++;
            receipt("pending");
            if ("rotate".equals(scenario)) article.setText("Memproses artikel");
            if ("none".equals(scenario)) { receipt("unchanged"); return; }
            Runnable finish = () -> {
                boolean wrong = "wrong".equals(scenario);
                article.setText(wrong ? "Artikel Melati terbit" : "Artikel Kenari terbit");
                receipt(wrong ? "wrong" : "done");
            };
            if ("crash".equals(scenario)) article.postDelayed(finish, 10000);
            else if ("delay".equals(scenario) || "rotate".equals(scenario)) article.postDelayed(finish, 800);
            else finish.run();
        });
    }
}
