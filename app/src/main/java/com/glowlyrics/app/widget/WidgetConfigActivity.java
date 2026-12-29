package com.glowlyrics.app.widget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.ui.Ui;

/** Widget placement config: pick a background style. */
public class WidgetConfigActivity extends Activity {
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private final Button[] options = new Button[4];
    private int selected;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);
        setResult(RESULT_CANCELED);

        Intent intent = getIntent();
        Bundle extras = intent.getExtras();
        if (extras != null) {
            widgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(Ui.dp(this, 24), Ui.dp(this, 36), Ui.dp(this, 24), Ui.dp(this, 24));
        root.setBackgroundColor(0xFF0B0B10);

        TextView title = new TextView(this);
        title.setText("Widget style");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(22);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(title);
        TextView sub = new TextView(this);
        sub.setText("How should the lyrics widget look on your home screen?");
        sub.setTextColor(0xFF9A9AB0);
        sub.setTextSize(14);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Ui.dp(this, 8);
        subLp.bottomMargin = Ui.dp(this, 22);
        root.addView(sub, subLp);

        String[] names = {"Transparent", "Dark glass", "Gradient", "My theme gradient"};
        selected = Settings.widgetBg();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button btn = new Button(this);
            btn.setText(names[i]);
            btn.setAllCaps(false);
            btn.setTextSize(16);
            btn.setOnClickListener(v -> {
                selected = idx;
                refreshSelection();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(this, 10);
            root.addView(btn, lp);
            options[i] = btn;
        }
        refreshSelection();

        Button done = new Button(this);
        done.setText("Add widget");
        done.setAllCaps(false);
        done.setTextSize(16);
        done.setOnClickListener(v -> {
            Settings.setWidgetBg(selected);
            LyricsWidgetProvider.updateAll(WidgetConfigActivity.this);
            Intent result = new Intent();
            result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
            setResult(RESULT_OK, result);
            finish();
        });
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        doneLp.topMargin = Ui.dp(this, 12);
        root.addView(done, doneLp);

        setContentView(root);
    }

    private void refreshSelection() {
        for (int i = 0; i < options.length; i++) {
            options[i].setText((i == selected ? "●  " : "○  ") + options[i].getText().toString().replaceFirst("^[●○]\\s{2}", ""));
            options[i].setTextColor(i == selected ? 0xFFFFFFFF : 0xFFB8B8C8);
            options[i].setBackgroundColor(i == selected ? 0xFF2A2A3D : 0xFF17171F);
        }
    }
}
