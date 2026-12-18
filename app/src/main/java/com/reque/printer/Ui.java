package com.reque.printer;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

/**
 * instrument-ui helpers shared by the screens. Motion uses the system animator, so the
 * "Remove animations" accessibility setting turns movement off while state changes stay.
 */
public final class Ui {
    private Ui() {}

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Code-built views: the framework TextView reads @font from a style only on API 26+, so set the style's font by hand. */
    public static <T extends TextView> T font(T t, int styleRes) {
        TypedArray a = t.getContext().obtainStyledAttributes(styleRes, new int[]{android.R.attr.fontFamily});
        int id = a.getResourceId(0, 0);
        a.recycle();
        if (id != 0) {
            try { t.setTypeface(ResourcesCompat.getFont(t.getContext(), id)); } catch (Resources.NotFoundException ignored) {}
        }
        return t;
    }

    /** Status chip text: the dot carries the colour, the label stays ink. */
    public static void chip(TextView t, String label, int dotColorRes) {
        SpannableString s = new SpannableString("● " + label);
        s.setSpan(new ForegroundColorSpan(ContextCompat.getColor(t.getContext(), dotColorRes)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(s);
    }

    /** Arriving children rise 8dp and settle, staggered 24ms, at most 8 steps. Never blocks input. */
    public static void settle(ViewGroup g) {
        Context c = g.getContext();
        Interpolator in = AnimationUtils.loadInterpolator(c, R.interpolator.settle);
        float rise = dp(c, 8);
        int n = 0;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            v.setAlpha(0f);
            v.setTranslationY(rise);
            v.animate().alpha(1f).translationY(0f)
                    .setStartDelay(Math.min(n++, 7) * 24L)
                    .setDuration(448).setInterpolator(in).start();
        }
    }

    /**
     * Sets a figure; when it changes, the new value rolls up into place.
     * shortcut: rolls the whole number, not digit by digit; build a digit-drum view if the figure becomes the star of a screen.
     */
    public static void roll(TextView t, String value) {
        CharSequence old = t.getText();
        if (value.contentEquals(old)) return;
        t.setText(value);
        if (old.length() == 0) return; // first fill: no motion
        t.setTranslationY(t.getHeight() * 0.35f);
        t.setAlpha(0.3f);
        t.animate().translationY(0f).alpha(1f).setStartDelay(0).setDuration(368)
                .setInterpolator(AnimationUtils.loadInterpolator(t.getContext(), R.interpolator.roll)).start();
    }
}
