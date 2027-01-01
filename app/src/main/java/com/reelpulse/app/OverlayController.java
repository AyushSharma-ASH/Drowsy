package com.reelpulse.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Manages three independent frosted-glass overlay windows:
 *  1. Compact top-right companion pill (+ Binge Alert banner, Guilt banner, Level 5 nudge card)
 *  2. Standalone centered Blocked / Focus Popup Card (remains visible after BACK / HOME kicks)
 *  3. Optional Pre-Entry Mindful Pause Card (4-second breathing check before Reels/Shorts)
 */
public final class OverlayController {

    private static final String TAG = "DrowsyService";

    public interface OverlayActionListener {
        void onPauseNowClicked();

        void onOpenTaskClicked();

        void onBackToHomeClicked();

        void onMindfulPauseContinue();

        void onMindfulPauseStepBack();

        void onClosePillClicked();
    }

    private static final int MARGIN_HORIZONTAL_DP = 12;
    private static final int MARGIN_TOP_DP = 12;
    private static final int PROGRESS_MAX = 1000;

    private static final long ENTRANCE_DURATION_MS = 200L;
    private static final long EXIT_DURATION_MS = 140L;
    private static final long COLOR_ANIM_DURATION_MS = 260L;
    private static final long GUILT_AUTO_HIDE_MS = 4500L;
    private static final long BINGE_AUTO_HIDE_MS = 4000L;
    private static final long BLOCKED_POPUP_AUTO_HIDE_MS = 9000L;
    private static final long MINDFUL_PAUSE_DURATION_MS = 4000L;

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private final WindowManager windowManager;
    @Nullable
    private OverlayActionListener actionListener;

    // Window 1: Compact pill + inline banners
    @Nullable
    private View containerView;
    @Nullable
    private View pillRootView;
    @Nullable
    private PetView miniPetView;
    @Nullable
    private TextView countTextView;
    @Nullable
    private ProgressBar paceProgressBar;

    @Nullable
    private View bingeBannerView;
    @Nullable
    private TextView bingeMessageTextView;

    @Nullable
    private View guiltBannerView;
    @Nullable
    private TextView guiltMessageTextView;

    @Nullable
    private View nudgeCardView;
    @Nullable
    private PetView cardPetView;
    @Nullable
    private TextView nudgeTitleTextView;
    @Nullable
    private TextView nudgeStateTextView;
    @Nullable
    private TextView nudgeMessageTextView;
    @Nullable
    private ProgressBar nudgeProgressBar;
    @Nullable
    private TextView btnPauseNow;

    // Window 2: Standalone Blocked / Focus Popup Card
    @Nullable
    private View blockedPopupView;
    @Nullable
    private PetView blockedPetView;
    @Nullable
    private TextView blockedMessageTextView;

    // Window 3: Pre-Entry Mindful Pause Card
    @Nullable
    private View pausePopupView;
    @Nullable
    private PetView pausePetView;
    @Nullable
    private TextView pauseMessageTextView;
    @Nullable
    private ProgressBar pauseCountdownBar;
    @Nullable
    private TextView btnPauseContinue;

    @Nullable
    private ValueAnimator colorAnimator;
    @Nullable
    private ValueAnimator progressAnimator;
    @Nullable
    private ValueAnimator overLimitPulseAnimator;
    @Nullable
    private ValueAnimator pauseCountdownAnimator;

    private final Runnable hideGuiltRunnable = this::hideGuiltBanner;
    private final Runnable hideBingeRunnable = this::hideBingeBanner;
    private final Runnable hideBlockedRunnable = this::hideBlockedPopup;

    private boolean isAttached = false;
    private boolean isHiding = false;
    private boolean isExpanded = false;
    private boolean isBlockedPopupAttached = false;
    private boolean isPausePopupAttached = false;
    private boolean level5AlertDismissed = false;

    private int lastDisplayedCount = -1;
    private int lastDisplayedLevel = 0;
    @ColorInt
    private int currentBgColor = 0xD91B5E20;

    public OverlayController(@NonNull Context context) {
        this.context = context;
        this.windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    public void setOverlayActionListener(@Nullable OverlayActionListener listener) {
        this.actionListener = listener;
    }

    public boolean isShowing() {
        return isOverlayVisible();
    }

    public boolean isOverlayVisible() {
        return isPillReallyAttached()
                && containerView != null
                && containerView.getVisibility() == View.VISIBLE
                && !isHiding;
    }

    public boolean isBlockedPopupShowing() {
        return blockedPopupView != null
                && isBlockedPopupAttached
                && blockedPopupView.getParent() != null;
    }

    public boolean isMindfulPauseShowing() {
        return pausePopupView != null
                && isPausePopupAttached
                && pausePopupView.getParent() != null;
    }

    public boolean isPillReallyAttached() {
        return containerView != null
                && isAttached
                && containerView.getParent() != null
                && containerView.getWindowToken() != null;
    }

    public boolean ensureOverlayAttached() {
        boolean canDraw = Settings.canDrawOverlays(context);
        if (!canDraw) {
            Log.w(TAG, "Missing SYSTEM_ALERT_WINDOW permission");
            detachOnPermissionRevokedOrDestroy();
            return false;
        }
        if (windowManager == null) {
            return false;
        }

        ensureViewInflated();
        if (containerView == null) {
            return false;
        }
        // Attach ONCE — keep attached across tab & app switches and toggle VISIBLE / GONE.
        if (isAttached && containerView.getParent() != null && containerView.getWindowToken() != null) {
            return true;
        }
        if (isAttached && containerView.getParent() != null) {
            // Already added to WindowManager and awaiting window token on first frame.
            return true;
        }

        return attachPillWithRecovery();
    }

    private boolean attachPillWithRecovery() {
        if (windowManager == null) {
            return false;
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            ensureViewInflated();
            if (containerView == null) {
                return false;
            }
            if (containerView.getParent() != null) {
                try {
                    windowManager.removeViewImmediate(containerView);
                } catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
                    // Safe to ignore.
                }
            }
            isAttached = false;
            isHiding = false;

            try {
                // Always attach hidden first; show() explicitly switches to VISIBLE.
                containerView.setVisibility(View.GONE);
                windowManager.addView(containerView, createPillLayoutParams());
                isAttached = true;
                isHiding = false;
                return true;
            } catch (WindowManager.BadTokenException | IllegalStateException e) {
                Log.w(TAG, "ensureOverlayAttached addView attempt " + (attempt + 1)
                        + " failed (" + e.getClass().getSimpleName() + "): " + e.getMessage());
                isAttached = false;
                isHiding = false;
                if (attempt == 0) {
                    resetPillViews();
                }
            } catch (SecurityException | IllegalArgumentException e) {
                Log.w(TAG, "ensureOverlayAttached addView failed: " + e.getMessage());
                isAttached = false;
                isHiding = false;
                return false;
            }
        }
        return false;
    }

    public void repositionOverlay() {
        if (windowManager == null) {
            return;
        }
        if (isPillReallyAttached() && containerView != null) {
            try {
                windowManager.updateViewLayout(containerView, createPillLayoutParams());
            } catch (WindowManager.BadTokenException | IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "repositionOverlay pill updateViewLayout failed, recovering: " + e.getMessage());
                isAttached = false;
                if (Settings.canDrawOverlays(context)) {
                    ensureOverlayAttached();
                }
            }
        }
        if (isBlockedPopupShowing() && blockedPopupView != null) {
            try {
                windowManager.updateViewLayout(blockedPopupView, createCenteredPopupLayoutParams());
            } catch (WindowManager.BadTokenException | IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "repositionOverlay blocked popup failed: " + e.getMessage());
                isBlockedPopupAttached = false;
            }
        }
        if (isMindfulPauseShowing() && pausePopupView != null) {
            try {
                windowManager.updateViewLayout(pausePopupView, createCenteredPopupLayoutParams());
            } catch (WindowManager.BadTokenException | IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "repositionOverlay pause popup failed: " + e.getMessage());
                isPausePopupAttached = false;
            }
        }
    }

    public void show(@NonNull PetType petType, int todayCount, int dailyLimit) {
        show(petType, todayCount, dailyLimit, 0L, 0L);
    }

    public void show(@NonNull PetType petType, int todayCount, int dailyLimit, long bonusRemainingMs) {
        show(petType, todayCount, dailyLimit, bonusRemainingMs, 0L);
    }

    public void show(
            @NonNull PetType petType,
            int todayCount,
            int dailyLimit,
            long bonusRemainingMs,
            long totalBonusMs
    ) {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Missing SYSTEM_ALERT_WINDOW permission");
            hideImmediately();
            return;
        }
        if (windowManager == null) {
            return;
        }

        boolean wasVisible = containerView != null
                && containerView.getVisibility() == View.VISIBLE
                && !isHiding;

        if (!ensureOverlayAttached() || containerView == null) {
            return;
        }

        PetThemeManager.PetTheme theme = PetThemeManager.getTheme(petType);

        if (isHiding) {
            containerView.animate().setListener(null).cancel();
            isHiding = false;
            containerView.setVisibility(View.VISIBLE);
            animateEntrance();
        } else if (!wasVisible) {
            collapseCardImmediate();
            hideGuiltBannerImmediate();
            hideBingeBannerImmediate();
            resetPillColorImmediate(theme.overlayPillBg);
            containerView.setVisibility(View.VISIBLE);
            containerView.setAlpha(0f);
            containerView.setTranslationY(-dpToPx(10));
            containerView.setScaleX(0.85f);
            containerView.setScaleY(0.85f);
            animateEntrance();
        }

        update(petType, todayCount, dailyLimit, bonusRemainingMs, totalBonusMs);
    }

    public void update(@NonNull PetType petType, int todayCount, int dailyLimit) {
        update(petType, todayCount, dailyLimit, 0L, 0L);
    }

    public void update(@NonNull PetType petType, int todayCount, int dailyLimit, long bonusRemainingMs) {
        update(petType, todayCount, dailyLimit, bonusRemainingMs, 0L);
    }

    public void update(
            @NonNull PetType petType,
            int todayCount,
            int dailyLimit,
            long bonusRemainingMs,
            long totalBonusMs
    ) {
        if (!isPillReallyAttached() || countTextView == null) {
            return;
        }
        if (!Settings.canDrawOverlays(context)) {
            hideImmediately();
            return;
        }

        int safeLimit = Math.max(1, dailyLimit);
        int safeCount = Math.max(0, todayCount);
        boolean bonusActive = bonusRemainingMs > 0L;
        long effectiveTotalBonusMs = totalBonusMs > 0L
                ? totalBonusMs
                : new ReelStatsManager(context).getBonusDurationTotalMs();

        // During bonus mode, drive pet tier (1..5) and progress bar from ELAPSED BONUS TIME!
        float fraction = bonusActive
                ? ReelStatsManager.computeBonusElapsedRatio(bonusRemainingMs, effectiveTotalBonusMs)
                : ReelStatsManager.getProgressFraction(safeCount, safeLimit);
        int displayLevel = bonusActive
                ? ReelStatsManager.computeBonusPetLevel(bonusRemainingMs, effectiveTotalBonusMs)
                : PetState.computeLevel(safeCount, safeLimit);
        PetState state = PetState.forLevel(petType, displayLevel);
        PetThemeManager.PetTheme theme = PetThemeManager.getTheme(petType);

        boolean didIncrement = lastDisplayedCount >= 0 && safeCount > lastDisplayedCount;
        boolean enteredLevel5 = !bonusActive && state.isOverLimit() && lastDisplayedLevel < PetState.LEVEL_5;
        if (!state.isOverLimit() || bonusActive) {
            level5AlertDismissed = false;
        }
        lastDisplayedCount = safeCount;
        lastDisplayedLevel = displayLevel;

        // Display live bonus timer "⏱ MM:SS • <count>" when bonus scroll mode is active!
        if (bonusActive) {
            countTextView.setText("⏱ " + ReelStatsManager.formatBonusRemaining(bonusRemainingMs) + " • " + safeCount);
            countTextView.setTextColor(displayLevel >= PetState.LEVEL_4 ? 0xFFFF8A80 : theme.primaryAccent);
        } else {
            countTextView.setText(context.getString(
                    R.string.overlay_pill_format,
                    safeCount,
                    safeLimit,
                    state.getStatusText()
            ));
            countTextView.setTextColor(0xFFFFFFFF);
        }

        if (miniPetView != null) {
            miniPetView.setPet(petType, displayLevel, true);
        }
        if (cardPetView != null) {
            cardPetView.setPet(petType, displayLevel, true);
        }

        if (nudgeTitleTextView != null) {
            nudgeTitleTextView.setText(state.isOverLimit() && !bonusActive
                    ? context.getString(R.string.alert_card_title)
                    : context.getString(petType.getNameRes()));
        }
        if (nudgeStateTextView != null) {
            nudgeStateTextView.setText(bonusActive
                    ? "Bonus Tier " + displayLevel + " • " + ReelStatsManager.formatBonusRemaining(bonusRemainingMs)
                    : state.getLevelBadgeText());
            nudgeStateTextView.setTextColor(displayLevel >= PetState.LEVEL_4 && bonusActive ? 0xFFFF8A80 : theme.primaryAccent);
        }
        if (nudgeMessageTextView != null) {
            int bonusMins = Math.max(1, Math.round(effectiveTotalBonusMs / 60_000f));
            nudgeMessageTextView.setText(bonusActive
                    ? bonusMins + "-min bonus active. Counting continues!"
                    : (state.isOverLimit()
                    ? context.getString(R.string.alert_card_body)
                    : context.getString(R.string.alert_card_body_gentle)));
        }
        if (btnPauseNow != null) {
            btnPauseNow.setTextColor(theme.onPrimary);
            btnPauseNow.setBackground(PetThemeManager.createGlassPill(context, theme, true));
        }

        boolean urgentStyle = (state.isOverLimit() && !bonusActive)
                || (bonusActive && displayLevel >= PetState.LEVEL_4);
        applyThemedPillSurface(theme, urgentStyle);
        applyThemedCardSurface(nudgeCardView, theme);

        int targetProgress = Math.round(fraction * PROGRESS_MAX);
        animateProgress(targetProgress);
        applyProgressColor(paceProgressBar, theme, urgentStyle);
        applyProgressColor(nudgeProgressBar, theme, urgentStyle);

        updateOverLimitPulse(state.isOverLimit() && !bonusActive);

        if (didIncrement) {
            animateCountBump();
            if (miniPetView != null) {
                miniPetView.playReactionBounce();
            }
            if (isExpanded && cardPetView != null) {
                cardPetView.playReactionBounce();
            }
        }

        if (enteredLevel5 && !level5AlertDismissed && !isExpanded) {
            expandCardAnimated();
        }
    }

    // =========================================================================
    // WINDOW 2: BLOCKED / FOCUS OVERLAY CARD
    // =========================================================================
    public void showBlockedFocusPopup(
            @NonNull PetType petType,
            @NonNull String userGoal,
            @NonNull String blockMode
    ) {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Missing SYSTEM_ALERT_WINDOW permission");
            return;
        }
        if (windowManager == null) {
            return;
        }
        hideMindfulPausePopupImmediate();
        ensureBlockedPopupInflated();
        if (blockedPopupView == null) {
            return;
        }

        PetThemeManager.PetTheme theme = PetThemeManager.getTheme(petType);
        applyThemedCardSurface(blockedPopupView, theme);

        if (blockedPetView != null) {
            blockedPetView.setPet(petType, PetState.LEVEL_5, true);
            blockedPetView.playReactionBounce();
        }
        if (blockedMessageTextView != null) {
            String notice = GuiltMessageEngine.getBlockedNotice(userGoal, blockMode);
            String quote = GuiltMessageEngine.getGuiltLine(userGoal, (int) (System.currentTimeMillis() / 1000L));
            blockedMessageTextView.setText(notice + "\n\n“" + quote + "”");
        }

        mainHandler.removeCallbacks(hideBlockedRunnable);

        if (!isBlockedPopupShowing()) {
            boolean added = false;
            for (int attempt = 0; attempt < 2; attempt++) {
                ensureBlockedPopupInflated();
                if (blockedPopupView == null) {
                    return;
                }
                if (blockedPopupView.getParent() != null) {
                    try {
                        windowManager.removeViewImmediate(blockedPopupView);
                    } catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
                        // Safe to ignore.
                    }
                }
                try {
                    blockedPopupView.setAlpha(0f);
                    blockedPopupView.setScaleX(0.85f);
                    blockedPopupView.setScaleY(0.85f);
                    windowManager.addView(blockedPopupView, createCenteredPopupLayoutParams());
                    isBlockedPopupAttached = true;
                    added = true;
                    break;
                } catch (WindowManager.BadTokenException | IllegalStateException e) {
                    Log.w(TAG, "showBlockedFocusPopup attempt " + (attempt + 1)
                            + " failed (" + e.getClass().getSimpleName() + "): " + e.getMessage());
                    isBlockedPopupAttached = false;
                    if (attempt == 0) {
                        blockedPopupView = null;
                        blockedPetView = null;
                        blockedMessageTextView = null;
                    }
                } catch (SecurityException | IllegalArgumentException e) {
                    Log.w(TAG, "showBlockedFocusPopup failed: " + e.getMessage());
                    isBlockedPopupAttached = false;
                    return;
                }
            }
            if (!added) {
                return;
            }
        }

        blockedPopupView.setVisibility(View.VISIBLE);
        blockedPopupView.animate().cancel();
        blockedPopupView.animate()
                .setListener(null)
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(220L)
                .setInterpolator(new OvershootInterpolator(1.25f))
                .start();

        mainHandler.postDelayed(hideBlockedRunnable, BLOCKED_POPUP_AUTO_HIDE_MS);
    }

    public void hideBlockedPopup() {
        mainHandler.removeCallbacks(hideBlockedRunnable);
        if (blockedPopupView == null || windowManager == null) {
            isBlockedPopupAttached = false;
            return;
        }
        if (!isBlockedPopupShowing()) {
            isBlockedPopupAttached = false;
            return;
        }
        final View view = blockedPopupView;
        view.animate().cancel();
        view.animate()
                .alpha(0f)
                .scaleX(0.90f)
                .scaleY(0.90f)
                .setDuration(140L)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        detachBlockedPopupSafely(view);
                    }
                })
                .start();
    }

    private void hideBlockedPopupImmediate() {
        mainHandler.removeCallbacks(hideBlockedRunnable);
        if (blockedPopupView != null) {
            blockedPopupView.animate().setListener(null).cancel();
            detachBlockedPopupSafely(blockedPopupView);
        } else {
            isBlockedPopupAttached = false;
        }
    }

    private void detachBlockedPopupSafely(@NonNull View view) {
        if (windowManager == null) {
            isBlockedPopupAttached = false;
            return;
        }
        try {
            if (view.getParent() != null) {
                windowManager.removeViewImmediate(view);
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Already detached.
        } finally {
            isBlockedPopupAttached = false;
        }
    }

    // =========================================================================
    // WINDOW 3: PRE-ENTRY MINDFUL PAUSE (4s BREATHING CHECK)
    // =========================================================================
    public void showMindfulPausePopup(@NonNull PetType petType, @NonNull String userGoal) {
        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Missing SYSTEM_ALERT_WINDOW permission");
            return;
        }
        if (windowManager == null) {
            return;
        }
        ensurePausePopupInflated();
        if (pausePopupView == null) {
            return;
        }

        PetThemeManager.PetTheme pauseTheme = PetThemeManager.getTheme(petType);
        applyThemedCardSurface(pausePopupView, pauseTheme);
        if (pausePetView != null) {
            pausePetView.setPet(petType, PetState.LEVEL_1, true);
        }
        if (pauseMessageTextView != null) {
            String msg = userGoal.isEmpty()
                    ? context.getString(R.string.pause_overlay_body)
                    : "Breathe for 4 seconds. Does scrolling help with '" + userGoal + "' right now?";
            pauseMessageTextView.setText(msg);
        }

        if (!isMindfulPauseShowing()) {
            boolean added = false;
            for (int attempt = 0; attempt < 2; attempt++) {
                ensurePausePopupInflated();
                if (pausePopupView == null) {
                    return;
                }
                if (pausePopupView.getParent() != null) {
                    try {
                        windowManager.removeViewImmediate(pausePopupView);
                    } catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
                        // Safe to ignore.
                    }
                }
                try {
                    pausePopupView.setAlpha(0f);
                    pausePopupView.setScaleX(0.85f);
                    pausePopupView.setScaleY(0.85f);
                    windowManager.addView(pausePopupView, createCenteredPopupLayoutParams());
                    isPausePopupAttached = true;
                    added = true;
                    break;
                } catch (WindowManager.BadTokenException | IllegalStateException e) {
                    Log.w(TAG, "showMindfulPausePopup attempt " + (attempt + 1)
                            + " failed (" + e.getClass().getSimpleName() + "): " + e.getMessage());
                    isPausePopupAttached = false;
                    if (attempt == 0) {
                        pausePopupView = null;
                        pausePetView = null;
                        pauseMessageTextView = null;
                        pauseCountdownBar = null;
                        btnPauseContinue = null;
                    }
                } catch (SecurityException | IllegalArgumentException e) {
                    Log.w(TAG, "showMindfulPausePopup failed: " + e.getMessage());
                    isPausePopupAttached = false;
                    return;
                }
            }
            if (!added) {
                return;
            }
        }

        pausePopupView.setVisibility(View.VISIBLE);
        pausePopupView.animate().cancel();
        pausePopupView.animate()
                .setListener(null)
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(200L)
                .setInterpolator(new OvershootInterpolator(1.2f))
                .start();

        startMindfulPauseCountdown();
    }

    private void startMindfulPauseCountdown() {
        if (pauseCountdownAnimator != null) {
            pauseCountdownAnimator.cancel();
        }
        if (btnPauseContinue != null) {
            btnPauseContinue.setEnabled(false);
            btnPauseContinue.setClickable(false);
            btnPauseContinue.setTextColor(0xFF94A3B8);
            btnPauseContinue.setText(context.getString(R.string.btn_pause_continue, 4));
        }
        if (pauseCountdownBar != null) {
            pauseCountdownBar.setProgress(0);
        }

        pauseCountdownAnimator = ValueAnimator.ofInt(0, 100);
        pauseCountdownAnimator.setDuration(MINDFUL_PAUSE_DURATION_MS);
        pauseCountdownAnimator.setInterpolator(new LinearInterpolator());
        pauseCountdownAnimator.addUpdateListener(anim -> {
            int progress = (int) anim.getAnimatedValue();
            if (pauseCountdownBar != null) {
                pauseCountdownBar.setProgress(progress);
            }
            if (btnPauseContinue != null) {
                int remainingSec = Math.max(0, (int) Math.ceil(((100 - progress) * 4.0) / 100.0));
                if (progress < 100) {
                    btnPauseContinue.setText(context.getString(R.string.btn_pause_continue, remainingSec));
                } else {
                    btnPauseContinue.setText(R.string.btn_pause_continue_ready);
                    btnPauseContinue.setEnabled(true);
                    btnPauseContinue.setClickable(true);
                    btnPauseContinue.setTextColor(0xFFFFFFFF);
                }
            }
        });
        pauseCountdownAnimator.start();
    }

    public void hideMindfulPausePopupImmediate() {
        if (pauseCountdownAnimator != null) {
            pauseCountdownAnimator.cancel();
            pauseCountdownAnimator = null;
        }
        if (pausePopupView == null || windowManager == null) {
            isPausePopupAttached = false;
            return;
        }
        try {
            pausePopupView.animate().setListener(null).cancel();
            if (pausePopupView.getParent() != null) {
                windowManager.removeViewImmediate(pausePopupView);
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Already detached.
        } finally {
            isPausePopupAttached = false;
        }
    }

    // =========================================================================
    // INLINE BINGE & GUILT BANNERS
    // =========================================================================
    public void showBingeAlertBanner(@NonNull String message) {
        showBingeAlertBanner(PetType.NYX, message);
    }

    public void showBingeAlertBanner(@NonNull PetType petType, @NonNull String message) {
        if (!ensureOverlayAttached() || bingeBannerView == null || bingeMessageTextView == null) {
            return;
        }
        applyThemedCardSurface(bingeBannerView, PetThemeManager.getTheme(petType));
        mainHandler.removeCallbacks(hideBingeRunnable);
        bingeMessageTextView.setText(message);
        bingeBannerView.animate().cancel();
        bingeBannerView.setVisibility(View.VISIBLE);
        bingeBannerView.setAlpha(0f);
        bingeBannerView.setScaleX(0.85f);
        bingeBannerView.setScaleY(0.85f);
        bingeBannerView.setTranslationY(-dpToPx(6));
        bingeBannerView.animate()
                .setListener(null)
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(new OvershootInterpolator(1.3f))
                .start();
        mainHandler.postDelayed(hideBingeRunnable, BINGE_AUTO_HIDE_MS);
    }

    private void hideBingeBanner() {
        if (bingeBannerView == null || bingeBannerView.getVisibility() != View.VISIBLE) {
            return;
        }
        final View banner = bingeBannerView;
        banner.animate().cancel();
        banner.animate()
                .alpha(0f)
                .translationY(-dpToPx(6))
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        banner.setVisibility(View.GONE);
                    }
                })
                .start();
    }

    private void hideBingeBannerImmediate() {
        mainHandler.removeCallbacks(hideBingeRunnable);
        if (bingeBannerView != null) {
            bingeBannerView.animate().setListener(null).cancel();
            bingeBannerView.setVisibility(View.GONE);
        }
    }

    public void showGuiltBanner(@NonNull String message) {
        showGuiltBanner(PetType.NYX, message);
    }

    public void showGuiltBanner(@NonNull PetType petType, @NonNull String message) {
        if (!ensureOverlayAttached() || guiltBannerView == null || guiltMessageTextView == null) {
            return;
        }
        applyThemedCardSurface(guiltBannerView, PetThemeManager.getTheme(petType));
        mainHandler.removeCallbacks(hideGuiltRunnable);
        guiltMessageTextView.setText(message);
        guiltBannerView.animate().cancel();
        guiltBannerView.setVisibility(View.VISIBLE);
        guiltBannerView.setAlpha(0f);
        guiltBannerView.setScaleX(0.85f);
        guiltBannerView.setScaleY(0.85f);
        guiltBannerView.setTranslationY(-dpToPx(6));
        guiltBannerView.animate()
                .setListener(null)
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(new OvershootInterpolator(1.3f))
                .start();
        mainHandler.postDelayed(hideGuiltRunnable, GUILT_AUTO_HIDE_MS);
    }

    private void hideGuiltBanner() {
        if (guiltBannerView == null || guiltBannerView.getVisibility() != View.VISIBLE) {
            return;
        }
        final View banner = guiltBannerView;
        banner.animate().cancel();
        banner.animate()
                .alpha(0f)
                .translationY(-dpToPx(6))
                .setDuration(160L)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        banner.setVisibility(View.GONE);
                    }
                })
                .start();
    }

    private void hideGuiltBannerImmediate() {
        mainHandler.removeCallbacks(hideGuiltRunnable);
        if (guiltBannerView != null) {
            guiltBannerView.animate().setListener(null).cancel();
            guiltBannerView.setVisibility(View.GONE);
        }
    }

    /**
     * Smoothly hides the pill by switching visibility to GONE (keeps view attached to WindowManager
     * to eliminate addView/removeView flashing and BadTokenException churn).
     */
    public void hide() {
        if (containerView == null || containerView.getVisibility() != View.VISIBLE) {
            isHiding = false;
            return;
        }
        if (isHiding) {
            return;
        }
        stopOverLimitPulse();
        collapseCardImmediate();
        hideGuiltBannerImmediate();
        hideBingeBannerImmediate();
        isHiding = true;
        final View viewToHide = containerView;
        viewToHide.animate().cancel();
        viewToHide.animate()
                .alpha(0f)
                .translationY(-dpToPx(8))
                .scaleX(0.85f)
                .scaleY(0.85f)
                .setDuration(EXIT_DURATION_MS)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (isHiding) {
                            isHiding = false;
                            viewToHide.setVisibility(View.GONE);
                        }
                    }
                })
                .start();
    }

    /**
     * Immediately hides the pill via View.GONE without detaching from WindowManager.
     */
    public void hideImmediately() {
        cancelRunningAnimators();
        collapseCardImmediate();
        hideGuiltBannerImmediate();
        hideBingeBannerImmediate();
        isHiding = false;
        if (containerView != null) {
            containerView.animate().setListener(null).cancel();
            containerView.setAlpha(0f);
            containerView.setVisibility(View.GONE);
        }
    }

    private void detachOnPermissionRevokedOrDestroy() {
        cancelRunningAnimators();
        collapseCardImmediate();
        hideGuiltBannerImmediate();
        hideBingeBannerImmediate();
        isHiding = false;
        if (containerView != null) {
            containerView.animate().setListener(null).cancel();
            detachViewSafely(containerView);
        } else {
            isAttached = false;
        }
    }

    public void destroy() {
        mainHandler.removeCallbacksAndMessages(null);
        detachOnPermissionRevokedOrDestroy();
        hideBlockedPopupImmediate();
        hideMindfulPausePopupImmediate();
        containerView = null;
        pillRootView = null;
        miniPetView = null;
        countTextView = null;
        paceProgressBar = null;
        bingeBannerView = null;
        bingeMessageTextView = null;
        guiltBannerView = null;
        guiltMessageTextView = null;
        nudgeCardView = null;
        cardPetView = null;
        nudgeTitleTextView = null;
        nudgeStateTextView = null;
        nudgeMessageTextView = null;
        nudgeProgressBar = null;
        btnPauseNow = null;
        blockedPopupView = null;
        blockedPetView = null;
        blockedMessageTextView = null;
        pausePopupView = null;
        pausePetView = null;
        pauseMessageTextView = null;
        pauseCountdownBar = null;
        btnPauseContinue = null;
        lastDisplayedCount = -1;
        lastDisplayedLevel = 0;
        level5AlertDismissed = false;
    }

    private void detachViewSafely(@NonNull View view) {
        isHiding = false;
        if (windowManager == null) {
            isAttached = false;
            return;
        }
        try {
            if (view.getParent() != null) {
                windowManager.removeViewImmediate(view);
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Already detached.
        } finally {
            isAttached = false;
        }
    }

    private void resetPillViews() {
        containerView = null;
        pillRootView = null;
        miniPetView = null;
        countTextView = null;
        paceProgressBar = null;
        bingeBannerView = null;
        bingeMessageTextView = null;
        guiltBannerView = null;
        guiltMessageTextView = null;
        nudgeCardView = null;
        cardPetView = null;
        nudgeTitleTextView = null;
        nudgeStateTextView = null;
        nudgeMessageTextView = null;
        nudgeProgressBar = null;
        btnPauseNow = null;
        isAttached = false;
        isHiding = false;
        isExpanded = false;
    }

    private void ensureViewInflated() {
        if (containerView != null) {
            return;
        }
        View view;
        try {
            LayoutInflater inflater = LayoutInflater.from(context);
            view = inflater.inflate(R.layout.overlay_pill, null);
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to inflate overlay_pill.xml: " + e.getMessage(), e);
            resetPillViews();
            return;
        }
        if (view == null) {
            Log.e(TAG, "overlay_pill.xml inflated to null");
            return;
        }
        containerView = view;

        pillRootView = view.findViewById(R.id.overlay_pill_root);
        View btnClosePill = view.findViewById(R.id.btn_overlay_close_pill);
        miniPetView = view.findViewById(R.id.pet_overlay_mini);
        countTextView = view.findViewById(R.id.tv_overlay_count);
        paceProgressBar = view.findViewById(R.id.pb_overlay_pace);

        bingeBannerView = view.findViewById(R.id.overlay_binge_banner);
        bingeMessageTextView = view.findViewById(R.id.tv_binge_message);

        guiltBannerView = view.findViewById(R.id.overlay_guilt_banner);
        guiltMessageTextView = view.findViewById(R.id.tv_guilt_message);

        nudgeCardView = view.findViewById(R.id.overlay_nudge_card);
        cardPetView = view.findViewById(R.id.pet_overlay_card);
        nudgeTitleTextView = view.findViewById(R.id.tv_nudge_title);
        nudgeStateTextView = view.findViewById(R.id.tv_nudge_state);
        nudgeMessageTextView = view.findViewById(R.id.tv_nudge_message);
        nudgeProgressBar = view.findViewById(R.id.pb_nudge_progress);
        btnPauseNow = view.findViewById(R.id.btn_nudge_pause);
        TextView btnDismiss = view.findViewById(R.id.btn_nudge_dismiss);

        if (miniPetView != null) {
            miniPetView.setMiniMode(true);
            miniPetView.setAmbientAnimationEnabled(false);
        }
        if (cardPetView != null) {
            cardPetView.setMiniMode(false);
            cardPetView.setAmbientAnimationEnabled(true);
        }

        if (pillRootView != null) {
            pillRootView.setOnClickListener(v -> toggleNudgeCard());
        }
        if (btnClosePill != null) {
            btnClosePill.setOnClickListener(v -> {
                if (actionListener != null) {
                    actionListener.onClosePillClicked();
                } else {
                    hide();
                }
            });
        }
        if (bingeBannerView != null) {
            bingeBannerView.setOnClickListener(v -> hideBingeBanner());
        }
        if (guiltBannerView != null) {
            guiltBannerView.setOnClickListener(v -> hideGuiltBanner());
        }
        if (btnDismiss != null) {
            btnDismiss.setOnClickListener(v -> {
                if (lastDisplayedLevel >= PetState.LEVEL_5) {
                    level5AlertDismissed = true;
                }
                collapseCardAnimated();
            });
        }
        if (btnPauseNow != null) {
            btnPauseNow.setOnClickListener(v -> {
                collapseCardImmediate();
                hideGuiltBannerImmediate();
                hideBingeBannerImmediate();
                if (actionListener != null) {
                    actionListener.onPauseNowClicked();
                }
            });
        }
    }

    private void ensureBlockedPopupInflated() {
        if (blockedPopupView != null) {
            return;
        }
        View view;
        try {
            LayoutInflater inflater = LayoutInflater.from(context);
            view = inflater.inflate(R.layout.overlay_blocked_popup, null);
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to inflate overlay_blocked_popup.xml: " + e.getMessage(), e);
            blockedPopupView = null;
            blockedPetView = null;
            blockedMessageTextView = null;
            return;
        }
        if (view == null) {
            Log.e(TAG, "overlay_blocked_popup.xml inflated to null");
            return;
        }
        blockedPopupView = view;
        blockedPetView = view.findViewById(R.id.pet_blocked_popup);
        blockedMessageTextView = view.findViewById(R.id.tv_blocked_popup_message);
        TextView btnOpenTask = view.findViewById(R.id.btn_blocked_open_task);
        TextView btnBackHome = view.findViewById(R.id.btn_blocked_back_home);

        if (blockedPetView != null) {
            blockedPetView.setMiniMode(false);
            blockedPetView.setAmbientAnimationEnabled(true);
        }
        if (btnOpenTask != null) {
            btnOpenTask.setOnClickListener(v -> {
                hideBlockedPopupImmediate();
                if (actionListener != null) {
                    actionListener.onOpenTaskClicked();
                }
            });
        }
        if (btnBackHome != null) {
            btnBackHome.setOnClickListener(v -> {
                hideBlockedPopupImmediate();
                if (actionListener != null) {
                    actionListener.onBackToHomeClicked();
                }
            });
        }
    }

    private void ensurePausePopupInflated() {
        if (pausePopupView != null) {
            return;
        }
        View view;
        try {
            LayoutInflater inflater = LayoutInflater.from(context);
            view = inflater.inflate(R.layout.overlay_mindful_pause, null);
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to inflate overlay_mindful_pause.xml: " + e.getMessage(), e);
            pausePopupView = null;
            pausePetView = null;
            pauseMessageTextView = null;
            pauseCountdownBar = null;
            btnPauseContinue = null;
            return;
        }
        if (view == null) {
            Log.e(TAG, "overlay_mindful_pause.xml inflated to null");
            return;
        }
        pausePopupView = view;
        pausePetView = view.findViewById(R.id.pet_pause_popup);
        pauseMessageTextView = view.findViewById(R.id.tv_pause_message);
        pauseCountdownBar = view.findViewById(R.id.pb_pause_countdown);
        btnPauseContinue = view.findViewById(R.id.btn_pause_continue);
        TextView btnStepBack = view.findViewById(R.id.btn_pause_step_back);

        if (pausePetView != null) {
            pausePetView.setMiniMode(false);
            pausePetView.setAmbientAnimationEnabled(true);
        }
        if (btnStepBack != null) {
            btnStepBack.setOnClickListener(v -> {
                hideMindfulPausePopupImmediate();
                if (actionListener != null) {
                    actionListener.onMindfulPauseStepBack();
                }
            });
        }
        if (btnPauseContinue != null) {
            btnPauseContinue.setOnClickListener(v -> {
                if (btnPauseContinue != null && btnPauseContinue.isEnabled()) {
                    hideMindfulPausePopupImmediate();
                    if (actionListener != null) {
                        actionListener.onMindfulPauseContinue();
                    }
                }
            });
        }
    }

    private void toggleNudgeCard() {
        if (isExpanded) {
            if (lastDisplayedLevel >= PetState.LEVEL_5) {
                level5AlertDismissed = true;
            }
            collapseCardAnimated();
        } else {
            expandCardAnimated();
        }
    }

    private void expandCardAnimated() {
        if (nudgeCardView == null || isExpanded) {
            return;
        }
        isExpanded = true;
        nudgeCardView.animate().cancel();
        nudgeCardView.setVisibility(View.VISIBLE);
        nudgeCardView.setAlpha(0f);
        nudgeCardView.setScaleX(0.90f);
        nudgeCardView.setScaleY(0.90f);
        nudgeCardView.setTranslationY(-dpToPx(6));
        nudgeCardView.animate()
                .setListener(null)
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(new OvershootInterpolator(1.3f))
                .start();
    }

    private void collapseCardAnimated() {
        if (nudgeCardView == null || !isExpanded) {
            return;
        }
        isExpanded = false;
        final View card = nudgeCardView;
        card.animate().cancel();
        card.animate()
                .alpha(0f)
                .scaleX(0.90f)
                .scaleY(0.90f)
                .translationY(-dpToPx(6))
                .setDuration(140L)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (!isExpanded) {
                            card.setVisibility(View.GONE);
                        }
                    }
                })
                .start();
    }

    private void collapseCardImmediate() {
        isExpanded = false;
        if (nudgeCardView != null) {
            nudgeCardView.animate().setListener(null).cancel();
            nudgeCardView.setVisibility(View.GONE);
        }
    }

    private void animateEntrance() {
        if (containerView == null) {
            return;
        }
        containerView.animate()
                .setListener(null)
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(ENTRANCE_DURATION_MS)
                .setInterpolator(new OvershootInterpolator(1.3f))
                .start();
    }

    private void animateCountBump() {
        if (pillRootView == null || isHiding) {
            return;
        }
        if (pillRootView != null) {
            pillRootView.animate()
                    .setListener(null)
                    .scaleX(1.09f)
                    .scaleY(1.09f)
                    .setDuration(100L)
                    .withEndAction(() -> {
                        if (pillRootView != null && isPillReallyAttached() && !isHiding) {
                            pillRootView.animate()
                                    .scaleX(1f)
                                    .scaleY(1f)
                                    .setDuration(220L)
                                    .setInterpolator(new OvershootInterpolator(2.2f))
                                    .start();
                        }
                    })
                    .start();
        }
        if (countTextView != null) {
            countTextView.animate().cancel();
            countTextView.setScaleX(1.16f);
            countTextView.setScaleY(1.16f);
            countTextView.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(240L)
                    .setInterpolator(new OvershootInterpolator(2.4f))
                    .start();
        }
    }

    private void animateProgress(int targetProgress) {
        if (paceProgressBar == null && nudgeProgressBar == null) {
            return;
        }
        if (progressAnimator != null) {
            progressAnimator.cancel();
        }
        int start = paceProgressBar != null ? paceProgressBar.getProgress() : targetProgress;
        if (start == targetProgress) {
            if (nudgeProgressBar != null) {
                nudgeProgressBar.setProgress(targetProgress);
            }
            return;
        }
        progressAnimator = ValueAnimator.ofInt(start, targetProgress);
        progressAnimator.setDuration(240L);
        progressAnimator.setInterpolator(new DecelerateInterpolator());
        progressAnimator.addUpdateListener(anim -> {
            int val = (int) anim.getAnimatedValue();
            if (paceProgressBar != null) {
                paceProgressBar.setProgress(val);
            }
            if (nudgeProgressBar != null) {
                nudgeProgressBar.setProgress(val);
            }
        });
        progressAnimator.start();
    }

    private void applyProgressColor(@Nullable ProgressBar bar, @NonNull PetThemeManager.PetTheme theme, boolean overLimit) {
        if (bar == null) {
            return;
        }
        Drawable drawable = bar.getProgressDrawable();
        if (!(drawable instanceof LayerDrawable)) {
            return;
        }
        LayerDrawable layers = (LayerDrawable) drawable.mutate();
        Drawable progressDrawable = layers.findDrawableByLayerId(android.R.id.progress);
        if (progressDrawable instanceof ClipDrawable) {
            Drawable inner = ((ClipDrawable) progressDrawable).getDrawable();
            if (inner instanceof GradientDrawable) {
                ((GradientDrawable) inner.mutate()).setColor(
                        overLimit ? 0xFFFF5252 : theme.primaryAccent
                );
            }
        }
        Drawable bgDrawable = layers.findDrawableByLayerId(android.R.id.background);
        if (bgDrawable instanceof GradientDrawable) {
            ((GradientDrawable) bgDrawable.mutate()).setColor(
                    overLimit ? 0x55FF5252 : 0x33FFFFFF
            );
        }
    }

    private void applyThemedPillSurface(@NonNull PetThemeManager.PetTheme theme, boolean overLimit) {
        if (pillRootView == null) {
            return;
        }
        GradientDrawable pill = new GradientDrawable();
        pill.setShape(GradientDrawable.RECTANGLE);
        pill.setCornerRadius(dpToPx(999));
        pill.setColor(overLimit ? 0xE63D1214 : theme.overlayPillBg);
        pill.setStroke(
                Math.max(1, dpToPx(1)),
                overLimit ? 0xAAFF5252 : theme.borderStroke
        );
        pillRootView.setBackground(pill);
    }

    private void applyThemedCardSurface(@Nullable View cardView, @NonNull PetThemeManager.PetTheme theme) {
        if (cardView == null) {
            return;
        }
        GradientDrawable card = new GradientDrawable();
        card.setShape(GradientDrawable.RECTANGLE);
        card.setCornerRadius(dpToPx(20));
        card.setColor((0xF8 << 24) | (theme.overlayCardBg & 0x00FFFFFF));
        card.setStroke(Math.max(1, dpToPx(1)), theme.borderStroke);
        cardView.setBackground(card);
    }

    private void updateOverLimitPulse(boolean overLimit) {
        if (!overLimit) {
            stopOverLimitPulse();
            return;
        }
        if (overLimitPulseAnimator != null && overLimitPulseAnimator.isRunning()) {
            return;
        }
        overLimitPulseAnimator = ValueAnimator.ofFloat(0.65f, 1.0f);
        overLimitPulseAnimator.setDuration(550L);
        overLimitPulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        overLimitPulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        overLimitPulseAnimator.addUpdateListener(anim -> {
            float alpha = (float) anim.getAnimatedValue();
            if (paceProgressBar != null) {
                paceProgressBar.setAlpha(alpha);
            }
            if (nudgeProgressBar != null) {
                nudgeProgressBar.setAlpha(alpha);
            }
        });
        overLimitPulseAnimator.start();
    }

    private void stopOverLimitPulse() {
        if (overLimitPulseAnimator != null) {
            overLimitPulseAnimator.cancel();
            overLimitPulseAnimator = null;
        }
        if (paceProgressBar != null) {
            paceProgressBar.setAlpha(1f);
        }
        if (nudgeProgressBar != null) {
            nudgeProgressBar.setAlpha(1f);
        }
    }

    private void animatePillColor(@ColorInt int fromColor, @ColorInt int toColor) {
        if (colorAnimator != null) {
            colorAnimator.cancel();
        }
        currentBgColor = toColor;
        colorAnimator = ValueAnimator.ofArgb(fromColor, toColor);
        colorAnimator.setDuration(COLOR_ANIM_DURATION_MS);
        colorAnimator.addUpdateListener(anim -> applyPillColor((int) anim.getAnimatedValue()));
        colorAnimator.start();
    }

    private void resetPillColorImmediate(@ColorInt int color) {
        if (colorAnimator != null) {
            colorAnimator.cancel();
        }
        currentBgColor = color;
        applyPillColor(color);
    }

    private void applyPillColor(@ColorInt int color) {
        if (pillRootView == null) {
            return;
        }
        Drawable background = pillRootView.getBackground();
        if (background instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) background.mutate();
            Drawable fillLayer = layers.findDrawableByLayerId(R.id.pill_fill_layer);
            if (fillLayer instanceof GradientDrawable) {
                ((GradientDrawable) fillLayer.mutate()).setColor(color);
                return;
            }
        } else if (background instanceof GradientDrawable) {
            ((GradientDrawable) background.mutate()).setColor(color);
            return;
        }
        pillRootView.setBackgroundColor(color);
    }

    private void applyCardBackgroundColor(@Nullable View cardView, @ColorInt int overlayColor) {
        if (cardView == null) {
            return;
        }
        int cardColor = (0xF2 << 24) | (overlayColor & 0x00FFFFFF);
        Drawable bg = cardView.getBackground();
        if (bg instanceof LayerDrawable) {
            Drawable fill = ((LayerDrawable) bg.mutate()).findDrawableByLayerId(R.id.nudge_fill_layer);
            if (fill instanceof GradientDrawable) {
                ((GradientDrawable) fill.mutate()).setColor(cardColor);
            }
        }
    }

    private void cancelRunningAnimators() {
        stopOverLimitPulse();
        mainHandler.removeCallbacks(hideGuiltRunnable);
        mainHandler.removeCallbacks(hideBingeRunnable);
        if (colorAnimator != null) {
            colorAnimator.cancel();
            colorAnimator = null;
        }
        if (progressAnimator != null) {
            progressAnimator.cancel();
            progressAnimator = null;
        }
        if (pauseCountdownAnimator != null) {
            pauseCountdownAnimator.cancel();
            pauseCountdownAnimator = null;
        }
        if (pillRootView != null) {
            pillRootView.animate().cancel();
        }
        if (bingeBannerView != null) {
            bingeBannerView.animate().setListener(null).cancel();
        }
        if (guiltBannerView != null) {
            guiltBannerView.animate().setListener(null).cancel();
        }
        if (nudgeCardView != null) {
            nudgeCardView.animate().setListener(null).cancel();
        }
    }

    @NonNull
    private WindowManager.LayoutParams createPillLayoutParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.END;
        params.x = dpToPx(MARGIN_HORIZONTAL_DP);
        params.y = getStatusBarHeightPx() + dpToPx(MARGIN_TOP_DP);
        return params;
    }

    @NonNull
    private WindowManager.LayoutParams createCenteredPopupLayoutParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.CENTER;
        params.dimAmount = 0.78f;
        return params;
    }

    private int getStatusBarHeightPx() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowManager != null) {
            try {
                WindowInsets insets = windowManager.getCurrentWindowMetrics().getWindowInsets();
                return insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
            } catch (RuntimeException ignored) {
                // Fall back to default safe offset below.
            }
        }
        return dpToPx(24);
    }

    private int dpToPx(int dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp,
                context.getResources().getDisplayMetrics()
        ));
    }
}
