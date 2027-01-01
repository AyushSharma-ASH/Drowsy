package com.reelpulse.app;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;

/**
 * Defines the 5 distinct reaction levels for each Virtual Pet companion (NYX, BUD, NEO),
 * including status copy, level badges, card tints, accent colors, and overlay colors.
 */
public final class PetState {

    public static final int LEVEL_1 = 1; // 0-20%
    public static final int LEVEL_2 = 2; // 21-50%
    public static final int LEVEL_3 = 3; // 51-75%
    public static final int LEVEL_4 = 4; // 76-95% (through 99%)
    public static final int LEVEL_5 = 5; // 100%+

    private final PetType petType;
    private final int level;
    private final String statusText;
    private final String levelBadgeText;
    @ColorInt
    private final int cardBgColor;
    @ColorInt
    private final int accentColor;
    @ColorInt
    private final int overlayBgColor;
    @ColorInt
    private final int progressColor;

    public PetState(
            @NonNull PetType petType,
            int level,
            @NonNull String statusText,
            @NonNull String levelBadgeText,
            @ColorInt int cardBgColor,
            @ColorInt int accentColor,
            @ColorInt int overlayBgColor,
            @ColorInt int progressColor
    ) {
        this.petType = petType;
        this.level = level;
        this.statusText = statusText;
        this.levelBadgeText = levelBadgeText;
        this.cardBgColor = cardBgColor;
        this.accentColor = accentColor;
        this.overlayBgColor = overlayBgColor;
        this.progressColor = progressColor;
    }

    @NonNull
    public PetType getPetType() {
        return petType;
    }

    public int getLevel() {
        return level;
    }

    @NonNull
    public String getStatusText() {
        return statusText;
    }

    @NonNull
    public String getLevelBadgeText() {
        return levelBadgeText;
    }

    @ColorInt
    public int getCardBgColor() {
        return cardBgColor;
    }

    @ColorInt
    public int getAccentColor() {
        return accentColor;
    }

    @ColorInt
    public int getOverlayBgColor() {
        return overlayBgColor;
    }

    @ColorInt
    public int getProgressColor() {
        return progressColor;
    }

    public boolean isOverLimit() {
        return level >= LEVEL_5;
    }

    public static int computeLevel(int todayCount, int dailyLimit) {
        int safeLimit = Math.max(1, dailyLimit);
        int safeCount = Math.max(0, todayCount);
        if (safeCount >= safeLimit) {
            return LEVEL_5;
        }
        float percent = (safeCount * 100f) / safeLimit;
        if (percent <= 20f) {
            return LEVEL_1;
        }
        if (percent <= 50f) {
            return LEVEL_2;
        }
        if (percent <= 75f) {
            return LEVEL_3;
        }
        return LEVEL_4;
    }

    @NonNull
    public static PetState forProgress(@NonNull PetType petType, int todayCount, int dailyLimit) {
        int level = computeLevel(todayCount, dailyLimit);
        return forLevel(petType, level);
    }

    @NonNull
    public static PetState forLevel(@NonNull PetType petType, int level) {
        int clamped = Math.max(LEVEL_1, Math.min(LEVEL_5, level));
        switch (petType) {
            case BUD:
                return budState(clamped);
            case NEO:
                return neoState(clamped);
            case NYX:
            default:
                return nyxState(clamped);
        }
    }

    @NonNull
    private static PetState nyxState(int level) {
        switch (level) {
            case LEVEL_1:
                return new PetState(
                        PetType.NYX, LEVEL_1,
                        "Chill mode 🍃",
                        "Level 1: Sleepy Sprite 🎧",
                        0xFFE8F5E9, 0xFF2E7D32, 0xD91B5E20, 0xFF81C784
                );
            case LEVEL_2:
                return new PetState(
                        PetType.NYX, LEVEL_2,
                        "Getting hooked? 🍿",
                        "Level 2: Popcorn Peek 👀",
                        0xFFE3F2FD, 0xFF1565C0, 0xD90D47A1, 0xFF64B5F6
                );
            case LEVEL_3:
                return new PetState(
                        PetType.NYX, LEVEL_3,
                        "A bit long... ⏳",
                        "Level 3: Watch Check 😰",
                        0xFFFFF8E1, 0xFFE68900, 0xD9E68900, 0xFFFFD54F
                );
            case LEVEL_4:
                return new PetState(
                        PetType.NYX, LEVEL_4,
                        "Wrap it up! ⚠️",
                        "Level 4: Stern Warning 😠",
                        0xFFFBE9E7, 0xFFD84315, 0xD9BF360C, 0xFFFF8A65
                );
            case LEVEL_5:
            default:
                return new PetState(
                        PetType.NYX, LEVEL_5,
                        "PUT THE PHONE DOWN! 🛑",
                        "Level 5: Grumpy Scold 🛑",
                        0xFFFFEBEE, 0xFFC62828, 0xE6B71C1C, 0xFFFFEB3B
                );
        }
    }

    @NonNull
    private static PetState budState(int level) {
        switch (level) {
            case LEVEL_1:
                return new PetState(
                        PetType.BUD, LEVEL_1,
                        "Fresh start 🌱",
                        "Level 1: Fresh Sprout 🍃",
                        0xFFE8F5E9, 0xFF2E7D32, 0xD91B5E20, 0xFF81C784
                );
            case LEVEL_2:
                return new PetState(
                        PetType.BUD, LEVEL_2,
                        "Ticking along... ⏳",
                        "Level 2: Pocket Watch ⏱️",
                        0xFFE3F2FD, 0xFF00838F, 0xD9006064, 0xFF4DD0E1
                );
            case LEVEL_3:
                return new PetState(
                        PetType.BUD, LEVEL_3,
                        "Mindful warning ⚠️",
                        "Level 3: Leaf Check 😰",
                        0xFFFFF8E1, 0xFFEF6C00, 0xD9E65100, 0xFFFFCC80
                );
            case LEVEL_4:
                return new PetState(
                        PetType.BUD, LEVEL_4,
                        "That's enough! 🧐",
                        "Level 4: Puffed Scowl 😠",
                        0xFFFBE9E7, 0xFFD84315, 0xD9BF360C, 0xFFFFAB91
                );
            case LEVEL_5:
            default:
                return new PetState(
                        PetType.BUD, LEVEL_5,
                        "OUTDOOR TIME! 🛑",
                        "Level 5: Touch Grass 🛑",
                        0xFFFFEBEE, 0xFFC62828, 0xE6B71C1C, 0xFFFFEB3B
                );
        }
    }

    @NonNull
    private static PetState neoState(int level) {
        switch (level) {
            case LEVEL_1:
                return new PetState(
                        PetType.NEO, LEVEL_1,
                        "Ready to roll 😊",
                        "Level 1: Cyan Online 🔋",
                        0xFFE0F7FA, 0xFF00838F, 0xD9006064, 0xFF4DD0E1
                );
            case LEVEL_2:
                return new PetState(
                        PetType.NEO, LEVEL_2,
                        "Monitoring... 📱",
                        "Level 2: Feed Scan 📊",
                        0xFFE3F2FD, 0xFF1565C0, 0xD90D47A1, 0xFF64B5F6
                );
            case LEVEL_3:
                return new PetState(
                        PetType.NEO, LEVEL_3,
                        "Warning limit ⚠️",
                        "Level 3: Yellow Alert ⚡",
                        0xFFFFF8E1, 0xFFE68900, 0xD9E68900, 0xFFFFEB3B
                );
            case LEVEL_4:
                return new PetState(
                        PetType.NEO, LEVEL_4,
                        "Too much! 🔋",
                        "Level 4: Orange Visor 🍊",
                        0xFFFFF3E0, 0xFFE65100, 0xD9E65100, 0xFFFFB74D
                );
            case LEVEL_5:
            default:
                return new PetState(
                        PetType.NEO, LEVEL_5,
                        "SCREEN LOCKOUT! 🔒",
                        "Level 5: Time Out 🛑",
                        0xFFFFEBEE, 0xFFC62828, 0xE6B71C1C, 0xFFFFEB3B
                );
        }
    }
}
