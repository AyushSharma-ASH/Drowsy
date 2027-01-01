package com.reelpulse.app;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Multi-platform AccessibilityService for Instagram Reels & YouTube Shorts.
 * Supports separate per-platform counts, reliable overlay re-attachment,
 * Pre-Entry Mindful Pause, 90s Binge-Velocity detector, sarcastic guilt lines,
 * and instant REELS_ONLY / FULL_APP blocking with frosted-glass popup cards.
 */
public class ReelsCounterService extends AccessibilityService {

    private static final String TAG = "DrowsyService";
    private static final String IG_DEBUG_TAG = "DrowsyIG";
    private static final long IG_DUMP_THROTTLE_MS = 1500L;
    private static final String INSTAGRAM_PACKAGE = "com.instagram.android";
    private static final String YOUTUBE_PACKAGE = "com.google.android.youtube";

    private static final long SCROLL_COOLDOWN_MS = 1500L;
    private static final long UI_STATE_REFRESH_THROTTLE_MS = 200L;
    private static final long HIDE_DEBOUNCE_MS = 550L;
    private static final long STATE_RETRY_DELAY_MS = 180L;
    private static final long BONUS_TICK_INTERVAL_MS = 1000L;
    private static final long BLOCK_ACTION_COOLDOWN_MS = 1400L;
    private static final long BLOCK_NAV_DELAY_MS = 120L;
    private static final long MINDFUL_PAUSE_COOLDOWN_MS = 60_000L;
    private static final long HEARTBEAT_INTERVAL_MS = 500L;
    private static final long PENDING_INDEX_CONFIRM_MS = 160L;
    private static final long SETTLE_SNAPSHOT_DELAY_MS = 230L;
    private static final long SCROLL_GESTURE_WINDOW_MS = 2600L;
    private static final long INDEX_TO_SNAPSHOT_SUPPRESS_MS = 950L;

    // Binge-Velocity Detector (rolling 90s window, >= 6 swipes, 20s cooldown)
    private static final long BINGE_WINDOW_MS = 90_000L;
    private static final int BINGE_THRESHOLD_SWIPES = 6;
    private static final long BINGE_POPUP_COOLDOWN_MS = 20_000L;

    private static final int MAX_TRAVERSAL_DEPTH = 24;
    private static final int MAX_TRAVERSAL_NODES = 450;
    private static final int MAX_MISSED_ACTIVE_CHECKS = 4;
    private static final int MAX_SEEN_FINGERPRINTS = 60;

    private static final Pattern PURE_NUMBER_OR_COUNT_PATTERN =
            Pattern.compile("^[\\d.,]+\\s*[kmbKMB]?$");
    private static final Pattern TIMER_PATTERN =
            Pattern.compile("^\\d{1,2}:\\d{2}(:\\d{2})?$");
    private static final Pattern USERNAME_CANDIDATE_PATTERN =
            Pattern.compile("^@?[a-z0-9._]{2,30}$");

    private static final Set<String> IGNORED_UI_LABELS = new HashSet<>(Arrays.asList(
            "follow", "following", "subscribe", "subscribed", "requested",
            "like", "liked", "dislike", "unlike", "comment", "comments",
            "share", "send", "save", "saved", "more", "less", "see translation",
            "original", "original audio", "audio", "reels", "shorts",
            "for you", "friends", "home", "subscriptions", "library", "you",
            "sponsored", "ad", "shop now", "learn more", "install now",
            "watch more", "view profile", "remix", "use audio", "sound",
            "mute", "unmute", "tap to unmute", "back", "camera", "create",
            "close", "options", "menu", "add a comment...", "view all comments"
    ));

    @Nullable
    private static WeakReference<ReelsCounterService> activeInstance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Rect tempBounds = new Rect();
    private final LinkedHashSet<String> seenFingerprints = new LinkedHashSet<>();
    private final ArrayDeque<Long> swipeTimestamps90s = new ArrayDeque<>();

    @Nullable
    private ReelStatsManager statsManager;
    @Nullable
    private OverlayController overlayController;

    // Single source of truth for active app & Reels/Shorts transition state
    private String lastPackage = "";
    private boolean wasOnShortForm = false;
    private boolean isOverlaySheetOpen = false;
    private boolean baselineEstablished = false;
    private boolean overlayDismissedThisSession = false;
    private int missedActiveWindowChecks = 0;

    private int currentItemIndex = -1;
    private int maxSeenItemIndex = -1;
    private int pendingForwardIndex = -1;
    private int lastCountedFromIndex = -1;
    private int lastCountedScrollY = Integer.MIN_VALUE;

    // Last logged state tuple so we log ONLY when state actually changes
    private String lastLoggedPkg = "";
    private boolean lastLoggedShortForm = false;
    private long lastIgDumpElapsedMs = 0L;
    private boolean lastLoggedOverlayVisible = false;

    @Nullable
    private FeedSnapshot currentSnapshot = null;

    private long lastPagerScrollElapsedMs = 0L;
    private long lastCommitElapsedMs = 0L;
    private long lastUiStateRefreshElapsedMs = 0L;
    private long lastBlockActionElapsedMs = 0L;
    private long lastBingePopupElapsedMs = 0L;
    private long lastMindfulPauseElapsedMs = 0L;
    private long lastToastElapsedMs = 0L;
    private boolean lastCommitViaIndex = false;

    private boolean screenOffReceiverRegistered = false;
    private boolean heartbeatScheduled = false;
    private boolean bonusTickScheduled = false;
    private boolean retryStateCheckScheduled = false;
    private boolean pendingHideScheduled = false;
    private boolean settleCheckScheduled = false;
    private boolean settleSnapshotOnly = false;
    private boolean pendingBlockFullApp = false;

    private final Runnable hideOverlayRunnable = new Runnable() {
        @Override
        public void run() {
            pendingHideScheduled = false;
            if (statsManager == null || overlayController == null) {
                return;
            }
            // User truly left Reels/Shorts past the 550ms hide debounce
            exitShortFormMode("hide_debounce_expired");
        }
    };

    private final Runnable bonusTickRunnable = new Runnable() {
        @Override
        public void run() {
            bonusTickScheduled = false;
            if (statsManager == null || overlayController == null || !statsManager.isAppEnabled()) {
                return;
            }
            if (statsManager.clearBonusIfExpired()) {
                // Bonus expired! Auto-relock immediately.
                if (wasOnShortForm) {
                    enforceBlockAction(ReelStatsManager.BLOCK_MODE_FULL_APP.equals(statsManager.getBlockMode()));
                }
                return;
            }
            long remaining = statsManager.getBonusRemainingMs();
            if (remaining > 0L && wasOnShortForm && !overlayDismissedThisSession) {
                showOverlay(
                        statsManager.getSelectedPet(),
                        statsManager.getTodayCount(),
                        statsManager.getDailyLimit(),
                        remaining,
                        "bonus_tick"
                );
                scheduleBonusTick();
            }
        }
    };

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            heartbeatScheduled = false;
            if (overlayController == null || !overlayController.isShowing()) {
                return;
            }
            verifyForegroundAndRefresh();
            if (overlayController != null && overlayController.isShowing()) {
                scheduleHeartbeat();
            }
        }
    };

    private final Runnable retryStateCheckRunnable = new Runnable() {
        @Override
        public void run() {
            retryStateCheckScheduled = false;
            if (statsManager == null || overlayController == null || !isMonitoredPackage(lastPackage)) {
                return;
            }
            evaluateActiveScreen(null);
        }
    };

    private final Runnable executeBlockNavRunnable = new Runnable() {
        @Override
        public void run() {
            if (pendingBlockFullApp) {
                performGlobalAction(GLOBAL_ACTION_HOME);
            } else {
                performGlobalAction(GLOBAL_ACTION_BACK);
            }
        }
    };

    private final Runnable confirmPendingIndexRunnable = new Runnable() {
        @Override
        public void run() {
            if (!wasOnShortForm || isOverlaySheetOpen || pendingForwardIndex < 0) {
                pendingForwardIndex = -1;
                return;
            }
            int idxToCommit = pendingForwardIndex;
            pendingForwardIndex = -1;
            if (idxToCommit > maxSeenItemIndex) {
                commitNewItemByIndex(idxToCommit, "pending_confirm");
            }
        }
    };

    private final Runnable settleCheckRunnable = new Runnable() {
        @Override
        public void run() {
            settleCheckScheduled = false;
            boolean snapshotOnly = settleSnapshotOnly;
            settleSnapshotOnly = false;
            if (!wasOnShortForm || isOverlaySheetOpen) {
                return;
            }
            evaluateSettledSnapshot(snapshotOnly);
        }
    };

    private final BroadcastReceiver screenOffReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                exitShortFormMode();
                if (overlayController != null) {
                    overlayController.hideBlockedPopup();
                    overlayController.hideMindfulPausePopupImmediate();
                }
            }
        }
    };

    private final OverlayController.OverlayActionListener overlayActionListener =
            new OverlayController.OverlayActionListener() {
                @Override
                public void onPauseNowClicked() {
                    if (statsManager != null) {
                        statsManager.addReclaimedMinutes(5);
                    }
                    exitShortFormMode();
                    if (!performGlobalAction(GLOBAL_ACTION_HOME)) {
                        openMainActivity(false);
                    }
                }

                @Override
                public void onOpenTaskClicked() {
                    exitShortFormMode();
                    openMainActivity(true);
                }

                @Override
                public void onBackToHomeClicked() {
                    exitShortFormMode();
                    performGlobalAction(GLOBAL_ACTION_HOME);
                }

                @Override
                public void onMindfulPauseContinue() {
                    lastMindfulPauseElapsedMs = SystemClock.elapsedRealtime();
                    refreshOverlayCountIfVisible();
                }

                @Override
                public void onMindfulPauseStepBack() {
                    lastMindfulPauseElapsedMs = SystemClock.elapsedRealtime();
                    if (statsManager != null) {
                        statsManager.addReclaimedMinutes(3);
                    }
                    exitShortFormMode();
                    performGlobalAction(GLOBAL_ACTION_BACK);
                }

                @Override
                public void onClosePillClicked() {
                    overlayDismissedThisSession = true;
                    if (overlayController != null) {
                        overlayController.hide();
                    }
                }
            };

    public static void notifyCountChanged() {
        ReelsCounterService service = activeInstance != null ? activeInstance.get() : null;
        if (service != null) {
            service.mainHandler.post(service::refreshOverlayCountIfVisible);
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeInstance = new WeakReference<>(this);
        statsManager = new ReelStatsManager(this);
        overlayController = new OverlayController(this);
        overlayController.setOverlayActionListener(overlayActionListener);
        overlayDismissedThisSession = false;
        lastPackage = "";
        resetTrackingStateOnly();
        registerScreenOffReceiver();
        boolean canDraw = Settings.canDrawOverlays(this);
        if (!canDraw) {
            Log.w(TAG, "Missing SYSTEM_ALERT_WINDOW permission");
        }
        Log.d(TAG, "onServiceConnected: canDrawOverlays=" + canDraw
                + ", isAppEnabled=" + statsManager.isAppEnabled()
                + ", isBlockedToday=" + statsManager.isBlockedToday()
                + ", bonus_until_timestamp=" + statsManager.getBonusUntilTimestamp()
                + ", overlay_dismissed_this_session=" + overlayDismissedThisSession);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlayController != null) {
            overlayController.repositionOverlay();
        }
    }

    private void openMainActivity(boolean openProofTask) {
        Intent launch = new Intent(this, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (openProofTask) {
            launch.putExtra(MainActivity.EXTRA_OPEN_PROOF_TASK, true);
        }
        try {
            startActivity(launch);
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to open MainActivity: " + e.getMessage());
        }
    }

    @Override
    public void onAccessibilityEvent(@Nullable AccessibilityEvent event) {
        if (event == null || statsManager == null || overlayController == null) {
            return;
        }

        // 1. IGNORE OUR OWN OVERLAY, SYSTEM UI, AND NULL PACKAGES FIRST (stops flicker loop!)
        CharSequence pkgSeq = event.getPackageName();
        if (pkgSeq == null) {
            return;
        }
        String pkg = pkgSeq.toString();
        if (pkg.equals(getPackageName()) || "com.android.systemui".equals(pkg)) {
            return;
        }

        // 2. Global Master ON/OFF Switch
        if (!statsManager.isAppEnabled()) {
            pauseAllTrackingAndHide();
            return;
        }

        int eventType = event.getEventType();
        if (eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED
                && eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                && eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) {
            return;
        }

        // 3. Handle bonus mode expiry immediately before evaluating screen state
        if (statsManager.clearBonusIfExpired() && wasOnShortForm) {
            enforceBlockAction(ReelStatsManager.BLOCK_MODE_FULL_APP.equals(statsManager.getBlockMode()));
            return;
        }

        // 4. Package transition tracking (IG <-> YT <-> Launcher/Other)
        if (!pkg.equals(lastPackage)) {
            boolean wasMonitored = isMonitoredPackage(lastPackage);
            lastPackage = pkg;
            overlayDismissedThisSession = false;
            resetTrackingStateOnly();
            if (!isMonitoredPackage(pkg)) {
                // Truly switched away to launcher or another app -> hide immediately
                if (wasMonitored || wasOnShortForm || overlayController.isOverlayVisible()) {
                    exitShortFormMode("left_monitored_app");
                }
                return;
            }
            // Switched into IG or YT -> make sure single persistent overlay view is attached
            overlayController.ensureOverlayAttached();
        } else if (!isMonitoredPackage(pkg)) {
            return;
        }

        // 5. Enforce FULL_APP blocking immediately (unless 15-min bonus mode is active!)
        if (statsManager.isBlockedToday()
                && !statsManager.isBonusModeActive()
                && ReelStatsManager.BLOCK_MODE_FULL_APP.equals(statsManager.getBlockMode())) {
            enforceBlockAction(true);
            return;
        }

        // 6. Catch direct taps on Reels / Shorts tab or button while blocked
        if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            if (statsManager.isBlockedToday() && !statsManager.isBonusModeActive()
                    && isShortFormTabOrButtonClick(event, pkg)) {
                enforceBlockAction(false);
                return;
            }
            scheduleStateRetry();
            return;
        }

        long now = SystemClock.elapsedRealtime();

        // 7. DECOUPLED SCROLL COUNTING: never block TYPE_VIEW_SCROLLED behind complex text scans!
        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (wasOnShortForm || overlayController.isOverlayVisible()) {
                if (statsManager.isBlockedToday() && !statsManager.isBonusModeActive()) {
                    enforceBlockAction(false);
                    return;
                }
                cancelPendingHide();
                handleScrollEvent(event, now);
            } else {
                lastUiStateRefreshElapsedMs = now;
                evaluateActiveScreen(event);
            }
            return;
        }

        // 8. Lightweight 200ms UI-state refresh throttle (separate from 1500ms scroll-count debounce)
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                && now - lastUiStateRefreshElapsedMs < UI_STATE_REFRESH_THROTTLE_MS) {
            return;
        }

        lastUiStateRefreshElapsedMs = now;
        evaluateActiveScreen(event);
    }

    private boolean isShortFormTabOrButtonClick(@NonNull AccessibilityEvent event, @NonNull String pkg) {
        boolean isYouTube = YOUTUBE_PACKAGE.equals(pkg);
        String targetLabel = isYouTube ? "shorts" : "reels";

        List<CharSequence> texts = event.getText();
        if (texts != null) {
            for (CharSequence t : texts) {
                String val = lower(t);
                if (targetLabel.equals(val) || val.startsWith(targetLabel + " ")) {
                    return true;
                }
            }
        }
        String contentDesc = lower(event.getContentDescription());
        if (targetLabel.equals(contentDesc) || contentDesc.startsWith(targetLabel + " ")) {
            return true;
        }

        AccessibilityNodeInfo source = event.getSource();
        if (source == null) {
            return false;
        }
        try {
            String id = lower(source.getViewIdResourceName());
            String srcDesc = lower(source.getContentDescription());
            String srcText = lower(source.getText());
            if (isYouTube) {
                return id.contains("pivot_bar_shorts")
                        || id.contains("reel_pivot")
                        || targetLabel.equals(srcDesc)
                        || targetLabel.equals(srcText)
                        || srcDesc.contains("shorts tab");
            }
            return id.contains("clips_tab")
                    || id.contains("reels_tab")
                    || targetLabel.equals(srcDesc)
                    || targetLabel.equals(srcText)
                    || srcDesc.contains("reels tab");
        } finally {
            recycleQuietly(source);
        }
    }

    private void enforceBlockAction(boolean fullApp) {
        if (statsManager == null || overlayController == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastBlockActionElapsedMs < BLOCK_ACTION_COOLDOWN_MS) {
            return;
        }
        lastBlockActionElapsedMs = now;

        PetType pet = statsManager.getSelectedPet();
        String goal = statsManager.getUserGoal();
        String blockMode = fullApp ? ReelStatsManager.BLOCK_MODE_FULL_APP : ReelStatsManager.BLOCK_MODE_REELS_ONLY;

        exitShortFormMode();
        overlayController.showBlockedFocusPopup(pet, goal, blockMode);

        if (!overlayController.isBlockedPopupShowing() && now - lastToastElapsedMs >= 2000L) {
            lastToastElapsedMs = now;
            Toast.makeText(this, GuiltMessageEngine.getBlockedNotice(goal, blockMode), Toast.LENGTH_LONG).show();
        }

        pendingBlockFullApp = fullApp;
        mainHandler.removeCallbacks(executeBlockNavRunnable);
        mainHandler.postDelayed(executeBlockNavRunnable, BLOCK_NAV_DELAY_MS);
    }

    @Override
    public void onInterrupt() {
        exitShortFormMode();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void handleScrollEvent(@NonNull AccessibilityEvent event, long now) {
        if (!isMainShortFormPagerEvent(event)) {
            return;
        }
        lastPagerScrollElapsedMs = now;

        int fromIndex = event.getFromIndex();
        int itemCount = event.getItemCount();
        int deltaY = getCompatScrollDeltaY(event);
        int scrollY = event.getScrollY();

        boolean indexChanged = itemCount > 0 && fromIndex >= 0 && fromIndex != lastCountedFromIndex;
        boolean scrollYChanged = scrollY > 0 && scrollY != lastCountedScrollY;
        boolean hasVerticalMotion = Math.abs(deltaY) > 0 || indexChanged || scrollYChanged;

        // First swipe event with index baseline? Still allow counting if it's a clear vertical paging gesture!
        if (!hasVerticalMotion) {
            return;
        }

        if (lastCommitElapsedMs > 0L && now - lastCommitElapsedMs < SCROLL_COOLDOWN_MS) {
            return;
        }

        lastCountedFromIndex = fromIndex;
        lastCountedScrollY = scrollY;
        incrementAndShow("vertical_scroll(idx=" + fromIndex + ",dy=" + deltaY + ")");
    }

    private static int getCompatScrollDeltaX(@NonNull AccessibilityEvent event) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return event.getScrollDeltaX();
        }
        return 0;
    }

    private static int getCompatScrollDeltaY(@NonNull AccessibilityEvent event) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return event.getScrollDeltaY();
        }
        return 0;
    }

    private boolean isMainShortFormPagerEvent(@NonNull AccessibilityEvent event) {
        int deltaX = Math.abs(getCompatScrollDeltaX(event));
        int deltaY = Math.abs(getCompatScrollDeltaY(event));

        if (deltaX > 0 && deltaX >= deltaY) {
            return false;
        }

        AccessibilityNodeInfo source = event.getSource();
        if (source == null) {
            return deltaY > 0 || (event.getItemCount() > 0 && event.getFromIndex() >= 0);
        }

        try {
            String viewId = lower(source.getViewIdResourceName());
            String className = lower(source.getClassName());

            if (isNonShortFormScrollableViewId(viewId) || className.contains("horizontalscrollview")) {
                return false;
            }

            if (viewId.contains("clips_viewer_view_pager")
                    || viewId.contains("clips_viewer_recycler_view")
                    || viewId.contains("clips_view_pager")
                    || viewId.contains("reels_viewer_pager")
                    || viewId.contains("reel_recycler")) {
                return !isHorizontallyScrollableOnly(source);
            }

            if (isHorizontallyScrollableOnly(source)) {
                return false;
            }

            source.getBoundsInScreen(tempBounds);
            int screenWidth = getResources().getDisplayMetrics().widthPixels;
            int screenHeight = getResources().getDisplayMetrics().heightPixels;
            boolean isPagerClass = className.contains("viewpager") || className.contains("recyclerview");
            if (isPagerClass && tempBounds.height() == 0) {
                return deltaY > 0 || (event.getItemCount() > 0 && event.getFromIndex() >= 0);
            }
            return tempBounds.width() >= screenWidth * 0.72f
                    && tempBounds.height() >= screenHeight * 0.52f;
        } finally {
            recycleQuietly(source);
        }
    }

    private void commitNewItemByIndex(int newIndex, @NonNull String reason) {
        currentItemIndex = newIndex;
        if (newIndex > maxSeenItemIndex) {
            maxSeenItemIndex = newIndex;
        }
        baselineEstablished = true;
        lastCommitViaIndex = true;
        incrementAndShow("index:" + newIndex + " (" + reason + ")");
        scheduleSettleCheck(true);
    }

    private void evaluateSettledSnapshot(boolean snapshotOnly) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return;
        }
        try {
            String rootPkg = root.getPackageName() != null ? root.getPackageName().toString() : "";
            if (!isMonitoredPackage(rootPkg)) {
                exitShortFormMode();
                return;
            }

            ScreenSignals signals = inspectNodeTree(root, rootPkg);
            isOverlaySheetOpen = signals.hasOverlaySheet;

            if (signals.hasStrongNonShortFormMarker) {
                exitShortFormMode();
                return;
            }

            FeedSnapshot latest = signals.snapshot;
            if (!latest.hasEnoughIdentity()) {
                return;
            }

            if (!baselineEstablished || currentSnapshot == null) {
                baselineEstablished = true;
                currentSnapshot = latest;
                rememberFingerprint(latest.contentKey);
                return;
            }

            if (!latest.isDifferentFrom(currentSnapshot)) {
                return;
            }

            long now = SystemClock.elapsedRealtime();

            if (snapshotOnly || (lastCommitViaIndex && now - lastCommitElapsedMs < INDEX_TO_SNAPSHOT_SUPPRESS_MS)) {
                currentSnapshot = latest;
                rememberFingerprint(latest.contentKey);
                return;
            }

            if (now - lastPagerScrollElapsedMs > SCROLL_GESTURE_WINDOW_MS) {
                currentSnapshot = latest;
                rememberFingerprint(latest.contentKey);
                return;
            }

            if (seenFingerprints.contains(latest.contentKey)) {
                currentSnapshot = latest;
                return;
            }

            currentSnapshot = latest;
            rememberFingerprint(latest.contentKey);
            lastCommitViaIndex = false;
            incrementAndShow("snapshot:" + latest.summary());
        } finally {
            recycleQuietly(root);
        }
    }

    private void pauseAllTrackingAndHide() {
        mainHandler.removeCallbacks(executeBlockNavRunnable);
        exitShortFormMode();
        if (overlayController != null) {
            overlayController.hideImmediately();
            overlayController.hideBlockedPopup();
            overlayController.hideMindfulPausePopupImmediate();
        }
    }

    private void incrementAndShow(@NonNull String reason) {
        if (statsManager == null || overlayController == null || !statsManager.isAppEnabled()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (lastCommitElapsedMs > 0L && now - lastCommitElapsedMs < SCROLL_COOLDOWN_MS) {
            return;
        }
        lastCommitElapsedMs = now;

        PetType pet = statsManager.getSelectedPet();
        String platform = YOUTUBE_PACKAGE.equals(lastPackage)
                ? ReelStatsManager.PLATFORM_SHORTS
                : ReelStatsManager.PLATFORM_REELS;
        int updatedCount = statsManager.incrementPlatformCount(platform);
        int dailyLimit = statsManager.getDailyLimit();
        long bonusRemaining = statsManager.getBonusRemainingMs();

        if (!overlayDismissedThisSession) {
            showOverlay(pet, updatedCount, dailyLimit, bonusRemaining, reason);
            if (bonusRemaining > 0L) {
                scheduleBonusTick();
            }
        }

        // Rolling 90-second Binge-Velocity detector (>= 6 swipes in 90s, 20s cooldown)
        checkBingeVelocity(now);

        // Goal-tailored sarcastic guilt line every +3 scrolls past daily limit
        if (GuiltMessageEngine.shouldShowGuiltLine(updatedCount, dailyLimit)) {
            String guiltLine = GuiltMessageEngine.getGuiltLine(statsManager.getUserGoal(), updatedCount);
            if (!overlayDismissedThisSession) {
                overlayController.showGuiltBanner(pet, guiltLine);
            }
            Toast.makeText(this, guiltLine, Toast.LENGTH_LONG).show();
        }

        if (updatedCount >= dailyLimit && statsManager.isBlockedToday() && bonusRemaining <= 0L) {
            enforceBlockAction(ReelStatsManager.BLOCK_MODE_FULL_APP.equals(statsManager.getBlockMode()));
        }

        Log.d(TAG, "[" + platform + "] Count -> " + updatedCount + "/" + dailyLimit
                + " (bonus=" + bonusRemaining + "ms) via " + reason);
    }

    private void checkBingeVelocity(long now) {
        if (statsManager == null || overlayController == null) {
            return;
        }
        swipeTimestamps90s.addLast(now);
        while (!swipeTimestamps90s.isEmpty() && (now - swipeTimestamps90s.peekFirst() > BINGE_WINDOW_MS)) {
            swipeTimestamps90s.removeFirst();
        }

        int swipesIn90s = swipeTimestamps90s.size();
        if (swipesIn90s >= BINGE_THRESHOLD_SWIPES
                && (lastBingePopupElapsedMs == 0L || now - lastBingePopupElapsedMs >= BINGE_POPUP_COOLDOWN_MS)) {
            lastBingePopupElapsedMs = now;
            float pacePerMin = (swipesIn90s * 60_000f) / BINGE_WINDOW_MS;
            String paceText = String.format(Locale.US, "%.1f swipes/min", pacePerMin);
            String goal = statsManager.getUserGoal();
            String alertMsg = goal.isEmpty()
                    ? paceText + " (" + swipesIn90s + " clips in 90s) — slow down and take a breath."
                    : paceText + " (" + swipesIn90s + " clips in 90s) — lock in on '" + goal + "'.";
            if (!overlayDismissedThisSession) {
                overlayController.showBingeAlertBanner(statsManager.getSelectedPet(), alertMsg);
            } else {
                Toast.makeText(this, "⚡ " + alertMsg, Toast.LENGTH_SHORT).show();
            }
        }
    }

    /**
     * Single source of truth for active screen evaluation across Instagram Reels & YouTube Shorts.
     * Handles Reels -> DMs/Feed -> Reels transitions, Instagram -> Launcher -> YouTube Shorts,
     * and null root retries without permanently losing the overlay.
     */
    private void evaluateActiveScreen(@Nullable AccessibilityEvent event) {
        if (statsManager == null || overlayController == null) {
            return;
        }
        if (!statsManager.isAppEnabled()) {
            pauseAllTrackingAndHide();
            return;
        }

        boolean canDraw = Settings.canDrawOverlays(this);
        int eventType = event != null ? event.getEventType() : AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        String eventClass = (event != null && event.getClassName() != null)
                ? event.getClassName().toString().toLowerCase(Locale.US)
                : "";

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            // NEVER hide on transient getRootInActiveWindow() == null — keep current visibility unchanged!
            if (isShortFormClassName(eventClass)) {
                if (statsManager.isBlockedToday() && !statsManager.isBonusModeActive()) {
                    enforceBlockAction(ReelStatsManager.BLOCK_MODE_FULL_APP.equals(statsManager.getBlockMode()));
                    return;
                }
                cancelPendingHide();
                enterShortFormMode(null);
            }
            return;
        }

        try {
            String rootPkg = root.getPackageName() != null ? root.getPackageName().toString() : "";
            // Ignore our own overlay and SystemUI roots too!
            if (rootPkg.equals(getPackageName()) || "com.android.systemui".equals(rootPkg)) {
                return;
            }
            if (!isMonitoredPackage(rootPkg)) {
                if (wasOnShortForm || overlayController.isOverlayVisible()) {
                    lastPackage = rootPkg;
                    exitShortFormMode("root_non_monitored");
                }
                return;
            }

            if (!rootPkg.equals(lastPackage)) {
                lastPackage = rootPkg;
                overlayDismissedThisSession = false;
                resetTrackingStateOnly();
            }

            ScreenSignals signals = inspectNodeTree(root, rootPkg);
            isOverlaySheetOpen = signals.hasOverlaySheet;

            boolean isOnReelsOrShorts = INSTAGRAM_PACKAGE.equals(rootPkg)
                    ? isInstagramReelsScreen(root, signals, eventClass)
                    : evaluateShortFormState(signals, eventClass, eventType);

            if (isOnReelsOrShorts) {
                if (statsManager.isBlockedToday() && !statsManager.isBonusModeActive()) {
                    enforceBlockAction(ReelStatsManager.BLOCK_MODE_FULL_APP.equals(statsManager.getBlockMode()));
                    return;
                }
                missedActiveWindowChecks = 0;
                cancelPendingHide();
                enterShortFormMode(signals.snapshot);
            } else if (wasOnShortForm || overlayController.isOverlayVisible()) {
                // Debounce hiding inside Instagram/YouTube (550ms) so transient swipe events NEVER flicker!
                schedulePendingHide();
            }
        } finally {
            recycleQuietly(root);
        }
    }

    /**
     * Strict Instagram Reels check with mutual exclusion:
     *  1. Dumps live visible Instagram indicators (throttled every 1500ms, tag "DrowsyIG").
     *  2. Hard Home Feed veto: selected Home tab, visible Story tray, Home Feed IDs,
     *     or top Home header/DM/notifications bar without an active visible Clips overlay.
     *  3. Requires full-screen Reels action-rail geometry (>= 2 distinct Reels cues outside
     *     the bottom ~10% nav bar) or a visible Clips viewer overlay.
     */
    private boolean isInstagramReelsScreen(
            @Nullable AccessibilityNodeInfo root,
            @NonNull ScreenSignals signals,
            @NonNull String eventClass
    ) {
        if (root == null) {
            return false;
        }

        dumpInstagramIndicators(root);

        // 1. Hard Home Feed / non-Reels veto (always checked BEFORE positive Reels IDs!)
        if (signals.hasStrongNonShortFormMarker) {
            return false;
        }
        if (signals.hasHomeTabSelected) {
            return false;
        }
        if (signals.hasStoryTrayVisible) {
            return false;
        }
        if (signals.hasHomeFeedMarker) {
            return false;
        }
        if ((signals.hasTopHomeHeaderVisible || signals.hasTopHomeActionBarVisible)
                && !signals.hasVisibleClipsOverlay) {
            return false;
        }

        // 2. Positive Reels detection: require action-rail geometry when view IDs are obfuscated
        int railSignals = Integer.bitCount(signals.reelsActionRailCueMask);

        if (signals.hasVisibleClipsOverlay
                && (railSignals >= 1 || signals.hasLargeVerticalPager || signals.hasShortFormTabSelected)) {
            return true;
        }
        if (isShortFormClassName(eventClass) && (railSignals >= 1 || signals.hasLargeVerticalPager)) {
            return true;
        }
        if (railSignals >= 2
                && (signals.hasLargeVerticalPager || signals.hasShortFormTabSelected || signals.hasAudioCueInReelsZone)) {
            return true;
        }
        if (signals.hasShortFormTabSelected && signals.hasLargeVerticalPager && railSignals >= 1) {
            return true;
        }
        // Keep visible if user opened a comment sheet over an already-active Reel
        return wasOnShortForm && signals.hasOverlaySheet;
    }

    /**
     * Temporary live screen-tree logger for Instagram Home Feed vs. Reels tuning.
     * Logs at most once every 1500ms under tag "DrowsyIG".
     */
    private void dumpInstagramIndicators(@NonNull AccessibilityNodeInfo root) {
        long now = SystemClock.elapsedRealtime();
        if (lastIgDumpElapsedMs != 0L && now - lastIgDumpElapsedMs < IG_DUMP_THROTTLE_MS) {
            return;
        }
        lastIgDumpElapsedMs = now;

        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        Log.d(IG_DEBUG_TAG, "=== IG dump (" + screenWidth + "x" + screenHeight + ") ===");
        int[] visited = new int[]{0};
        dumpIgNodeRecursive(root, 0, visited);
        Log.d(IG_DEBUG_TAG, "=== IG dump end (visited=" + visited[0] + ") ===");
    }

    private void dumpIgNodeRecursive(
            @NonNull AccessibilityNodeInfo node,
            int depth,
            @NonNull int[] visited
    ) {
        if (depth > MAX_TRAVERSAL_DEPTH || visited[0] >= MAX_TRAVERSAL_NODES) {
            return;
        }
        visited[0]++;

        if (node.isVisibleToUser()) {
            String viewId = node.getViewIdResourceName();
            String desc = cleanRaw(node.getContentDescription());
            String text = cleanRaw(node.getText());
            boolean selected = node.isSelected();

            String descLower = desc.toLowerCase(Locale.US);
            String textLower = text.toLowerCase(Locale.US);
            boolean matchesKeyword = containsIgDebugKeyword(descLower) || containsIgDebugKeyword(textLower);

            if ((viewId != null && !viewId.isEmpty()) || selected || matchesKeyword) {
                node.getBoundsInScreen(tempBounds);
                StringBuilder line = new StringBuilder(160);
                line.append("d=").append(depth);
                if (viewId != null && !viewId.isEmpty()) {
                    line.append(" id=").append(viewId);
                }
                if (selected) {
                    line.append(" SELECTED=true");
                }
                if (matchesKeyword || selected) {
                    if (!desc.isEmpty()) {
                        line.append(" desc=\"").append(truncate(desc, 60)).append('"');
                    }
                    if (!text.isEmpty()) {
                        line.append(" text=\"").append(truncate(text, 60)).append('"');
                    }
                }
                line.append(" b=[").append(tempBounds.left).append(',')
                        .append(tempBounds.top).append(',')
                        .append(tempBounds.right).append(',')
                        .append(tempBounds.bottom).append(']');
                Log.d(IG_DEBUG_TAG, line.toString());
            }
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount && visited[0] < MAX_TRAVERSAL_NODES; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) {
                continue;
            }
            try {
                dumpIgNodeRecursive(child, depth + 1, visited);
            } finally {
                recycleQuietly(child);
            }
        }
    }

    private static boolean containsIgDebugKeyword(@NonNull String s) {
        if (s.isEmpty()) {
            return false;
        }
        return s.contains("reel")
                || s.contains("home")
                || s.contains("search")
                || s.contains("audio")
                || s.contains("follow")
                || s.contains("your story")
                || s.contains("like")
                || s.contains("comment")
                || s.contains("share")
                || s.contains("remix");
    }

    private boolean evaluateShortFormState(
            @NonNull ScreenSignals signals,
            @NonNull String eventClass,
            int eventType
    ) {
        if (signals.hasShortFormViewId) {
            return true;
        }
        if (signals.hasShortFormTabSelected && !signals.hasStrongNonShortFormMarker) {
            return true;
        }
        if (signals.hasStrongNonShortFormMarker) {
            return false;
        }
        if (isShortFormClassName(eventClass)) {
            return true;
        }
        // Relaxed multi-signal detection across newer Instagram Reels / YouTube Shorts builds
        if (signals.hasLargeVerticalPager && (signals.hasShortFormTabSelected || signals.shortFormCueCount >= 1)) {
            return true;
        }
        if (signals.shortFormCueCount >= 2) {
            return true;
        }
        if (wasOnShortForm && signals.hasOverlaySheet) {
            return true;
        }
        return wasOnShortForm && eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                && (signals.hasShortFormTabSelected || signals.hasLargeVerticalPager);
    }

    private void verifyForegroundAndRefresh() {
        if (statsManager == null || !statsManager.isAppEnabled()) {
            pauseAllTrackingAndHide();
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            if (isDifferentAppWindowActive()) {
                exitShortFormMode("heartbeat_other_app");
            }
            return;
        }

        try {
            String pkg = root.getPackageName() != null ? root.getPackageName().toString() : "";
            if (pkg.equals(getPackageName()) || "com.android.systemui".equals(pkg)) {
                return;
            }
            if (!isMonitoredPackage(pkg)) {
                exitShortFormMode("heartbeat_non_monitored");
                return;
            }

            ScreenSignals signals = inspectNodeTree(root, pkg);
            isOverlaySheetOpen = signals.hasOverlaySheet;

            boolean stillActive = INSTAGRAM_PACKAGE.equals(pkg)
                    ? isInstagramReelsScreen(root, signals, "")
                    : evaluateShortFormState(
                            signals,
                            "",
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    );

            if (stillActive) {
                missedActiveWindowChecks = 0;
                cancelPendingHide();
                refreshOverlayCountIfVisible();
            } else {
                schedulePendingHide();
            }
        } finally {
            recycleQuietly(root);
        }
    }

    private boolean isDifferentAppWindowActive() {
        List<AccessibilityWindowInfo> windows = getWindows();
        if (windows == null || windows.isEmpty()) {
            return false;
        }
        boolean differentAppActive = false;
        for (AccessibilityWindowInfo window : windows) {
            if (window == null) {
                continue;
            }
            try {
                if (!differentAppActive
                        && window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION
                        && window.isActive()) {
                    AccessibilityNodeInfo winRoot = window.getRoot();
                    if (winRoot != null) {
                        try {
                            String winPkg = winRoot.getPackageName() != null
                                    ? winRoot.getPackageName().toString()
                                    : "";
                            if (!winPkg.isEmpty() && !isMonitoredPackage(winPkg)
                                    && !getPackageName().equals(winPkg)) {
                                differentAppActive = true;
                            }
                        } finally {
                            recycleQuietly(winRoot);
                        }
                    }
                }
            } finally {
                recycleWindowQuietly(window);
            }
        }
        return differentAppActive;
    }

    private boolean isHorizontallyScrollableOnly(@NonNull AccessibilityNodeInfo node) {
        String className = lower(node.getClassName());
        if (className.contains("horizontalscrollview")) {
            return true;
        }
        List<AccessibilityNodeInfo.AccessibilityAction> actions = node.getActionList();
        boolean canScrollHorizontal = false;
        boolean canScrollVertical = false;
        for (AccessibilityNodeInfo.AccessibilityAction action : actions) {
            int id = action.getId();
            if (id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.getId()
                    || id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId()) {
                canScrollHorizontal = true;
            } else if (id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId()
                    || id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId()) {
                canScrollVertical = true;
            }
        }
        return canScrollHorizontal && !canScrollVertical;
    }

    private void enterShortFormMode(@Nullable FeedSnapshot initialSnapshot) {
        boolean newlyEntered = !wasOnShortForm;
        wasOnShortForm = true;

        if (newlyEntered && initialSnapshot != null && initialSnapshot.hasEnoughIdentity() && !baselineEstablished) {
            baselineEstablished = true;
            currentSnapshot = initialSnapshot;
            rememberFingerprint(initialSnapshot.contentKey);
        }

        if (statsManager != null && overlayController != null && statsManager.isAppEnabled()) {
            long bonusRemaining = statsManager.getBonusRemainingMs();
            if (!overlayDismissedThisSession) {
                showOverlay(
                        statsManager.getSelectedPet(),
                        statsManager.getTodayCount(),
                        statsManager.getDailyLimit(),
                        bonusRemaining,
                        newlyEntered ? "enter_short_form" : "stay_short_form"
                );
            }
            scheduleHeartbeat();
            if (bonusRemaining > 0L) {
                scheduleBonusTick();
            } else {
                cancelBonusTick();
            }

            long now = SystemClock.elapsedRealtime();
            if (newlyEntered
                    && statsManager.isPreEntryPauseEnabled()
                    && !statsManager.isBlockedToday()
                    && bonusRemaining <= 0L
                    && !overlayController.isMindfulPauseShowing()
                    && (lastMindfulPauseElapsedMs == 0L || now - lastMindfulPauseElapsedMs >= MINDFUL_PAUSE_COOLDOWN_MS)) {
                overlayController.showMindfulPausePopup(
                        statsManager.getSelectedPet(),
                        statsManager.getUserGoal()
                );
            }
        }
    }

    private void exitShortFormMode() {
        exitShortFormMode("exit");
    }

    private void exitShortFormMode(@NonNull String reason) {
        wasOnShortForm = false;
        overlayDismissedThisSession = false;
        resetTrackingStateOnly();
        cancelHeartbeat();
        cancelBonusTick();
        cancelStateRetry();
        cancelPendingHide();
        if (overlayController != null) {
            overlayController.hideMindfulPausePopupImmediate();
            overlayController.hide();
        }
        logStateChangeIfNeeded(reason);
    }

    private void schedulePendingHide() {
        if (!pendingHideScheduled) {
            pendingHideScheduled = true;
            mainHandler.postDelayed(hideOverlayRunnable, HIDE_DEBOUNCE_MS);
        }
    }

    private void cancelPendingHide() {
        if (pendingHideScheduled) {
            pendingHideScheduled = false;
            mainHandler.removeCallbacks(hideOverlayRunnable);
        }
    }

    private void logStateChangeIfNeeded(@NonNull String reason) {
        boolean visible = overlayController != null && overlayController.isOverlayVisible();
        if (lastPackage.equals(lastLoggedPkg)
                && wasOnShortForm == lastLoggedShortForm
                && visible == lastLoggedOverlayVisible) {
            return;
        }
        lastLoggedPkg = lastPackage;
        lastLoggedShortForm = wasOnShortForm;
        lastLoggedOverlayVisible = visible;
        int count = statsManager != null ? statsManager.getTodayCount() : 0;
        Log.d(TAG, "pkg=" + lastPackage
                + ", isShortForm=" + wasOnShortForm
                + ", today_count=" + count
                + ", overlayVisible=" + visible
                + " (" + reason + ")");
    }

    private void resetTrackingStateOnly() {
        isOverlaySheetOpen = false;
        baselineEstablished = false;
        currentItemIndex = -1;
        maxSeenItemIndex = -1;
        pendingForwardIndex = -1;
        lastCountedFromIndex = -1;
        lastCountedScrollY = Integer.MIN_VALUE;
        currentSnapshot = null;
        lastPagerScrollElapsedMs = 0L;
        lastCommitViaIndex = false;
        missedActiveWindowChecks = 0;
        seenFingerprints.clear();
        cancelPendingIndexConfirm();
        cancelSettleCheck();
    }

    private void showOverlay(
            @NonNull PetType petType,
            int todayCount,
            int dailyLimit,
            long bonusRemainingMs,
            @NonNull String source
    ) {
        if (overlayController == null || statsManager == null) {
            return;
        }
        boolean canDraw = Settings.canDrawOverlays(this);
        if (!canDraw) {
            Log.w(TAG, "Missing SYSTEM_ALERT_WINDOW permission");
        } else {
            long totalBonusMs = statsManager.getBonusDurationTotalMs();
            overlayController.show(petType, todayCount, dailyLimit, bonusRemainingMs, totalBonusMs);
        }
        logStateChangeIfNeeded(source);
    }

    private void refreshOverlayCountIfVisible() {
        if (statsManager == null || overlayController == null) {
            return;
        }
        if (!statsManager.isAppEnabled()) {
            pauseAllTrackingAndHide();
            return;
        }
        if (statsManager.clearBonusIfExpired() && wasOnShortForm) {
            enforceBlockAction(ReelStatsManager.BLOCK_MODE_FULL_APP.equals(statsManager.getBlockMode()));
            return;
        }
        long bonusRemaining = statsManager.getBonusRemainingMs();
        if (!overlayDismissedThisSession && (overlayController.isShowing() || wasOnShortForm)) {
            if (!overlayController.isOverlayVisible()) {
                showOverlay(
                        statsManager.getSelectedPet(),
                        statsManager.getTodayCount(),
                        statsManager.getDailyLimit(),
                        bonusRemaining,
                        "refresh_reattach"
                );
            } else {
                overlayController.update(
                        statsManager.getSelectedPet(),
                        statsManager.getTodayCount(),
                        statsManager.getDailyLimit(),
                        bonusRemaining,
                        statsManager.getBonusDurationTotalMs()
                );
            }
            if (bonusRemaining > 0L) {
                scheduleBonusTick();
            } else {
                cancelBonusTick();
            }
        }
    }

    private void scheduleBonusTick() {
        if (!bonusTickScheduled) {
            bonusTickScheduled = true;
            mainHandler.postDelayed(bonusTickRunnable, BONUS_TICK_INTERVAL_MS);
        }
    }

    private void cancelBonusTick() {
        bonusTickScheduled = false;
        mainHandler.removeCallbacks(bonusTickRunnable);
    }

    private void rememberFingerprint(@NonNull String key) {
        if (key.isEmpty()) {
            return;
        }
        seenFingerprints.remove(key);
        seenFingerprints.add(key);
        while (seenFingerprints.size() > MAX_SEEN_FINGERPRINTS) {
            String oldest = seenFingerprints.iterator().next();
            seenFingerprints.remove(oldest);
        }
    }

    private void scheduleHeartbeat() {
        if (!heartbeatScheduled) {
            heartbeatScheduled = true;
            mainHandler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_MS);
        }
    }

    private void cancelHeartbeat() {
        heartbeatScheduled = false;
        mainHandler.removeCallbacks(heartbeatRunnable);
    }

    private void scheduleStateRetry() {
        if (!retryStateCheckScheduled) {
            retryStateCheckScheduled = true;
            mainHandler.postDelayed(retryStateCheckRunnable, STATE_RETRY_DELAY_MS);
        }
    }

    private void cancelStateRetry() {
        retryStateCheckScheduled = false;
        mainHandler.removeCallbacks(retryStateCheckRunnable);
    }

    private void schedulePendingIndexConfirm() {
        mainHandler.removeCallbacks(confirmPendingIndexRunnable);
        mainHandler.postDelayed(confirmPendingIndexRunnable, PENDING_INDEX_CONFIRM_MS);
    }

    private void cancelPendingIndexConfirm() {
        pendingForwardIndex = -1;
        mainHandler.removeCallbacks(confirmPendingIndexRunnable);
    }

    private void scheduleSettleCheck(boolean snapshotOnly) {
        if (settleCheckScheduled) {
            settleSnapshotOnly = settleSnapshotOnly && snapshotOnly;
            mainHandler.removeCallbacks(settleCheckRunnable);
        } else {
            settleSnapshotOnly = snapshotOnly;
        }
        settleCheckScheduled = true;
        mainHandler.postDelayed(settleCheckRunnable, SETTLE_SNAPSHOT_DELAY_MS);
    }

    private void cancelSettleCheck() {
        settleCheckScheduled = false;
        settleSnapshotOnly = false;
        mainHandler.removeCallbacks(settleCheckRunnable);
    }

    @NonNull
    private ScreenSignals inspectNodeTree(@NonNull AccessibilityNodeInfo root, @NonNull String pkg) {
        ScreenSignals signals = new ScreenSignals();
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int[] visitedCount = new int[]{0};
        boolean isYouTube = YOUTUBE_PACKAGE.equals(pkg);
        traverseNode(root, isYouTube, 0, screenWidth, screenHeight, visitedCount, signals);
        signals.snapshot.finalizeContentKey();
        return signals;
    }

    private void traverseNode(
            @NonNull AccessibilityNodeInfo node,
            boolean isYouTube,
            int depth,
            int screenWidth,
            int screenHeight,
            @NonNull int[] visitedCount,
            @NonNull ScreenSignals signals
    ) {
        if (depth > MAX_TRAVERSAL_DEPTH || visitedCount[0] >= MAX_TRAVERSAL_NODES) {
            return;
        }
        visitedCount[0]++;

        String viewId = lower(node.getViewIdResourceName());
        String contentDesc = cleanRaw(node.getContentDescription());
        String text = cleanRaw(node.getText());
        String contentDescLower = contentDesc.toLowerCase(Locale.US);
        String textLower = text.toLowerCase(Locale.US);
        String className = lower(node.getClassName());

        boolean isVisible = node.isVisibleToUser();
        int bottomNavCutoffY = (int) (screenHeight * 0.90f);
        int topHeaderCutoffY = (int) (screenHeight * 0.14f);

        if (!viewId.isEmpty()) {
            if (isYouTube) {
                if (isYouTubeShortsViewId(viewId)) signals.hasShortFormViewId = true;
                if (isYouTubeSheetViewId(viewId)) signals.hasOverlaySheet = true;
                if (isVisible && isYouTubeNonShortsViewId(viewId)) signals.hasStrongNonShortFormMarker = true;
            } else {
                if (isVisible && isInstagramClipsOverlayViewId(viewId)) {
                    signals.hasShortFormViewId = true;
                    signals.hasVisibleClipsOverlay = true;
                }
                if (isInstagramCommentSheetViewId(viewId)) signals.hasOverlaySheet = true;
                if (isVisible && isInstagramNonReelsViewId(viewId)) signals.hasStrongNonShortFormMarker = true;
                if (isVisible && isInstagramHomeFeedViewId(viewId)) signals.hasHomeFeedMarker = true;
                if (isVisible && isInstagramStoryTrayViewId(viewId)) signals.hasStoryTrayVisible = true;
                if (isVisible && isInstagramTopHomeHeaderViewId(viewId)) signals.hasTopHomeHeaderVisible = true;
            }
        }

        // Strict Instagram Home Feed veto markers + Reels action-rail geometry (outside bottom 10% nav bar)
        if (!isYouTube && isVisible) {
            node.getBoundsInScreen(tempBounds);
            boolean isInBottomNavBar = tempBounds.top >= bottomNavCutoffY
                    || viewId.contains("tab_bar")
                    || viewId.contains("bottom_nav")
                    || viewId.contains("feed_tab")
                    || viewId.contains("search_tab")
                    || viewId.contains("creation_tab")
                    || viewId.contains("clips_tab")
                    || viewId.contains("reels_tab")
                    || viewId.contains("profile_tab");
            boolean isInTopHeader = tempBounds.top < topHeaderCutoffY && tempBounds.bottom <= (int) (screenHeight * 0.18f);

            // Hard veto 1: Home bottom nav tab is selected
            if (node.isSelected() && (viewId.contains("feed_tab")
                    || ((contentDescLower.equals("home")
                            || contentDescLower.startsWith("home,")
                            || contentDescLower.startsWith("home ")
                            || textLower.equals("home"))
                        && (isInBottomNavBar || tempBounds.bottom >= bottomNavCutoffY)))) {
                signals.hasHomeTabSelected = true;
                signals.hasHomeFeedMarker = true;
            }

            // Hard veto 2: "Your story" / story tray visible
            if (textLower.equals("your story") || contentDescLower.equals("your story")
                    || contentDescLower.startsWith("your story,")
                    || contentDescLower.startsWith("your story ")) {
                signals.hasStoryTrayVisible = true;
                signals.hasHomeFeedMarker = true;
            }

            // Hard veto 3: Top Instagram header/logo or top-right DM/notifications bar
            if (isInTopHeader) {
                if (contentDescLower.equals("instagram")
                        || textLower.equals("instagram")
                        || contentDescLower.contains("instagram home")
                        || (viewId.contains("title_logo") && tempBounds.width() > 0)) {
                    signals.hasTopHomeHeaderVisible = true;
                }
                if (contentDescLower.contains("no unread notifications")
                        || contentDescLower.contains("notifications")
                        || contentDescLower.contains("activity")
                        || contentDescLower.contains("direct")
                        || contentDescLower.contains("message")
                        || contentDescLower.contains("messenger")) {
                    if (tempBounds.left >= (int) (screenWidth * 0.55f)) {
                        signals.hasTopHomeActionBarVisible = true;
                    }
                }
            }

            // Positive Reels action-rail geometry (strictly EXCLUDING bottom ~10% nav bar & top header)
            if (!isInBottomNavBar && !isInTopHeader && tempBounds.bottom <= bottomNavCutoffY + (int) (screenHeight * 0.02f)) {
                boolean isRightEdgeRail = tempBounds.left >= (int) (screenWidth * 0.70f)
                        && tempBounds.top >= (int) (screenHeight * 0.30f);
                boolean isLowerOverlayZone = tempBounds.top >= (int) (screenHeight * 0.55f);

                if (contentDescLower.contains("original audio")
                        || contentDescLower.contains("use audio")
                        || contentDescLower.contains("audio track")
                        || textLower.contains("original audio")
                        || textLower.contains("use audio")
                        || ((contentDescLower.contains("audio") || textLower.contains("audio")) && isLowerOverlayZone)) {
                    signals.reelsActionRailCueMask |= REEL_CUE_AUDIO;
                    if (isLowerOverlayZone) {
                        signals.hasAudioCueInReelsZone = true;
                    }
                }
                if (isLowerOverlayZone && (textLower.equals("follow")
                        || contentDescLower.startsWith("follow ")
                        || contentDescLower.equals("follow"))) {
                    signals.reelsActionRailCueMask |= REEL_CUE_FOLLOW;
                }
                if (isRightEdgeRail && (contentDescLower.equals("like")
                        || contentDescLower.startsWith("like")
                        || contentDescLower.equals("unlike")
                        || contentDescLower.startsWith("unlike"))) {
                    signals.reelsActionRailCueMask |= REEL_CUE_LIKE;
                }
                if (isRightEdgeRail && (contentDescLower.equals("comment")
                        || contentDescLower.startsWith("comment"))) {
                    signals.reelsActionRailCueMask |= REEL_CUE_COMMENT;
                }
                if (isRightEdgeRail && (contentDescLower.equals("share")
                        || contentDescLower.startsWith("share")
                        || contentDescLower.equals("send"))) {
                    signals.reelsActionRailCueMask |= REEL_CUE_SHARE;
                }
                if (isRightEdgeRail && (contentDescLower.equals("more")
                        || contentDescLower.startsWith("more ")
                        || contentDescLower.contains("more options"))) {
                    signals.reelsActionRailCueMask |= REEL_CUE_MORE;
                }
                if ((isRightEdgeRail || isLowerOverlayZone) && contentDescLower.contains("remix")) {
                    signals.reelsActionRailCueMask |= REEL_CUE_REMIX;
                }
            }
        }

        if (node.isSelected() && isVisible) {
            if (isYouTube && (contentDescLower.equals("shorts")
                    || contentDescLower.startsWith("shorts,")
                    || contentDescLower.startsWith("shorts ")
                    || textLower.equals("shorts")
                    || textLower.startsWith("shorts ")
                    || viewId.contains("pivot_bar_shorts")
                    || viewId.contains("reel_pivot"))) {
                signals.hasShortFormTabSelected = true;
            } else if (!isYouTube && (contentDescLower.equals("reels")
                    || contentDescLower.startsWith("reels,")
                    || contentDescLower.startsWith("reels ")
                    || textLower.equals("reels")
                    || textLower.startsWith("reels ")
                    || viewId.contains("clips_tab")
                    || viewId.contains("reels_tab"))) {
                signals.hasShortFormTabSelected = true;
            }
        }

        // Accumulate multi-signal short-form cues (audio, remix, subscribe, player labels)
        if (isVisible) {
            if (isYouTube) {
                if (contentDescLower.contains("shorts player")
                        || contentDescLower.contains("remix this short")
                        || contentDescLower.contains("use this sound")
                        || contentDescLower.contains("view sound")
                        || contentDescLower.contains("dislike this video")
                        || contentDescLower.contains("remix")
                        || textLower.equals("subscribe")
                        || textLower.contains("audio")) {
                    signals.shortFormCueCount++;
                }
            } else {
                if (contentDescLower.contains("original audio")
                        || contentDescLower.contains("use audio")
                        || contentDescLower.contains("audio track")
                        || contentDescLower.contains("reels camera")
                        || contentDescLower.contains("watch again")
                        || contentDescLower.contains("remix")
                        || textLower.contains("original audio")
                        || textLower.contains("use audio")
                        || (contentDescLower.contains("reel") && !contentDescLower.equals("reels")
                                && !contentDescLower.contains("tab"))) {
                    signals.shortFormCueCount++;
                }
            }
        }

        if (!signals.hasLargeVerticalPager && isPotentialPagerNode(node, viewId, className)) {
            node.getBoundsInScreen(tempBounds);
            if (tempBounds.width() >= screenWidth * 0.72f && tempBounds.height() >= screenHeight * 0.50f) {
                signals.hasLargeVerticalPager = true;
            }
        }

        if (!signals.hasOverlaySheet && !signals.hasStrongNonShortFormMarker) {
            collectSnapshotSignals(node, viewId, text, contentDesc, screenWidth, screenHeight, signals.snapshot);
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount && visitedCount[0] < MAX_TRAVERSAL_NODES; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) {
                continue;
            }
            try {
                traverseNode(child, isYouTube, depth + 1, screenWidth, screenHeight, visitedCount, signals);
            } finally {
                recycleQuietly(child);
            }
        }
    }

    private void collectSnapshotSignals(
            @NonNull AccessibilityNodeInfo node,
            @NonNull String viewId,
            @NonNull String text,
            @NonNull String contentDesc,
            int screenWidth,
            int screenHeight,
            @NonNull FeedSnapshot snapshot
    ) {
        String candidate = !text.isEmpty() ? text : contentDesc;
        if (candidate.isEmpty()) {
            return;
        }
        String normalized = normalizeForKey(candidate);
        if (isNoisyUiText(normalized)) {
            return;
        }

        if (snapshot.author.isEmpty() && (viewId.contains("clips_author_username")
                || viewId.contains("row_feed_photo_profile_name")
                || viewId.contains("reel_channel_bar_channel_name")
                || (viewId.contains("clips_author") && viewId.contains("name")))) {
            snapshot.author = normalized;
            return;
        }
        if (snapshot.audio.isEmpty() && (viewId.contains("music_attribution")
                || viewId.contains("audio_label")
                || viewId.contains("clips_music")
                || viewId.contains("audio_title")
                || viewId.contains("reel_sound_metadata"))) {
            snapshot.audio = normalized;
            return;
        }
        if (snapshot.caption.isEmpty() && (viewId.contains("clips_caption")
                || viewId.contains("media_caption")
                || viewId.contains("caption_text")
                || viewId.contains("reel_player_title")
                || viewId.contains("reel_video_title"))) {
            snapshot.caption = truncate(normalized, 64);
            return;
        }

        if (snapshot.extraTokensCount >= 4 && !snapshot.author.isEmpty()
                && !snapshot.audio.isEmpty() && !snapshot.caption.isEmpty()) {
            return;
        }

        node.getBoundsInScreen(tempBounds);
        boolean inLowerRegion = tempBounds.top >= screenHeight * 0.50f && tempBounds.bottom <= screenHeight * 0.96f;
        boolean inContentColumn = tempBounds.left < screenWidth * 0.80f;
        if (!inLowerRegion || !inContentColumn) {
            return;
        }

        if (snapshot.audio.isEmpty() && (normalized.contains("original audio")
                || (normalized.contains(" · ") && normalized.length() >= 8))) {
            snapshot.audio = truncate(normalized, 48);
            return;
        }
        if (snapshot.author.isEmpty() && USERNAME_CANDIDATE_PATTERN.matcher(normalized).matches()) {
            snapshot.author = normalized;
            return;
        }
        if (snapshot.caption.isEmpty() && normalized.length() >= 8) {
            snapshot.caption = truncate(normalized, 64);
            return;
        }
        if (snapshot.extraTokensCount < 4 && normalized.length() >= 4) {
            snapshot.addExtraToken(truncate(normalized, 40));
        }
    }

    private boolean isNoisyUiText(@NonNull String normalized) {
        if (normalized.isEmpty() || normalized.length() < 2) {
            return true;
        }
        if (IGNORED_UI_LABELS.contains(normalized)) {
            return true;
        }
        if (PURE_NUMBER_OR_COUNT_PATTERN.matcher(normalized).matches()) {
            return true;
        }
        if (TIMER_PATTERN.matcher(normalized).matches()) {
            return true;
        }
        return normalized.startsWith("view all ") && normalized.contains("comment");
    }

    private static boolean isMonitoredPackage(@NonNull String pkg) {
        return INSTAGRAM_PACKAGE.equals(pkg) || YOUTUBE_PACKAGE.equals(pkg);
    }

    private static boolean isShortFormClassName(@NonNull String eventClass) {
        return eventClass.contains("clipsviewer")
                || eventClass.contains("clipsactivity")
                || eventClass.contains("reelsactivity")
                || eventClass.contains("reelwatchactivity")
                || eventClass.contains("reelplayer")
                || eventClass.contains("shortsactivity");
    }

    private boolean isInstagramHomeFeedViewId(@NonNull String viewId) {
        return viewId.contains("row_feed_photo_profile_header")
                || viewId.contains("row_feed_photo_profile_name")
                || viewId.contains("main_feed_listview");
    }

    private boolean isInstagramStoryTrayViewId(@NonNull String viewId) {
        return viewId.contains("feed_stories_tray")
                || viewId.contains("tray_list")
                || viewId.contains("stories_tray")
                || viewId.contains("reel_tray");
    }

    private boolean isInstagramTopHomeHeaderViewId(@NonNull String viewId) {
        return viewId.contains("action_bar_title_logo")
                || viewId.contains("title_logo")
                || viewId.contains("action_bar_inbox_button")
                || viewId.contains("action_bar_notification")
                || viewId.contains("action_bar_activity");
    }

    private boolean isInstagramClipsOverlayViewId(@NonNull String viewId) {
        if (viewId.contains("reel_viewer_image") || viewId.contains("clips_tab_container")) {
            return false; // Stories or tab container, not active full-screen Reels viewer
        }
        return viewId.contains("clips_viewer")
                || viewId.contains("clips_video_container")
                || viewId.contains("clips_media")
                || viewId.contains("reel_viewer")
                || viewId.contains("reels_viewer");
    }

    private boolean isInstagramCommentSheetViewId(@NonNull String viewId) {
        return viewId.contains("layout_comment_thread")
                || viewId.contains("comment_composer")
                || viewId.contains("row_comment")
                || viewId.contains("comments_list");
    }

    private boolean isInstagramNonReelsViewId(@NonNull String viewId) {
        return viewId.contains("direct_inbox")
                || viewId.contains("direct_thread")
                || viewId.contains("reel_viewer_image")
                || viewId.contains("story_viewer")
                || viewId.contains("action_bar_search_edit_text");
    }

    private boolean isYouTubeShortsViewId(@NonNull String viewId) {
        if (viewId.contains("shorts_shelf")) {
            return false;
        }
        return viewId.contains("reel_recycler")
                || viewId.contains("reel_player_page_container")
                || viewId.contains("reel_player_overlay")
                || viewId.contains("reel_player_underlay")
                || viewId.contains("reel_player")
                || viewId.contains("reel_watch_fragment")
                || viewId.contains("reel_pivot_button")
                || viewId.contains("reel_sound_metadata")
                || viewId.contains("reel_dyn_share")
                || viewId.contains("reel_progress_bar")
                || viewId.contains("reel_channel_bar")
                || viewId.contains("reel_action_bar")
                || viewId.contains("reel_metapanel")
                || viewId.contains("reel_like_button")
                || viewId.contains("reel_comment_button")
                || viewId.contains("reel_share_button")
                || viewId.contains("shorts_player")
                || viewId.contains("shorts_video")
                || viewId.contains("shorts_container");
    }

    private boolean isYouTubeSheetViewId(@NonNull String viewId) {
        return viewId.contains("engagement_panel")
                || viewId.contains("comment_box")
                || viewId.contains("comments_section");
    }

    private boolean isYouTubeNonShortsViewId(@NonNull String viewId) {
        return viewId.contains("search_edit_text")
                || viewId.contains("watch_while_time_bar_view")
                || viewId.contains("player_control_play_pause_replay_button");
    }

    private boolean isNonShortFormScrollableViewId(@NonNull String viewId) {
        return viewId.contains("comment")
                || viewId.contains("caption")
                || viewId.contains("carousel")
                || viewId.contains("sticker")
                || viewId.contains("tray")
                || viewId.contains("direct_")
                || viewId.contains("story_viewer")
                || viewId.contains("engagement_panel")
                || viewId.contains("search");
    }

    private boolean isPotentialPagerNode(
            @NonNull AccessibilityNodeInfo node,
            @NonNull String viewId,
            @NonNull String className
    ) {
        if (!node.isScrollable() || isHorizontallyScrollableOnly(node) || isNonShortFormScrollableViewId(viewId)) {
            return false;
        }
        if (className.contains("viewpager")
                || className.contains("recyclerview")
                || className.contains("clipsviewer")) {
            return true;
        }
        List<AccessibilityNodeInfo.AccessibilityAction> actions = node.getActionList();
        for (AccessibilityNodeInfo.AccessibilityAction action : actions) {
            int id = action.getId();
            if (id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId()
                    || id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId()
                    || id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD.getId()
                    || id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.getId()) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private static String cleanRaw(@Nullable CharSequence value) {
        if (TextUtils.isEmpty(value)) {
            return "";
        }
        return value.toString().replace('\n', ' ').replace('\r', ' ').trim();
    }

    @NonNull
    private static String normalizeForKey(@NonNull String value) {
        return value.toLowerCase(Locale.US).replaceAll("\\s+", " ").trim();
    }

    @NonNull
    private static String truncate(@NonNull String value, int maxLen) {
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    @NonNull
    private static String lower(@Nullable CharSequence value) {
        if (TextUtils.isEmpty(value)) {
            return "";
        }
        return value.toString().trim().toLowerCase(Locale.US);
    }

    @SuppressWarnings("deprecation")
    private static void recycleQuietly(@Nullable AccessibilityNodeInfo node) {
        if (node == null) {
            return;
        }
        try {
            node.recycle();
        } catch (IllegalStateException ignored) {
            // Already recycled.
        }
    }

    @SuppressWarnings("deprecation")
    private static void recycleWindowQuietly(@Nullable AccessibilityWindowInfo window) {
        if (window == null) {
            return;
        }
        try {
            window.recycle();
        } catch (IllegalStateException ignored) {
            // Already recycled.
        }
    }

    private void registerScreenOffReceiver() {
        if (screenOffReceiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
        );
        screenOffReceiverRegistered = true;
    }

    private void unregisterScreenOffReceiver() {
        if (!screenOffReceiverRegistered) {
            return;
        }
        try {
            unregisterReceiver(screenOffReceiver);
        } catch (IllegalArgumentException ignored) {
            // Already unregistered.
        } finally {
            screenOffReceiverRegistered = false;
        }
    }

    private void cleanup() {
        mainHandler.removeCallbacksAndMessages(null);
        exitShortFormMode();
        unregisterScreenOffReceiver();
        if (overlayController != null) {
            overlayController.destroy();
            overlayController = null;
        }
        if (activeInstance != null && activeInstance.get() == this) {
            activeInstance.clear();
            activeInstance = null;
        }
    }

    private static final int REEL_CUE_AUDIO = 1;
    private static final int REEL_CUE_FOLLOW = 1 << 1;
    private static final int REEL_CUE_LIKE = 1 << 2;
    private static final int REEL_CUE_COMMENT = 1 << 3;
    private static final int REEL_CUE_SHARE = 1 << 4;
    private static final int REEL_CUE_MORE = 1 << 5;
    private static final int REEL_CUE_REMIX = 1 << 6;

    private static final class ScreenSignals {
        boolean hasShortFormViewId = false;
        boolean hasVisibleClipsOverlay = false;
        boolean hasHomeFeedMarker = false;
        boolean hasHomeTabSelected = false;
        boolean hasStoryTrayVisible = false;
        boolean hasTopHomeHeaderVisible = false;
        boolean hasTopHomeActionBarVisible = false;
        boolean hasAudioCueInReelsZone = false;
        int reelsActionRailCueMask = 0;
        boolean hasShortFormTabSelected = false;
        boolean hasLargeVerticalPager = false;
        boolean hasOverlaySheet = false;
        boolean hasStrongNonShortFormMarker = false;
        int shortFormCueCount = 0;
        final FeedSnapshot snapshot = new FeedSnapshot();
    }

    private static final class FeedSnapshot {
        String author = "";
        String audio = "";
        String caption = "";
        final String[] extraTokens = new String[4];
        int extraTokensCount = 0;
        String contentKey = "";

        void addExtraToken(@NonNull String token) {
            if (extraTokensCount >= extraTokens.length) {
                return;
            }
            extraTokens[extraTokensCount++] = token;
        }

        void finalizeContentKey() {
            StringBuilder sb = new StringBuilder(128);
            sb.append("a:").append(author)
                    .append("|u:").append(audio)
                    .append("|c:").append(caption);
            if (author.isEmpty() && audio.isEmpty() && caption.isEmpty()) {
                for (int i = 0; i < extraTokensCount; i++) {
                    sb.append("|e").append(i).append(':').append(extraTokens[i]);
                }
            }
            contentKey = sb.toString();
        }

        boolean hasEnoughIdentity() {
            return !author.isEmpty()
                    || !audio.isEmpty()
                    || caption.length() >= 6
                    || extraTokensCount >= 2;
        }

        boolean isDifferentFrom(@NonNull FeedSnapshot other) {
            if (contentKey.equals(other.contentKey)) {
                return false;
            }
            if (!author.isEmpty() && !other.author.isEmpty() && !author.equals(other.author)) {
                return true;
            }
            if (!audio.isEmpty() && !other.audio.isEmpty() && !audio.equals(other.audio)) {
                return true;
            }
            if (caption.length() >= 8 && other.caption.length() >= 8) {
                String p1 = truncate(caption, 20);
                String p2 = truncate(other.caption, 20);
                if (!p1.equals(p2) && !caption.startsWith(other.caption) && !other.caption.startsWith(caption)) {
                    return true;
                }
            }
            boolean captionsCompatible = caption.equals(other.caption)
                    || (!caption.isEmpty() && !other.caption.isEmpty()
                    && (caption.startsWith(other.caption) || other.caption.startsWith(caption)));
            if (author.equals(other.author) && audio.equals(other.audio) && captionsCompatible) {
                return false;
            }
            return hasLowTokenOverlap(other);
        }

        private boolean hasLowTokenOverlap(@NonNull FeedSnapshot other) {
            Set<String> t1 = tokenize(this);
            Set<String> t2 = tokenize(other);
            if (t1.isEmpty() || t2.isEmpty()) {
                return !contentKey.equals(other.contentKey);
            }
            int common = 0;
            for (String token : t1) {
                if (t2.contains(token)) {
                    common++;
                }
            }
            int union = t1.size() + t2.size() - common;
            float jaccard = union > 0 ? (float) common / union : 1f;
            return jaccard < 0.35f;
        }

        private static Set<String> tokenize(@NonNull FeedSnapshot snap) {
            Set<String> tokens = new HashSet<>();
            addWords(tokens, snap.author);
            addWords(tokens, snap.audio);
            addWords(tokens, snap.caption);
            for (int i = 0; i < snap.extraTokensCount; i++) {
                addWords(tokens, snap.extraTokens[i]);
            }
            return tokens;
        }

        private static void addWords(@NonNull Set<String> out, @Nullable String s) {
            if (s == null || s.isEmpty()) {
                return;
            }
            for (String part : s.split("[\\s·,._|]+")) {
                if (part.length() >= 2) {
                    out.add(part);
                }
            }
        }

        @NonNull
        String summary() {
            return "author=" + author + ", audio=" + truncate(audio, 20) + ", cap=" + truncate(caption, 20);
        }
    }
}
