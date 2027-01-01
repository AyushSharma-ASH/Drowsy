package com.reelpulse.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.widget.SeekBar;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.switchmaterial.SwitchMaterial;

/**
 * Centralized dynamic per-pet color theme helper for Drowsy.
 * Applies NYX (indigo/amber/violet), BUD (moss/sage/lime), and NEO (slate-blue/cyan/cobalt)
 * palettes across app screens, dialogs, and overlays without restarting the app.
 */
public final class PetThemeManager {

    public static final class PetTheme {
        @ColorInt public final int primaryAccent;
        @ColorInt public final int secondaryGlow;
        @ColorInt public final int glassTint;       // Base RGB/opaque tint (#1A1D2E / #18241C / #131E2E)
        @ColorInt public final int glassCardFill;   // Translucent glass card fill
        @ColorInt public final int glassCardStrong; // Slightly richer card fill
        @ColorInt public final int overlayPillBg;   // Pill translucent tint
        @ColorInt public final int overlayCardBg;   // Popup card rich tint
        @ColorInt public final int borderStroke;    // Exact spec hairline border (#40<accent>)
        @ColorInt public final int borderStrong;    // Selected card / active accent border
        @ColorInt public final int bgTop;
        @ColorInt public final int bgMid;
        @ColorInt public final int bgBottom;
        @ColorInt public final int onPrimary;

        PetTheme(
                @ColorInt int primaryAccent,
                @ColorInt int secondaryGlow,
                @ColorInt int glassTint,
                @ColorInt int borderStroke,
                @ColorInt int bgTop,
                @ColorInt int bgMid,
                @ColorInt int bgBottom,
                @ColorInt int onPrimary
        ) {
            this.primaryAccent = primaryAccent;
            this.secondaryGlow = secondaryGlow;
            this.glassTint = glassTint;
            this.glassCardFill = withAlpha(glassTint, 0xCC);
            this.glassCardStrong = withAlpha(glassTint, 0xE2);
            this.overlayPillBg = withAlpha(glassTint, 0xDE);
            this.overlayCardBg = withAlpha(glassTint, 0xF2);
            this.borderStroke = borderStroke;
            this.borderStrong = withAlpha(primaryAccent, 0xAA);
            this.bgTop = bgTop;
            this.bgMid = bgMid;
            this.bgBottom = bgBottom;
            this.onPrimary = onPrimary;
        }
    }

    // NYX: Void Cat — Midnight Indigo & Warm Amber
    private static final PetTheme NYX_THEME = new PetTheme(
            0xFFF5B74C, // Primary accent: warm amber
            0xFF8B7DFF, // Secondary glow: soft violet
            0xFF1A1D2E, // Glass tint: translucent dark indigo
            0x40F5B74C, // Border stroke
            0xFF0C0E1A,
            0xFF17192C,
            0xFF111223,
            0xFF1E1403
    );

    // BUD: Moss Guardian — Cream, Sage & Forest Green
    private static final PetTheme BUD_THEME = new PetTheme(
            0xFF7EC87E, // Primary accent: sage/moss green
            0xFFC5E8A8, // Secondary glow: sprout lime
            0xFF18241C, // Glass tint: translucent deep moss
            0x407EC87E, // Border stroke
            0xFF0A140E,
            0xFF142319,
            0xFF0D1911,
            0xFF0A1F0C
    );

    // NEO: Cyber-Byte Droid — Electric Cyan & Cobalt
    private static final PetTheme NEO_THEME = new PetTheme(
            0xFF38BDF8, // Primary accent: electric cyan
            0xFF6366F1, // Secondary glow: cobalt
            0xFF131E2E, // Glass tint: translucent slate-blue
            0x4038BDF8, // Border stroke
            0xFF09111F,
            0xFF111F34,
            0xFF0B1424,
            0xFF041C2B
    );

    private static final String TAG = "DrowsyService";

    private PetThemeManager() {
    }

    @NonNull
    public static PetTheme getTheme(@Nullable PetType petType) {
        if (petType == null) {
            return NYX_THEME;
        }
        switch (petType) {
            case BUD:
                return BUD_THEME;
            case NEO:
                return NEO_THEME;
            case NYX:
            default:
                return NYX_THEME;
        }
    }

    @NonNull
    public static PetTheme getThemeById(@Nullable String petId) {
        if (petId == null || petId.trim().isEmpty()) {
            return NYX_THEME;
        }
        try {
            return getTheme(PetType.fromId(petId.trim()));
        } catch (RuntimeException e) {
            Log.w(TAG, "Invalid selected_pet '" + petId + "', falling back to NYX", e);
            return NYX_THEME;
        }
    }

    @NonNull
    public static PetTheme getTheme(@Nullable Context context) {
        if (context == null) {
            return NYX_THEME;
        }
        try {
            return getTheme(new ReelStatsManager(context).getSelectedPet());
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to resolve pet theme from preferences, falling back to NYX", e);
            return NYX_THEME;
        }
    }

    @NonNull
    public static Drawable createAuroraBackground(@NonNull Context context, @Nullable PetTheme theme) {
        PetTheme safe = theme != null ? theme : NYX_THEME;
        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{safe.bgTop, safe.bgMid, safe.bgBottom}
        );

        GradientDrawable topGlow = new GradientDrawable();
        topGlow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        topGlow.setGradientCenter(0.18f, 0.12f);
        topGlow.setGradientRadius(Math.max(1f, dp(context, 340f)));
        topGlow.setColors(new int[]{withAlpha(safe.primaryAccent, 0x36), 0x00000000});

        GradientDrawable midGlow = new GradientDrawable();
        midGlow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        midGlow.setGradientCenter(0.88f, 0.48f);
        midGlow.setGradientRadius(Math.max(1f, dp(context, 340f)));
        midGlow.setColors(new int[]{withAlpha(safe.secondaryGlow, 0x30), 0x00000000});

        GradientDrawable botGlow = new GradientDrawable();
        botGlow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        botGlow.setGradientCenter(0.45f, 0.94f);
        botGlow.setGradientRadius(Math.max(1f, dp(context, 300f)));
        botGlow.setColors(new int[]{withAlpha(safe.primaryAccent, 0x22), 0x00000000});

        return new LayerDrawable(new Drawable[]{base, topGlow, midGlow, botGlow});
    }

    @NonNull
    public static GradientDrawable createGlassCard(
            @NonNull Context context,
            @Nullable PetTheme theme,
            float cornerDp,
            boolean strong
    ) {
        PetTheme safe = theme != null ? theme : NYX_THEME;
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(context, cornerDp));
        drawable.setColor(strong ? safe.glassCardStrong : safe.glassCardFill);
        drawable.setStroke(Math.max(1, Math.round(dp(context, 1.0f))), safe.borderStroke);
        return drawable;
    }

    @NonNull
    public static GradientDrawable createGlassPill(
            @NonNull Context context,
            @Nullable PetTheme theme,
            boolean filledAccent
    ) {
        PetTheme safe = theme != null ? theme : NYX_THEME;
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(context, 999f));
        if (filledAccent) {
            drawable.setColor(withAlpha(safe.primaryAccent, 0x2E));
            drawable.setStroke(Math.max(1, Math.round(dp(context, 1.0f))), withAlpha(safe.primaryAccent, 0x80));
        } else {
            drawable.setColor(withAlpha(safe.glassTint, 0xCC));
            drawable.setStroke(Math.max(1, Math.round(dp(context, 1.0f))), safe.borderStroke);
        }
        return drawable;
    }

    public static void applyGlassCard(@Nullable View view, @Nullable PetTheme theme, float cornerDp, boolean strong) {
        if (view == null) {
            return;
        }
        view.setBackground(createGlassCard(view.getContext(), theme, cornerDp, strong));
    }

    public static void stylePetSelectorCard(
            @Nullable MaterialCardView card,
            boolean selected,
            @Nullable PetTheme theme
    ) {
        if (card == null) {
            return;
        }
        PetTheme safe = theme != null ? theme : NYX_THEME;
        float d = card.getResources().getDisplayMetrics().density;
        card.setCardBackgroundColor(selected ? withAlpha(safe.primaryAccent, 0x26) : safe.glassCardFill);
        card.setStrokeColor(selected ? safe.primaryAccent : safe.borderStroke);
        card.setStrokeWidth(Math.round((selected ? 2.0f : 1.0f) * d));
    }

    public static void applyPrimaryButton(@Nullable MaterialButton button, @Nullable PetTheme theme) {
        if (button == null) {
            return;
        }
        PetTheme safe = theme != null ? theme : NYX_THEME;
        button.setBackgroundTintList(ColorStateList.valueOf(safe.primaryAccent));
        button.setTextColor(safe.onPrimary);
    }

    public static void applySecondaryButton(@Nullable MaterialButton button, @Nullable PetTheme theme) {
        if (button == null) {
            return;
        }
        PetTheme safe = theme != null ? theme : NYX_THEME;
        button.setBackgroundTintList(ColorStateList.valueOf(withAlpha(safe.glassTint, 0xDD)));
        button.setStrokeColor(ColorStateList.valueOf(safe.borderStroke));
        button.setStrokeWidth(Math.max(1, Math.round(dp(button.getContext(), 1f))));
        button.setTextColor(0xFFF8FAFC);
    }

    public static void applySeekBarTint(@Nullable SeekBar seekBar, @Nullable PetTheme theme) {
        if (seekBar == null) {
            return;
        }
        PetTheme safe = theme != null ? theme : NYX_THEME;
        seekBar.setProgressTintList(ColorStateList.valueOf(safe.primaryAccent));
        seekBar.setThumbTintList(ColorStateList.valueOf(safe.primaryAccent));
        seekBar.setProgressBackgroundTintList(ColorStateList.valueOf(withAlpha(safe.secondaryGlow, 0x44)));
    }

    public static void applySwitchTint(@Nullable SwitchMaterial sw, @Nullable PetTheme theme) {
        if (sw == null) {
            return;
        }
        PetTheme safe = theme != null ? theme : NYX_THEME;
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };
        sw.setThumbTintList(new ColorStateList(states, new int[]{safe.primaryAccent, 0xFFCBD5E1}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{withAlpha(safe.primaryAccent, 0x66), 0x44FFFFFF}));
    }

    @ColorInt
    public static int withAlpha(@ColorInt int color, int alpha) {
        return ((alpha & 0xFF) << 24) | (color & 0x00FFFFFF);
    }

    private static float dp(@NonNull Context context, float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                context.getResources().getDisplayMetrics()
        );
    }
}
