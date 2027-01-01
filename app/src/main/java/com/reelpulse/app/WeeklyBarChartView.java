package com.reelpulse.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Custom glassmorphic 7-day stacked bar chart showing Instagram Reels (rose-coral)
 * and YouTube Shorts (cyan-blue) daily counts with a dashed Daily Limit line.
 */
public class WeeklyBarChartView extends View {

    private static final int COLOR_REELS = 0xFFFF7A8A;
    private static final int COLOR_SHORTS = 0xFF56CCF2;
    private static final int COLOR_TRACK = 0x1AFFFFFF;
    private static final int COLOR_LIMIT_LINE = 0x88FDE047;
    private static final int COLOR_TEXT = 0xFFE2E8F0;
    private static final int COLOR_MUTED = 0xFF94A3B8;

    private static final DateTimeFormatter DAY_LABEL_FORMATTER =
            DateTimeFormatter.ofPattern("E", Locale.US);

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reelsPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shortsPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint todayStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint limitLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tempRect = new RectF();

    private final List<ReelStatsManager.DailyRecord> records = new ArrayList<>();
    private int dailyLimit = ReelStatsManager.DEFAULT_DAILY_LIMIT;
    private float animFraction = 1f;
    @Nullable
    private ValueAnimator animator;

    public WeeklyBarChartView(@NonNull Context context) {
        super(context);
        init();
    }

    public WeeklyBarChartView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public WeeklyBarChartView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        trackPaint.setColor(COLOR_TRACK);
        trackPaint.setStyle(Paint.Style.FILL);

        reelsPaint.setColor(COLOR_REELS);
        reelsPaint.setStyle(Paint.Style.FILL);

        shortsPaint.setColor(COLOR_SHORTS);
        shortsPaint.setStyle(Paint.Style.FILL);

        todayStrokePaint.setColor(0x99FFFFFF);
        todayStrokePaint.setStyle(Paint.Style.STROKE);
        todayStrokePaint.setStrokeWidth(dp(1.2f));

        limitLinePaint.setColor(COLOR_LIMIT_LINE);
        limitLinePaint.setStyle(Paint.Style.STROKE);
        limitLinePaint.setStrokeWidth(dp(1.2f));
        limitLinePaint.setPathEffect(new DashPathEffect(new float[]{dp(5), dp(4)}, 0f));

        labelPaint.setColor(COLOR_MUTED);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(sp(10.5f));
        labelPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

        valuePaint.setColor(COLOR_TEXT);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTextSize(sp(10f));
        valuePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
    }

    public void setData(@NonNull List<ReelStatsManager.DailyRecord> data, int limit, boolean animate) {
        records.clear();
        records.addAll(data);
        dailyLimit = Math.max(1, limit);

        if (animate) {
            if (animator != null) {
                animator.cancel();
            }
            animator = ValueAnimator.ofFloat(0.1f, 1f);
            animator.setDuration(420L);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(a -> {
                animFraction = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            animFraction = 1f;
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (records.isEmpty()) {
            return;
        }

        int w = getWidth();
        int h = getHeight();
        float padTop = dp(20f);
        float padBottom = dp(26f);
        float padSide = dp(8f);
        float chartHeight = h - padTop - padBottom;
        if (chartHeight <= 0 || w <= 0) {
            return;
        }

        int maxVal = Math.max(dailyLimit, 10);
        for (ReelStatsManager.DailyRecord r : records) {
            if (r.count > maxVal) {
                maxVal = r.count;
            }
        }
        float maxScale = maxVal * 1.12f;

        float slotW = (w - padSide * 2f) / records.size();
        float barW = Math.min(dp(26f), slotW * 0.56f);
        float baseBottom = padTop + chartHeight;

        // Draw dashed Daily Limit line
        float limitY = baseBottom - (dailyLimit / maxScale) * chartHeight;
        canvas.drawLine(padSide, limitY, w - padSide, limitY, limitLinePaint);

        String todayKey = ReelStatsManager.getTodayKey();
        float corner = dp(8f);

        for (int i = 0; i < records.size(); i++) {
            ReelStatsManager.DailyRecord r = records.get(i);
            float cx = padSide + slotW * i + slotW * 0.5f;
            float left = cx - barW * 0.5f;
            float right = cx + barW * 0.5f;
            boolean isToday = todayKey.equals(r.date);

            // Translucent glass track
            tempRect.set(left, padTop, right, baseBottom);
            canvas.drawRoundRect(tempRect, corner, corner, trackPaint);

            // Compute stacked Reels + Shorts heights
            float totalHeight = (r.count / maxScale) * chartHeight * animFraction;
            if (r.count > 0 && totalHeight < dp(4f)) {
                totalHeight = dp(4f);
            }

            float reelsRatio = r.count > 0 ? (float) r.reels / r.count : 0f;
            float reelsH = totalHeight * reelsRatio;
            float shortsH = totalHeight - reelsH;

            if (totalHeight > 0f) {
                // Draw Shorts on top (or full bar if no Reels)
                if (shortsH > 0f) {
                    float sTop = baseBottom - totalHeight;
                    tempRect.set(left, sTop, right, baseBottom - reelsH + (reelsH > 0f ? dp(3f) : 0f));
                    canvas.drawRoundRect(tempRect, corner, corner, shortsPaint);
                }
                // Draw Reels at bottom
                if (reelsH > 0f) {
                    float rTop = baseBottom - reelsH;
                    tempRect.set(left, rTop, right, baseBottom);
                    canvas.drawRoundRect(tempRect, corner, corner, reelsPaint);
                }
            }

            if (isToday) {
                tempRect.set(left, padTop, right, baseBottom);
                canvas.drawRoundRect(tempRect, corner, corner, todayStrokePaint);
            }

            // Count label above bar
            if (r.count > 0) {
                float valueY = Math.max(dp(11f), baseBottom - totalHeight - dp(5f));
                valuePaint.setColor(isToday ? 0xFFFFFFFF : COLOR_TEXT);
                canvas.drawText(String.valueOf(r.count), cx, valueY, valuePaint);
            }

            // Day label below bar
            labelPaint.setColor(isToday ? 0xFF34D399 : COLOR_MUTED);
            String dayLabel = isToday ? "Today" : shortDayLabel(r.date);
            canvas.drawText(dayLabel, cx, h - dp(8f), labelPaint);
        }
    }

    @NonNull
    private static String shortDayLabel(@NonNull String dateIso) {
        try {
            LocalDate d = LocalDate.parse(dateIso);
            String s = d.format(DAY_LABEL_FORMATTER);
            return s.length() > 3 ? s.substring(0, 3) : s;
        } catch (RuntimeException e) {
            return dateIso.length() >= 2 ? dateIso.substring(dateIso.length() - 2) : dateIso;
        }
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }
}
