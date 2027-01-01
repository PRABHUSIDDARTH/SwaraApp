package com.psthetech.swara.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.Nullable;

import com.psthetech.swara.audio.EqPresets;

/** Vertical slider for one equalizer band: top = +12 dB, middle = 0, bottom = -12 dB. */
public class EqBandSlider extends View {

    public interface OnChange { void onLevel(int mb, boolean fromUser); }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int levelMb;
    private boolean enabledLook = true;
    @Nullable private OnChange listener;
    private final float dp;

    public EqBandSlider(Context c) { this(c, null); }

    public EqBandSlider(Context c, @Nullable AttributeSet a) {
        super(c, a);
        dp = c.getResources().getDisplayMetrics().density;
        track.setColor(0x33FFFFFF);
        fill.setColor(0xFF1DB954);
        thumb.setColor(0xFFFFFFFF);
        setFocusable(true);
    }

    public void setColors(int trackColor, int accent, int thumbColor) {
        track.setColor(trackColor);
        fill.setColor(accent);
        thumb.setColor(thumbColor);
        invalidate();
    }

    /** Dim the control while the equalizer is switched off (still adjustable). */
    public void setActiveLook(boolean on) {
        enabledLook = on;
        setAlpha(on ? 1f : 0.5f);
    }

    public void setOnChange(@Nullable OnChange l) { listener = l; }

    public int getLevelMb() { return levelMb; }

    public void setLevelMb(int mb) {
        int snapped = EqPresets.snap(mb);
        if (snapped == levelMb) return;
        levelMb = snapped;
        invalidate();
    }

    private float padV() { return 18 * dp; }

    private float yFor(int mb) {
        float top = padV(), bottom = getHeight() - padV();
        float t = (EqPresets.RANGE_MB - mb) / (2f * EqPresets.RANGE_MB);
        return top + t * (bottom - top);
    }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float tw = 4 * dp;
        rect.set(cx - tw / 2, padV(), cx + tw / 2, getHeight() - padV());
        canvas.drawRoundRect(rect, tw, tw, track);
        float y0 = yFor(0), y = yFor(levelMb);
        rect.set(cx - tw / 2, Math.min(y0, y), cx + tw / 2, Math.max(y0, y));
        canvas.drawRoundRect(rect, tw, tw, fill);
        canvas.drawCircle(cx, y, 11 * dp, thumb);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                // fall through
            case MotionEvent.ACTION_MOVE:
                float top = padV(), bottom = getHeight() - padV();
                float t = (Math.max(top, Math.min(bottom, e.getY())) - top) / (bottom - top);
                int mb = EqPresets.snap(Math.round(EqPresets.RANGE_MB - t * 2 * EqPresets.RANGE_MB));
                if (mb != levelMb) {
                    levelMb = mb;
                    invalidate();
                    if (listener != null) listener.onLevel(mb, true);
                }
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                return true;
            default:
                return true;
        }
    }

    @Override public boolean performClick() { return super.performClick(); }

    // TalkBack: swipe up/down adjusts by 1 dB.
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.SeekBar.class.getName());
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT,
                -EqPresets.RANGE_MB / 100f, EqPresets.RANGE_MB / 100f, levelMb / 100f));
        if (levelMb < EqPresets.RANGE_MB) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (levelMb > -EqPresets.RANGE_MB) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        if (android.os.Build.VERSION.SDK_INT >= 30) info.setStateDescription(gainDescription());
        else info.setContentDescription(getContentDescription() + " · " + gainDescription());
    }

    @Override public boolean performAccessibilityAction(int action, @Nullable android.os.Bundle args) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return adjustGain(levelMb + EqPresets.STEP_MB);
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return adjustGain(levelMb - EqPresets.STEP_MB);
        if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()
                && args != null && args.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)) {
            return adjustGain(Math.round(100 * args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)));
        }
        return super.performAccessibilityAction(action, args);
    }

    @Override public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP && adjustGain(levelMb + EqPresets.STEP_MB)) return true;
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN && adjustGain(levelMb - EqPresets.STEP_MB)) return true;
        return super.onKeyDown(keyCode, event);
    }

    private boolean adjustGain(int requested) {
        int previous = levelMb;
        setLevelMb(requested);
        if (previous == levelMb) return false;
        if (listener != null) listener.onLevel(levelMb, true);
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        return true;
    }

    private String gainDescription() {
        String formatted = java.text.NumberFormat.getNumberInstance().format(levelMb / 100f);
        return getResources().getString(com.psthetech.swara.R.string.equalizer_band_gain, formatted);
    }
}
