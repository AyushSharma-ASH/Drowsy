package com.reelpulse.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * Generates a crisp frosted-glass "Daily Focus Card" PNG image and shares it
 * via Android's FileProvider + Intent.ACTION_SEND (with text-only fallback).
 */
public final class ShareCardHelper {

    private static final String TAG = "ShareCardHelper";
    private static final int CARD_W = 900;
    private static final int CARD_H = 1120;

    private ShareCardHelper() {
    }

    public static void shareDailyFocusCard(@NonNull Context context, @NonNull ReelStatsManager stats) {
        String caption = stats.buildShareableSummaryText();
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.putExtra(Intent.EXTRA_TEXT, caption);

        try {
            Bitmap bitmap = renderCardBitmap(stats);
            File dir = new File(context.getCacheDir(), "shared");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("Could not create shared cache directory");
            }
            File imageFile = new File(dir, "daily_focus_card.png");
            try (FileOutputStream out = new FileOutputStream(imageFile)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out);
            }
            bitmap.recycle();

            Uri contentUri = FileProvider.getUriForFile(
                    context,
                    context.getPackageName() + ".fileprovider",
                    imageFile
            );
            shareIntent.setType("image/png");
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (IOException | IllegalArgumentException e) {
            Log.w(TAG, "Falling back to text share: " + e.getMessage());
            shareIntent.setType("text/plain");
        }

        context.startActivity(Intent.createChooser(
                shareIntent,
                context.getString(R.string.share_chooser_title)
        ));
    }

    @NonNull
    private static Bitmap renderCardBitmap(@NonNull ReelStatsManager stats) {
        Bitmap bitmap = Bitmap.createBitmap(CARD_W, CARD_H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bitmap);

        PetType pet = stats.getSelectedPet();
        int count = stats.getTodayCount();
        int limit = stats.getDailyLimit();
        int reels = stats.getReelsCount();
        int shorts = stats.getShortsCount();
        int spent = stats.getEstimatedMinutesSpent();
        int reclaimed = stats.getReclaimedMinutes();
        int streak = stats.getCleanStreakDays();
        String goal = stats.getUserGoal();
        PetState state = PetState.forProgress(pet, count, limit);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Background aurora gradient
        p.setShader(new LinearGradient(0, 0, CARD_W, CARD_H,
                new int[]{0xFF0B1020, 0xFF0F172A, 0xFF09131B},
                null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, CARD_W, CARD_H, p);

        p.setShader(new RadialGradient(180, 180, 460,
                new int[]{0x4434D399, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, CARD_W, CARD_H, p);

        p.setShader(new RadialGradient(760, 760, 480,
                new int[]{0x446366F1, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, CARD_W, CARD_H, p);
        p.setShader(null);

        // Outer glass card panel
        RectF panel = new RectF(56, 64, CARD_W - 56, CARD_H - 64);
        p.setColor(0x20FFFFFF);
        c.drawRoundRect(panel, 48, 48, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f);
        p.setColor(0x4DFFFFFF);
        c.drawRoundRect(panel, 48, 48, p);
        p.setStyle(Paint.Style.FILL);

        // Header
        p.setColor(0xFFF8FAFC);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(46);
        c.drawText("Drowsy", 104, 150, p);

        p.setColor(0xFFB8C5D6);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
        p.setTextSize(26);
        c.drawText("Daily Focus Card  •  " + ReelStatsManager.getTodayKey(), 104, 194, p);

        // Mood pill badge
        RectF badge = new RectF(104, 232, 460, 290);
        p.setColor(state.getAccentColor());
        c.drawRoundRect(badge, 99, 99, p);
        p.setColor(0xFFFFFFFF);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(24);
        c.drawText(pet.getId() + " • L" + state.getLevel(), 134, 270, p);

        // Hero count
        p.setColor(0xFFFFFFFF);
        p.setTextSize(124);
        c.drawText(count + " / " + limit, 104, 456, p);

        p.setColor(0xFF94A3B8);
        p.setTextSize(28);
        c.drawText("Short-form clips scrolled today", 104, 502, p);

        // Status line
        p.setColor(state.getProgressColor());
        p.setTextSize(34);
        c.drawText(state.getStatusText(), 104, 560, p);

        // Goal box
        if (!goal.isEmpty()) {
            RectF goalBox = new RectF(104, 600, CARD_W - 104, 686);
            p.setColor(0x1CFFFFFF);
            c.drawRoundRect(goalBox, 26, 26, p);
            p.setColor(0xFF34D399);
            p.setTextSize(22);
            c.drawText("PERSONAL GOAL", 136, 636, p);
            p.setColor(0xFFFFFFFF);
            p.setTextSize(30);
            c.drawText(goal, 136, 670, p);
        }

        // 3 mini stat tiles
        float tileTop = 720;
        float tileBot = 842;
        drawStatTile(c, p, 104, tileTop, 326, tileBot, "EST. SPENT", spent + " min", 0xFFFF7A8A);
        drawStatTile(c, p, 344, tileTop, 566, tileBot, "RECLAIMED", reclaimed + " min", 0xFF34D399);
        drawStatTile(c, p, 584, tileTop, CARD_W - 104, tileBot, "STREAK", streak + " days", 0xFFFFD54F);

        // Mini 7-day bar summary
        List<ReelStatsManager.DailyRecord> history = stats.getLast7DaysHistory();
        float chartLeft = 104;
        float chartRight = CARD_W - 104;
        float chartBot = 994;
        float chartTop = 886;
        int maxVal = Math.max(limit, 10);
        for (ReelStatsManager.DailyRecord r : history) {
            if (r.count > maxVal) maxVal = r.count;
        }
        float slot = (chartRight - chartLeft) / 7f;
        for (int i = 0; i < history.size(); i++) {
            ReelStatsManager.DailyRecord r = history.get(i);
            float cx = chartLeft + slot * i + slot * 0.5f;
            float bw = 42f;
            p.setColor(0x1AFFFFFF);
            c.drawRoundRect(new RectF(cx - bw / 2f, chartTop, cx + bw / 2f, chartBot), 12, 12, p);
            float bh = ((float) r.count / maxVal) * (chartBot - chartTop);
            if (bh > 0) {
                p.setColor(i == 6 ? 0xFF34D399 : 0xFF56CCF2);
                c.drawRoundRect(new RectF(cx - bw / 2f, chartBot - Math.max(10f, bh), cx + bw / 2f, chartBot), 12, 12, p);
            }
        }

        // Split footer
        p.setColor(0xFFB8C5D6);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
        p.setTextSize(24);
        c.drawText("IG Reels: " + reels + "   •   YT Shorts: " + shorts, 104, 1034, p);

        return bitmap;
    }

    private static void drawStatTile(
            @NonNull Canvas c,
            @NonNull Paint p,
            float l,
            float t,
            float r,
            float b,
            @NonNull String label,
            @NonNull String value,
            int valueColor
    ) {
        p.setColor(0x1CFFFFFF);
        c.drawRoundRect(new RectF(l, t, r, b), 24, 24, p);
        p.setColor(0xFF94A3B8);
        p.setTextSize(20);
        c.drawText(label, l + 24, t + 42, p);
        p.setColor(valueColor);
        p.setTextSize(38);
        c.drawText(value, l + 24, t + 92, p);
    }
}
