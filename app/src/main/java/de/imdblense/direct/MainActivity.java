package de.imdblense.direct;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;

public final class MainActivity extends Activity {
    private TextView message;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.rgb(15,18,24));
        TextView title = new TextView(this);
        title.setText("Lense  /  HBO Max");
        title.setTextSize(34);
        title.setTextColor(Color.rgb(95,236,163));
        root.addView(title);
        message = new TextView(this);
        message.setTextSize(18);
        message.setGravity(Gravity.CENTER);
        message.setPadding(32,32,32,40);
        root.addView(message);
        Button action = new Button(this);
        boolean active = ScanService.active;
        action.setText(active ? "Einblendung beenden" : "Erkennung starten");
        action.setOnClickListener(v -> {
            if (active) {
                stopService(new Intent(this, ScanService.class));
                finish();
            } else {
                MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
                try { startActivityForResult(manager.createScreenCaptureIntent(), 1); }
                catch (RuntimeException e) { message.setText("Fire OS unterstützt die Bildschirmfreigabe hier nicht."); }
            }
        });
        root.addView(action);
        TextView credits = new TextView(this);
        credits.setPadding(0,40,0,0);
        credits.setGravity(Gravity.CENTER);
        credits.setText("Filmdaten von TMDB  ·  IMDb-Werte über OMDb  ·  Titel unlesbarer Cover über Gemini\nThis product uses the TMDB API but is not endorsed or certified by TMDB.");
        root.addView(credits);
        setContentView(root);
        message.setText(active ? "Die Erkennung läuft. Zurück führt wieder zu HBO Max."
            : "Die Bildschirmfreigabe gilt für den ganzen Stick. Lense liest HBO-Cover lokal.\nGelesene Titel und IDs gehen an TMDB und OMDb, unlesbare Cover als Bild an Gemini.\nZum Beenden diese App erneut öffnen.");
        action.requestFocus();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) {
            message.setText("Bildschirmfreigabe abgebrochen.");
            return;
        }
        startService(new Intent(this, ScanService.class).putExtra("consent", data));
        Intent launch = getPackageManager().getLeanbackLaunchIntentForPackage("com.hbo.hbonow");
        if (launch != null) startActivity(launch);
        finish();
    }
}
