package com.example.roomclimate.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.example.roomclimate.R;

/** Вспомогательный класс стилей и UI-элементов экрана графиков. */
final class HistoryUi {

    private final Context context;

    final int bg;
    final int dark;
    final int gray;
    final int green;
    final int soft;
    final int error;
    final int actionBg;
    final int dividerColor;
    final int hintColor = 0xFF5C6D60;

    HistoryUi(Context context) {
        this.context = context;
        this.bg = ContextCompat.getColor(context, R.color.bg_default);
        this.dark = ContextCompat.getColor(context, R.color.dark_text);
        this.gray = ContextCompat.getColor(context, R.color.gray_text);
        this.green = ContextCompat.getColor(context, R.color.green_primary);
        this.soft = ContextCompat.getColor(context, R.color.green_light);
        this.error = ContextCompat.getColor(context, R.color.alert_text);
        this.actionBg = ContextCompat.getColor(context, R.color.green_card);
        this.dividerColor = ContextCompat.getColor(context, R.color.gray_light);
    }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    GradientDrawable background(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    TextView text(String label, int sizeSp, int color) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    void add(LinearLayout parent, View child, int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = dp(topMarginDp);
        parent.addView(child, params);
    }

    TextView action(String label, Runnable onClick) {
        TextView view = text(label, 14, green);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(12), dp(12), dp(12), dp(12));
        view.setBackground(background(actionBg, 12));
        view.setOnClickListener(v -> onClick.run());
        return view;
    }
}