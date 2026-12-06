package app.cncallguard;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class DialerActivity extends Activity {
    private String number = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        number = readNumber(getIntent());
        setContentView(createContent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        number = readNumber(intent);
        setContentView(createContent());
    }

    private LinearLayout createContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(28), dp(72), dp(28), dp(36));
        root.setBackgroundColor(color(0xFFF6F5FA));

        TextView title = text("拨号", 34, 0xFF111111, Typeface.BOLD);
        root.addView(title);

        TextView value = text(number.isEmpty() ? "未提供号码" : number, 30, 0xFF1F2024, Typeface.BOLD);
        value.setGravity(Gravity.CENTER);
        value.setPadding(0, dp(40), 0, dp(32));
        root.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        Button dialButton = new Button(this);
        dialButton.setText("打开系统拨号器");
        dialButton.setAllCaps(false);
        dialButton.setEnabled(!number.isEmpty());
        dialButton.setOnClickListener(v -> openSystemDialer());
        root.addView(dialButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        Button homeButton = new Button(this);
        homeButton.setText("打开 CN Call Guard");
        homeButton.setAllCaps(false);
        homeButton.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)));
        root.addView(homeButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return root;
    }

    private void openSystemDialer() {
        if (number.isEmpty()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)));
        try {
            startActivity(intent);
        } catch (RuntimeException exception) {
            Toast.makeText(this, "打开系统拨号器失败：" + exception.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String readNumber(Intent intent) {
        if (intent == null || intent.getData() == null) {
            return "";
        }
        String part = intent.getData().getSchemeSpecificPart();
        return part == null ? "" : part.trim();
    }

    private TextView text(String value, int sp, int argb, int style) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color(argb));
        view.setTypeface(Typeface.DEFAULT, style);
        view.setIncludeFontPadding(true);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int color(int argb) {
        return Color.argb(
                (argb >> 24) & 0xFF,
                (argb >> 16) & 0xFF,
                (argb >> 8) & 0xFF,
                argb & 0xFF
        );
    }
}
