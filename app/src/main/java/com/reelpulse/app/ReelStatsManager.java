package com.reelpulse.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Centralized SharedPreferences store for ReelCompanion:
 *  - selected_pet: "NYX" | "BUD" | "NEO"
 *  - user_goal: String
 *  - daily_limit: int (default 25, range 5..200)
 *  - block_mode: "REELS_ONLY" | "FULL_APP"
 *  - pre_entry_pause_enabled: boolean
 *  - today_count, reels_count, shorts_count: int
 *  - last_date: yyyy-MM-dd
 *  - is_blocked_today: boolean
 *  - clean_streak_days: int
 *  - daily_history_json: JSON array of past daily records
 */
public final class ReelStatsManager {

    public static final String PREFS_NAME = "reel_companion_prefs";

    public static final String KEY_SELECTED_PET = "selected_pet";
    public static final String KEY_USER_GOAL = "user_goal";
    public static final String KEY_DAILY_LIMIT = "daily_limit";
    public static final String KEY_BLOCK_MODE = "block_mode";
    public static final String KEY_PRE_ENTRY_PAUSE_ENABLED = "pre_entry_pause_enabled";
    public static final String KEY_HAS_COMPLETED_ONBOARDING = "has_completed_onboarding";
    public static final String KEY_APP_ENABLED = "app_enabled";
    public static final String KEY_BONUS_DURATION_MINUTES = "bonus_duration_minutes";
    public static final String KEY_BONUS_DURATION_TOTAL_MS = "bonus_duration_total_ms";
    public static final String KEY_BONUS_UNTIL_TIMESTAMP = "bonus_until_timestamp";

    public static final int DEFAULT_BONUS_DURATION_MINUTES = 15;
    public static final int MIN_BONUS_DURATION_MINUTES = 1;
    public static final int MAX_BONUS_DURATION_MINUTES = 60;
    public static final long BONUS_DURATION_MS = DEFAULT_BONUS_DURATION_MINUTES * 60_000L;

    public static final String KEY_TODAY_COUNT = "today_count";
    public static final String KEY_REELS_COUNT = "reels_count";
    public static final String KEY_SHORTS_COUNT = "shorts_count";
    public static final String KEY_LAST_DATE = "last_date";
    public static final String KEY_IS_BLOCKED_TODAY = "is_blocked_today";
    public static final String KEY_CLEAN_STREAK_DAYS = "clean_streak_days";
    public static final String KEY_DAILY_HISTORY_JSON = "daily_history_json";

    public static final String KEY_RECLAIMED_MINUTES = "reclaimed_minutes";
    public static final String KEY_LAST_PROOF_NOTE = "last_proof_note";
    public static final String KEY_LAST_PROOF_TIME = "last_proof_time";
    public static final String KEY_RECENT_SCROLL_TS = "recent_scroll_ts";

    public static final String BLOCK_MODE_REELS_ONLY = "REELS_ONLY";
    public static final String BLOCK_MODE_FULL_APP = "FULL_APP";

    public static final String PLATFORM_REELS = "REELS";
    public static final String PLATFORM_SHORTS = "SHORTS";

    public static final int DEFAULT_DAILY_LIMIT = 30;
    public static final int MIN_DAILY_LIMIT = 5;
    public static final int MAX_DAILY_LIMIT = 400;

    private static final float SECONDS_PER_SWIPE_BASELINE = 45f;
    private static final long PACE_WINDOW_MS = 5 * 60 * 1000L;
    private static final int MAX_STORED_TIMESTAMPS = 60;
    private static final int MAX_HISTORY_DAYS = 14;

    private static final DateTimeFormatter DATE_KEY_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US);

    private static final Object LOCK = new Object();

    private final SharedPreferences prefs;

    public static final class DailyRecord {
        public final String date;
        public final int count;
        public final int reels;
        public final int shorts;
        public final int limit;

        public DailyRecord(@NonNull String date, int count, int reels, int shorts, int limit) {
            this.date = date;
            this.count = Math.max(0, count);
            this.reels = Math.max(0, reels);
            this.shorts = Math.max(0, shorts);
            this.limit = clampLimit(limit);
        }
    }

    public ReelStatsManager(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        ensureDateCurrent();
    }

    @NonNull
    public static String getTodayKey() {
        return LocalDate.now().format(DATE_KEY_FORMATTER);
    }

    @NonNull
    public SharedPreferences getPreferences() {
        return prefs;
    }

    /**
     * Rolls over stats cleanly at midnight: archives the previous day into daily_history_json,
     * updates clean_streak_days, and resets today's counters and block flag.
     */
    private void ensureDateCurrent() {
        String today = getTodayKey();
        String savedDate = prefs.getString(KEY_LAST_DATE, "");
        if (today.equals(savedDate)) {
            return;
        }

        SharedPreferences.Editor editor = prefs.edit();
        if (!savedDate.isEmpty()) {
            int prevCount = Math.max(0, prefs.getInt(KEY_TODAY_COUNT, 0));
            int prevReels = Math.max(0, prefs.getInt(KEY_REELS_COUNT, 0));
            int prevShorts = Math.max(0, prefs.getInt(KEY_SHORTS_COUNT, 0));
            int prevLimit = clampLimit(prefs.getInt(KEY_DAILY_LIMIT, DEFAULT_DAILY_LIMIT));

            Map<String, DailyRecord> history = readHistoryMap();
            history.put(savedDate, new DailyRecord(savedDate, prevCount, prevReels, prevShorts, prevLimit));
            editor.putString(KEY_DAILY_HISTORY_JSON, serializeHistory(history));

            int currentStreak = Math.max(0, prefs.getInt(KEY_CLEAN_STREAK_DAYS, 0));
            boolean stayedWithinLimit = prevCount <= prevLimit;
            editor.putInt(KEY_CLEAN_STREAK_DAYS, stayedWithinLimit ? currentStreak + 1 : 0);
        }

        editor.putString(KEY_LAST_DATE, today)
                .putInt(KEY_TODAY_COUNT, 0)
                .putInt(KEY_REELS_COUNT, 0)
                .putInt(KEY_SHORTS_COUNT, 0)
                .putBoolean(KEY_IS_BLOCKED_TODAY, false)
                .putLong(KEY_BONUS_UNTIL_TIMESTAMP, 0L)
                .putLong(KEY_BONUS_DURATION_TOTAL_MS, 0L)
                .putString(KEY_RECENT_SCROLL_TS, "")
                .apply();
    }

    @NonNull
    public PetType getSelectedPet() {
        synchronized (LOCK) {
            return PetType.fromId(prefs.getString(KEY_SELECTED_PET, PetType.NYX.getId()));
        }
    }

    public void setSelectedPet(@NonNull PetType petType) {
        synchronized (LOCK) {
            prefs.edit().putString(KEY_SELECTED_PET, petType.getId()).apply();
        }
    }

    @NonNull
    public String getUserGoal() {
        synchronized (LOCK) {
            return GuiltMessageEngine.sanitizeGoal(prefs.getString(KEY_USER_GOAL, ""));
        }
    }

    public void setUserGoal(@NonNull String goal) {
        synchronized (LOCK) {
            prefs.edit().putString(KEY_USER_GOAL, GuiltMessageEngine.sanitizeGoal(goal)).apply();
        }
    }

    public int getDailyLimit() {
        synchronized (LOCK) {
            return clampLimit(prefs.getInt(KEY_DAILY_LIMIT, DEFAULT_DAILY_LIMIT));
        }
    }

    public void setDailyLimit(int limit) {
        synchronized (LOCK) {
            int safe = clampLimit(limit);
            prefs.edit().putInt(KEY_DAILY_LIMIT, safe).apply();
            syncTodayHistorySnapshot();
        }
    }

    public static int clampLimit(int limit) {
        return Math.max(MIN_DAILY_LIMIT, Math.min(MAX_DAILY_LIMIT, limit));
    }

    @NonNull
    public String getBlockMode() {
        synchronized (LOCK) {
            String mode = prefs.getString(KEY_BLOCK_MODE, BLOCK_MODE_REELS_ONLY);
            return BLOCK_MODE_FULL_APP.equals(mode) ? BLOCK_MODE_FULL_APP : BLOCK_MODE_REELS_ONLY;
        }
    }

    public void setBlockMode(@NonNull String mode) {
        synchronized (LOCK) {
            String safeMode = BLOCK_MODE_FULL_APP.equals(mode) ? BLOCK_MODE_FULL_APP : BLOCK_MODE_REELS_ONLY;
            prefs.edit().putString(KEY_BLOCK_MODE, safeMode).apply();
        }
    }

    public boolean isPreEntryPauseEnabled() {
        synchronized (LOCK) {
            return prefs.getBoolean(KEY_PRE_ENTRY_PAUSE_ENABLED, false);
        }
    }

    public void setPreEntryPauseEnabled(boolean enabled) {
        synchronized (LOCK) {
            prefs.edit().putBoolean(KEY_PRE_ENTRY_PAUSE_ENABLED, enabled).apply();
        }
    }

    public boolean hasCompletedOnboarding() {
        synchronized (LOCK) {
            return prefs.getBoolean(KEY_HAS_COMPLETED_ONBOARDING, false);
        }
    }

    public void setHasCompletedOnboarding(boolean completed) {
        synchronized (LOCK) {
            prefs.edit().putBoolean(KEY_HAS_COMPLETED_ONBOARDING, completed).apply();
        }
    }

    public boolean isAppEnabled() {
        synchronized (LOCK) {
            return prefs.getBoolean(KEY_APP_ENABLED, true);
        }
    }

    public void setAppEnabled(boolean enabled) {
        synchronized (LOCK) {
            prefs.edit().putBoolean(KEY_APP_ENABLED, enabled).apply();
        }
    }

    public int getBonusDurationMinutes() {
        synchronized (LOCK) {
            return clampBonusMinutes(prefs.getInt(KEY_BONUS_DURATION_MINUTES, DEFAULT_BONUS_DURATION_MINUTES));
        }
    }

    public void setBonusDurationMinutes(int minutes) {
        synchronized (LOCK) {
            prefs.edit().putInt(KEY_BONUS_DURATION_MINUTES, clampBonusMinutes(minutes)).apply();
        }
    }

    public static int clampBonusMinutes(int minutes) {
        return Math.max(MIN_BONUS_DURATION_MINUTES, Math.min(MAX_BONUS_DURATION_MINUTES, minutes));
    }

    public long getBonusDurationTotalMs() {
        synchronized (LOCK) {
            long stored = prefs.getLong(KEY_BONUS_DURATION_TOTAL_MS, 0L);
            if (stored > 0L) {
                return stored;
            }
            return getBonusDurationMinutes() * 60_000L;
        }
    }

    public long getBonusUntilTimestamp() {
        synchronized (LOCK) {
            return prefs.getLong(KEY_BONUS_UNTIL_TIMESTAMP, 0L);
        }
    }

    public long getBonusRemainingMs() {
        synchronized (LOCK) {
            long until = prefs.getLong(KEY_BONUS_UNTIL_TIMESTAMP, 0L);
            return until > 0L ? Math.max(0L, until - System.currentTimeMillis()) : 0L;
        }
    }

    public boolean isBonusModeActive() {
        return getBonusRemainingMs() > 0L;
    }

    /**
     * Elapsed bonus fraction in [0.0f, 1.0f]:
     * 0.0f = freshly unlocked, 1.0f = bonus time fully elapsed.
     */
    public static float computeBonusElapsedRatio(long remainingMs, long totalBonusMs) {
        if (remainingMs <= 0L) {
            return 1.0f;
        }
        if (totalBonusMs <= 0L) {
            return 0.0f;
        }
        float ratio = 1.0f - ((float) remainingMs / (float) totalBonusMs);
        return Math.max(0.0f, Math.min(1.0f, ratio));
    }

    /**
     * Maps elapsed bonus time to Virtual Pet reaction tier (1..5):
     *   0-20% -> 1 | 21-50% -> 2 | 51-75% -> 3 | 76-99% -> 4 | expired -> 5
     */
    public static int computeBonusPetLevel(long remainingMs, long totalBonusMs) {
        if (remainingMs <= 0L) {
            return PetState.LEVEL_5;
        }
        float elapsedRatio = computeBonusElapsedRatio(remainingMs, totalBonusMs);
        if (elapsedRatio <= 0.20f) {
            return PetState.LEVEL_1;
        }
        if (elapsedRatio <= 0.50f) {
            return PetState.LEVEL_2;
        }
        if (elapsedRatio <= 0.75f) {
            return PetState.LEVEL_3;
        }
        return PetState.LEVEL_4;
    }

    /**
     * If a bonus scroll timer was running and has now expired, clears it,
     * re-locks today's access (is_blocked_today = true), and returns true.
     */
    public boolean clearBonusIfExpired() {
        synchronized (LOCK) {
            long until = prefs.getLong(KEY_BONUS_UNTIL_TIMESTAMP, 0L);
            if (until > 0L && System.currentTimeMillis() >= until) {
                prefs.edit()
                        .putLong(KEY_BONUS_UNTIL_TIMESTAMP, 0L)
                        .putLong(KEY_BONUS_DURATION_TOTAL_MS, 0L)
                        .putBoolean(KEY_IS_BLOCKED_TODAY, true)
                        .apply();
                return true;
            }
            return false;
        }
    }

    @NonNull
    public static String formatBonusRemaining(long remainingMs) {
        long totalSeconds = Math.max(0L, (remainingMs + 999L) / 1000L);
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    public boolean isBlockedToday() {
        synchronized (LOCK) {
            ensureDateCurrent();
            return prefs.getBoolean(KEY_IS_BLOCKED_TODAY, false);
        }
    }

    public void setBlockedToday(boolean blocked) {
        synchronized (LOCK) {
            ensureDateCurrent();
            prefs.edit().putBoolean(KEY_IS_BLOCKED_TODAY, blocked).apply();
        }
    }

    public int getTodayCount() {
        synchronized (LOCK) {
            ensureDateCurrent();
            return Math.max(0, prefs.getInt(KEY_TODAY_COUNT, 0));
        }
    }

    public int getReelsCount() {
        synchronized (LOCK) {
            ensureDateCurrent();
            return Math.max(0, prefs.getInt(KEY_REELS_COUNT, 0));
        }
    }

    public int getShortsCount() {
        synchronized (LOCK) {
            ensureDateCurrent();
            return Math.max(0, prefs.getInt(KEY_SHORTS_COUNT, 0));
        }
    }

    public int getCleanStreakDays() {
        synchronized (LOCK) {
            ensureDateCurrent();
            return Math.max(0, prefs.getInt(KEY_CLEAN_STREAK_DAYS, 0));
        }
    }

    public int incrementTodayCount() {
        return incrementPlatformCount(PLATFORM_REELS);
    }

    public int incrementPlatformCount(@NonNull String platform) {
        synchronized (LOCK) {
            ensureDateCurrent();
            int nextTotal = Math.max(0, prefs.getInt(KEY_TODAY_COUNT, 0)) + 1;
            int nextReels = Math.max(0, prefs.getInt(KEY_REELS_COUNT, 0));
            int nextShorts = Math.max(0, prefs.getInt(KEY_SHORTS_COUNT, 0));
            if (PLATFORM_SHORTS.equals(platform)) {
                nextShorts++;
            } else {
                nextReels++;
            }

            int limit = getDailyLimit();
            boolean bonusActive = getBonusRemainingMs() > 0L;
            boolean shouldBlock = !bonusActive && (nextTotal >= limit || prefs.getBoolean(KEY_IS_BLOCKED_TODAY, false));

            long now = System.currentTimeMillis();
            String updatedTs = appendScrollTimestamp(prefs.getString(KEY_RECENT_SCROLL_TS, ""), now);

            Map<String, DailyRecord> history = readHistoryMap();
            String today = getTodayKey();
            history.put(today, new DailyRecord(today, nextTotal, nextReels, nextShorts, limit));

            prefs.edit()
                    .putInt(KEY_TODAY_COUNT, nextTotal)
                    .putInt(KEY_REELS_COUNT, nextReels)
                    .putInt(KEY_SHORTS_COUNT, nextShorts)
                    .putBoolean(KEY_IS_BLOCKED_TODAY, shouldBlock)
                    .putString(KEY_RECENT_SCROLL_TS, updatedTs)
                    .putString(KEY_DAILY_HISTORY_JSON, serializeHistory(history))
                    .apply();
            return nextTotal;
        }
    }

    public void resetTodayCount() {
        synchronized (LOCK) {
            String today = getTodayKey();
            int limit = getDailyLimit();
            Map<String, DailyRecord> history = readHistoryMap();
            history.put(today, new DailyRecord(today, 0, 0, 0, limit));

            prefs.edit()
                    .putString(KEY_LAST_DATE, today)
                    .putInt(KEY_TODAY_COUNT, 0)
                    .putInt(KEY_REELS_COUNT, 0)
                    .putInt(KEY_SHORTS_COUNT, 0)
                    .putBoolean(KEY_IS_BLOCKED_TODAY, false)
                    .putLong(KEY_BONUS_UNTIL_TIMESTAMP, 0L)
                    .putLong(KEY_BONUS_DURATION_TOTAL_MS, 0L)
                    .putString(KEY_RECENT_SCROLL_TS, "")
                    .putString(KEY_DAILY_HISTORY_JSON, serializeHistory(history))
                    .apply();
        }
    }

    /**
     * Estimated minutes spent on short-form video today (~45s per swipe baseline).
     */
    public int getEstimatedMinutesSpent() {
        return Math.round((getTodayCount() * SECONDS_PER_SWIPE_BASELINE) / 60f);
    }

    /**
     * Estimated minutes reclaimed via staying under daily limit + completed pauses/proofs.
     */
    public int getReclaimedMinutes() {
        synchronized (LOCK) {
            ensureDateCurrent();
            int bonusMinutes = Math.max(0, prefs.getInt(KEY_RECLAIMED_MINUTES, 0));
            int remaining = Math.max(0, getDailyLimit() - getTodayCount());
            return bonusMinutes + Math.round((remaining * SECONDS_PER_SWIPE_BASELINE) / 60f);
        }
    }

    public void addReclaimedMinutes(int minutes) {
        if (minutes <= 0) {
            return;
        }
        synchronized (LOCK) {
            ensureDateCurrent();
            int current = Math.max(0, prefs.getInt(KEY_RECLAIMED_MINUTES, 0));
            prefs.edit().putInt(KEY_RECLAIMED_MINUTES, current + minutes).apply();
        }
    }

    public float getBingePacePerMinute() {
        synchronized (LOCK) {
            ensureDateCurrent();
            String raw = prefs.getString(KEY_RECENT_SCROLL_TS, "");
            if (TextUtils.isEmpty(raw)) {
                return 0f;
            }
            long now = System.currentTimeMillis();
            long cutoff = now - PACE_WINDOW_MS;
            int count = 0;
            long earliest = now;
            for (String part : raw.split(",")) {
                if (part.isEmpty()) {
                    continue;
                }
                try {
                    long ts = Long.parseLong(part);
                    if (ts >= cutoff && ts <= now) {
                        count++;
                        if (ts < earliest) {
                            earliest = ts;
                        }
                    }
                } catch (NumberFormatException ignored) {
                    // Ignore malformed token.
                }
            }
            if (count == 0) {
                return 0f;
            }
            float spanMinutes = Math.max(1f, (now - earliest) / 60000f);
            return count / spanMinutes;
        }
    }

    /**
     * Returns exactly 7 ordered DailyRecord entries (6 days ago -> Today).
     */
    @NonNull
    public List<DailyRecord> getLast7DaysHistory() {
        synchronized (LOCK) {
            ensureDateCurrent();
            Map<String, DailyRecord> map = readHistoryMap();
            int limit = getDailyLimit();
            String todayKey = getTodayKey();
            map.put(todayKey, new DailyRecord(
                    todayKey,
                    getTodayCount(),
                    getReelsCount(),
                    getShortsCount(),
                    limit
            ));

            List<DailyRecord> result = new ArrayList<>(7);
            LocalDate today = LocalDate.now();
            for (int daysAgo = 6; daysAgo >= 0; daysAgo--) {
                String key = today.minusDays(daysAgo).format(DATE_KEY_FORMATTER);
                DailyRecord record = map.get(key);
                if (record == null) {
                    record = new DailyRecord(key, 0, 0, 0, limit);
                }
                result.add(record);
            }
            return result;
        }
    }

    public void recordProofSubmission(@NonNull String note) {
        synchronized (LOCK) {
            ensureDateCurrent();
            int minutes = getBonusDurationMinutes();
            long bonusDurationMs = minutes * 60_000L;
            int currentBonus = Math.max(0, prefs.getInt(KEY_RECLAIMED_MINUTES, 0));
            prefs.edit()
                    .putString(KEY_LAST_PROOF_NOTE, note.trim())
                    .putLong(KEY_LAST_PROOF_TIME, System.currentTimeMillis())
                    .putInt(KEY_RECLAIMED_MINUTES, currentBonus + minutes)
                    .putLong(KEY_BONUS_DURATION_TOTAL_MS, bonusDurationMs)
                    .putLong(KEY_BONUS_UNTIL_TIMESTAMP, System.currentTimeMillis() + bonusDurationMs)
                    .putBoolean(KEY_IS_BLOCKED_TODAY, false)
                    .apply();
        }
    }

    @NonNull
    public String buildShareableSummaryText() {
        PetType pet = getSelectedPet();
        int count = getTodayCount();
        int limit = getDailyLimit();
        int reels = getReelsCount();
        int shorts = getShortsCount();
        int spent = getEstimatedMinutesSpent();
        int reclaimed = getReclaimedMinutes();
        int streak = getCleanStreakDays();
        String goal = getUserGoal();
        PetState state = PetState.forProgress(pet, count, limit);

        StringBuilder sb = new StringBuilder();
        sb.append("Drowsy • Daily Focus Card (").append(getTodayKey()).append(")\n");
        sb.append("Companion: ").append(pet.getId()).append(" — ").append(state.getLevelBadgeText()).append("\n");
        if (!goal.isEmpty()) {
            sb.append("Goal: ").append(goal).append("\n");
        }
        sb.append("Short-form today: ").append(count).append(" / ").append(limit)
                .append(" (IG Reels: ").append(reels).append(", YT Shorts: ").append(shorts).append(")\n");
        sb.append("Est. spent: ").append(spent).append(" min • Reclaimed: ").append(reclaimed)
                .append(" min • Clean streak: ").append(streak).append(" day(s)");
        return sb.toString();
    }

    private void syncTodayHistorySnapshot() {
        String today = getTodayKey();
        Map<String, DailyRecord> history = readHistoryMap();
        history.put(today, new DailyRecord(
                today,
                Math.max(0, prefs.getInt(KEY_TODAY_COUNT, 0)),
                Math.max(0, prefs.getInt(KEY_REELS_COUNT, 0)),
                Math.max(0, prefs.getInt(KEY_SHORTS_COUNT, 0)),
                clampLimit(prefs.getInt(KEY_DAILY_LIMIT, DEFAULT_DAILY_LIMIT))
        ));
        prefs.edit().putString(KEY_DAILY_HISTORY_JSON, serializeHistory(history)).apply();
    }

    @NonNull
    private Map<String, DailyRecord> readHistoryMap() {
        Map<String, DailyRecord> map = new HashMap<>();
        String json = prefs.getString(KEY_DAILY_HISTORY_JSON, "[]");
        if (TextUtils.isEmpty(json)) {
            return map;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String date = obj.optString("date", "");
                if (date.isEmpty()) {
                    continue;
                }
                map.put(date, new DailyRecord(
                        date,
                        obj.optInt("count", 0),
                        obj.optInt("reels", 0),
                        obj.optInt("shorts", 0),
                        obj.optInt("limit", DEFAULT_DAILY_LIMIT)
                ));
            }
        } catch (JSONException ignored) {
            // Return empty map if corrupted.
        }
        return map;
    }

    @NonNull
    private static String serializeHistory(@NonNull Map<String, DailyRecord> map) {
        List<String> keys = new ArrayList<>(map.keySet());
        keys.sort(String::compareTo);
        while (keys.size() > MAX_HISTORY_DAYS) {
            keys.remove(0);
        }
        JSONArray array = new JSONArray();
        for (String key : keys) {
            DailyRecord r = map.get(key);
            if (r == null) {
                continue;
            }
            JSONObject obj = new JSONObject();
            try {
                obj.put("date", r.date);
                obj.put("count", r.count);
                obj.put("reels", r.reels);
                obj.put("shorts", r.shorts);
                obj.put("limit", r.limit);
                array.put(obj);
            } catch (JSONException ignored) {
                // Skip invalid entry.
            }
        }
        return array.toString();
    }

    public static float getProgressFraction(int todayCount, int dailyLimit) {
        int safeLimit = Math.max(1, dailyLimit);
        return Math.min(1f, Math.max(0, todayCount) / (float) safeLimit);
    }

    @NonNull
    public PetState getCurrentPetState() {
        return PetState.forProgress(getSelectedPet(), getTodayCount(), getDailyLimit());
    }

    @NonNull
    private static String appendScrollTimestamp(@NonNull String existing, long now) {
        long cutoff = now - PACE_WINDOW_MS;
        List<Long> kept = new ArrayList<>();
        if (!TextUtils.isEmpty(existing)) {
            for (String part : existing.split(",")) {
                if (part.isEmpty()) {
                    continue;
                }
                try {
                    long ts = Long.parseLong(part);
                    if (ts >= cutoff && ts <= now) {
                        kept.add(ts);
                    }
                } catch (NumberFormatException ignored) {
                    // Ignore malformed token.
                }
            }
        }
        kept.add(now);
        while (kept.size() > MAX_STORED_TIMESTAMPS) {
            kept.remove(0);
        }
        StringBuilder sb = new StringBuilder(kept.size() * 14);
        for (int i = 0; i < kept.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(kept.get(i));
        }
        return sb.toString();
    }

    public static boolean isOverlayPermissionGranted(@NonNull Context context) {
        return Settings.canDrawOverlays(context);
    }

    public static boolean isAccessibilityServiceEnabled(@NonNull Context context) {
        String enabledServices = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (TextUtils.isEmpty(enabledServices)) {
            return false;
        }

        String expectedPackage = context.getPackageName();
        String expectedClass = ReelsCounterService.class.getName();

        TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
        splitter.setString(enabledServices);
        while (splitter.hasNext()) {
            String entry = splitter.next();
            ComponentName component = ComponentName.unflattenFromString(entry);
            if (component != null
                    && expectedPackage.equals(component.getPackageName())
                    && expectedClass.equals(component.getClassName())) {
                return true;
            }
        }
        return false;
    }
}
