package com.reelpulse.app;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Generates goal-tailored sarcastic guilt lines and medium-sized proof tasks
 * based on the user's personal goal.
 */
public final class GuiltMessageEngine {

    public static final String[] GOAL_PRESETS = new String[]{
            "9.5 CGPA",
            "Build body",
            "Crack internship",
            "Ship side project",
            "Read daily"
    };

    private static final String[] GOAL_GUILT_LINES = new String[]{
            "Very nice. Keep scrolling—your '%s' is definitely going to achieve itself.",
            "Another swipe? Someone else is grinding for '%s' while you're collecting pixels.",
            "Speedrunning distractions like '%s' is a side quest you skipped.",
            "Bold strategy: ignoring '%s' one 15-second clip at a time.",
            "Your future self looking at '%s' is deeply disappointed right now.",
            "Oh sure, the algorithm will totally put '%s' on your resume."
    };

    private static final String[] DEFAULT_GUILT_LINES = new String[]{
            "Very nice. Keep scrolling—your goals are definitely going to achieve themselves.",
            "Another swipe? Someone else is locking in while you're collecting pixels.",
            "Speedrunning brainrot like your future self won't notice.",
            "Bold strategy: trading real hours for 15-second clips you'll forget in 10 seconds.",
            "Your focus meter just flatlined. Maybe close the app?",
            "Spoiler: the next video isn't going to change your life either."
    };

    private GuiltMessageEngine() {
    }

    /**
     * Returns true when a sarcastic guilt line should fire (every 3 scrolls past the limit).
     */
    public static boolean shouldShowGuiltLine(int todayCount, int dailyLimit) {
        int overBy = todayCount - Math.max(1, dailyLimit);
        return overBy > 0 && (overBy % 3 == 0);
    }

    @NonNull
    public static String getGuiltLine(@Nullable String rawGoal, int seedIndex) {
        String goal = sanitizeGoal(rawGoal);
        int idx = Math.abs(seedIndex);
        if (goal.isEmpty()) {
            return DEFAULT_GUILT_LINES[idx % DEFAULT_GUILT_LINES.length];
        }
        String template = GOAL_GUILT_LINES[idx % GOAL_GUILT_LINES.length];
        return String.format(Locale.US, template, goal);
    }

    @NonNull
    public static String getBlockedNotice(@Nullable String rawGoal, @NonNull String blockMode) {
        String goal = sanitizeGoal(rawGoal);
        String scope = ReelStatsManager.BLOCK_MODE_FULL_APP.equals(blockMode)
                ? "Instagram & YouTube are"
                : "Reels & Shorts are";
        if (goal.isEmpty()) {
            return scope + " blocked for today. Time to touch real life!";
        }
        return scope + " blocked for today. Go work on '" + goal + "'!";
    }

    /**
     * Generates a realistic medium-sized task tied to the user's goal
     * (neither trivial like "drink water" nor overwhelming like "study 5 hours").
     */
    @NonNull
    public static String generateMediumTask(@Nullable String rawGoal) {
        String goal = sanitizeGoal(rawGoal);
        if (goal.isEmpty()) {
            return "Complete 15 focused minutes on your top priority right now, "
                    + "then write 3 concrete bullet points of what you finished "
                    + "(optionally attach a quick proof photo).";
        }

        String lower = goal.toLowerCase(Locale.US);
        if (containsAny(lower, "cgpa", "gpa", "exam", "study", "grade", "test", "gate", "jee", "neet", "sat", "college")) {
            return "Complete 15 focused minutes or solve 3 practice questions toward '" + goal
                    + "' with your phone away. Write 3 bullet points summarizing the concepts or problems you finished "
                    + "(optionally attach a photo of your notes).";
        }
        if (containsAny(lower, "intern", "job", "dsa", "code", "coding", "leetcode", "interview", "dev", "project", "app", "ship", "career")) {
            return "Finish 15 focused minutes, 2 DSA problems, or 1 small working commit toward '" + goal
                    + "'. List 3 concrete bullet points of what you solved or built "
                    + "(optionally attach a screenshot/photo).";
        }
        if (containsAny(lower, "body", "gym", "workout", "fitness", "abs", "weight", "run", "muscle", "health", "strength", "fit")) {
            return "Knock out 3 solid sets (e.g., push-ups, squats, or planks) or a 15-minute brisk walk/mobility session toward '"
                    + goal + "'. Log 3 short bullet points of what you did "
                    + "(optionally attach a proof photo).";
        }
        if (containsAny(lower, "read", "book", "write", "journal", "learn", "skill", "language", "art", "music", "design")) {
            return "Spend 15 uninterrupted minutes practicing or reading 10 pages toward '" + goal
                    + "'. Write 3 concrete takeaways or milestones you completed "
                    + "(optionally attach a proof photo).";
        }

        return "Complete 15 focused minutes or 3 concrete steps/sets toward '" + goal
                + "' and write 3 bullet points of what you accomplished "
                + "(optionally attach a proof photo).";
    }

    @NonNull
    public static String sanitizeGoal(@Nullable String rawGoal) {
        if (rawGoal == null) {
            return "";
        }
        return rawGoal.trim().replaceAll("\\s+", " ");
    }

    private static boolean containsAny(@NonNull String text, @NonNull String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
