package com.reelpulse.app;

import android.animation.ValueAnimator;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.Locale;

/**
 * Glassmorphic 3-tab MainActivity for ReelCompanion:
 *  - Dashboard: Companion selector (NYX/BUD/NEO), 5-level animated showcase,
 *               Est. Spent / Reclaimed / Streak stats, live simulation & share card
 *  - Insights: 7-day stacked glass bar chart, Reels vs Shorts split, analytics grid
 *  - Settings: Personal Goal, synchronized SeekBar + EditText Daily Limit (5..200),
 *              Block Mode, Pre-Entry Mindful Pause toggle & System Permissions panel
 */
public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_OPEN_PROOF_TASK = "extra_open_proof_task";

    private static final int TAB_DASHBOARD = 0;
    private static final int TAB_INSIGHTS = 1;
    private static final int TAB_SETTINGS = 2;

    private static final int PROGRESS_MAX = 1000;
    private static final int MIN_PROOF_CHARS = 15;
    private static final long BONUS_UI_TICK_MS = 1000L;

    private final android.os.Handler uiHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private ReelStatsManager statsManager;

    private View rootGlassContainer;
    private View bottomGlassNav;
    private View cardMasterSwitch;

    private ScrollView mainScrollView;
    private ViewGroup tabsTransitionRoot;
    private LinearLayout layoutTabDashboard;
    private LinearLayout layoutTabInsights;
    private LinearLayout layoutTabSettings;
    private TextView navTabDashboard;
    private TextView navTabInsights;
    private TextView navTabSettings;

    private View dotMasterStatus;
    private TextView tvMasterStatusTitle;
    private TextView tvMasterStatusDesc;
    private SwitchMaterial switchMasterPower;

    private TextView badgeBlockedHeader;
    private MaterialCardView cardSelectNyx;
    private MaterialCardView cardSelectBud;
    private MaterialCardView cardSelectNeo;
    private PetView petThumbNyx;
    private PetView petThumbBud;
    private PetView petThumbNeo;

    private MaterialCardView cardPetShowcase;
    private TextView tvLevelBadge;
    private PetView petHeroView;
    private TextView tvPetStatusText;
    private TextView tvActiveGoalPill;
    private TextView tvDashboardGuiltBanner;
    private TextView tvProgressRatio;
    private TextView tvProgressPercent;
    private ProgressBar pbDailyProgress;
    private TextView tvTodayDate;

    private TextView tvDashSpent;
    private TextView tvReclaimedTime;
    private TextView tvDashStreak;

    private MaterialButton btnSimulateScroll;
    private MaterialButton btnResetCounter;
    private MaterialButton btnOpenLockScreen;

    // Insights tab views
    private WeeklyBarChartView chartWeeklyHistory;
    private TextView tvSplitReelsCount;
    private ProgressBar pbSplitReels;
    private TextView tvSplitShortsCount;
    private ProgressBar pbSplitShorts;
    private TextView tvBingePace;
    private TextView tvInsightsStreak;
    private TextView tvInsightsSpent;
    private TextView tvInsightsReclaimed;

    // Settings tab views
    private TextInputEditText etUserGoal;
    private ChipGroup chipGroupGoalPresets;
    private SeekBar seekbarDailyLimit;
    private EditText etDailyLimit;
    private ChipGroup chipGroupBlockMode;
    private SwitchMaterial switchMindfulPause;
    private View cardBonusDuration;
    private TextView tvBonusDurationLabel;
    private SeekBar seekbarBonusDuration;
    private ChipGroup chipGroupBonusPresets;
    private TextView badgeOverlayStatus;
    private TextView badgeAccessibilityStatus;

    private int currentTab = TAB_DASHBOARD;

    @Nullable
    private ValueAnimator progressAnimator;
    @Nullable
    private AlertDialog activeLockDialog;
    @Nullable
    private AlertDialog activeProofDialog;

    @Nullable
    private LinearLayout activeProofPreviewLayout;
    @Nullable
    private ImageView activeProofPreviewImage;
    @Nullable
    private Uri selectedProofImageUri;
    @Nullable
    private Bitmap selectedProofBitmap;

    private boolean syncingLimitControls = false;
    private boolean syncingGoalInput = false;
    private boolean syncingBlockModeChips = false;
    private boolean syncingPauseSwitch = false;
    private boolean syncingMasterSwitch = false;
    private boolean syncingBonusSeekbar = false;
    private boolean lockDialogDismissedThisSession = false;

    private final Runnable bonusUiTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (statsManager == null) {
                return;
            }
            if (statsManager.clearBonusIfExpired()) {
                ReelsCounterService.notifyCountChanged();
                renderAll(true);
                return;
            }
            renderShowcase(false);
        }
    };

    private final ActivityResultLauncher<String> galleryPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    selectedProofImageUri = uri;
                    selectedProofBitmap = null;
                    renderProofImagePreview();
                }
            });

    private final ActivityResultLauncher<Void> cameraPreviewLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicturePreview(), bitmap -> {
                if (bitmap != null) {
                    selectedProofBitmap = bitmap;
                    selectedProofImageUri = null;
                    renderProofImagePreview();
                }
            });

    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            (sharedPreferences, key) -> {
                if (key == null
                        || key.equals(ReelStatsManager.KEY_TODAY_COUNT)
                        || key.equals(ReelStatsManager.KEY_REELS_COUNT)
                        || key.equals(ReelStatsManager.KEY_SHORTS_COUNT)
                        || key.equals(ReelStatsManager.KEY_DAILY_LIMIT)
                        || key.equals(ReelStatsManager.KEY_SELECTED_PET)
                        || key.equals(ReelStatsManager.KEY_IS_BLOCKED_TODAY)
                        || key.equals(ReelStatsManager.KEY_RECLAIMED_MINUTES)
                        || key.equals(ReelStatsManager.KEY_CLEAN_STREAK_DAYS)
                        || key.equals(ReelStatsManager.KEY_USER_GOAL)
                        || key.equals(ReelStatsManager.KEY_BLOCK_MODE)
                        || key.equals(ReelStatsManager.KEY_PRE_ENTRY_PAUSE_ENABLED)
                        || key.equals(ReelStatsManager.KEY_APP_ENABLED)
                        || key.equals(ReelStatsManager.KEY_BONUS_DURATION_MINUTES)
                        || key.equals(ReelStatsManager.KEY_BONUS_DURATION_TOTAL_MS)
                        || key.equals(ReelStatsManager.KEY_BONUS_UNTIL_TIMESTAMP)) {
                    runOnUiThread(() -> renderAll(true));
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        statsManager = new ReelStatsManager(this);

        // First-time user onboarding gate
        if (!statsManager.hasCompletedOnboarding()) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_main);

        bindViews();
        configurePetViews();
        setupNavigationTabs();
        setupGoalAndLimitControls();
        setupActionListeners();
        selectTab(TAB_DASHBOARD, false);
    }

    private void bindViews() {
        rootGlassContainer = findViewById(R.id.root_glass_container);
        bottomGlassNav = findViewById(R.id.bottom_glass_nav);
        cardMasterSwitch = findViewById(R.id.card_master_switch);

        mainScrollView = findViewById(R.id.main_scroll_view);
        tabsTransitionRoot = findViewById(R.id.tabs_transition_root);
        layoutTabDashboard = findViewById(R.id.layout_tab_dashboard);
        layoutTabInsights = findViewById(R.id.layout_tab_insights);
        layoutTabSettings = findViewById(R.id.layout_tab_settings);
        navTabDashboard = findViewById(R.id.nav_tab_dashboard);
        navTabInsights = findViewById(R.id.nav_tab_insights);
        navTabSettings = findViewById(R.id.nav_tab_settings);

        dotMasterStatus = findViewById(R.id.dot_master_status);
        tvMasterStatusTitle = findViewById(R.id.tv_master_status_title);
        tvMasterStatusDesc = findViewById(R.id.tv_master_status_desc);
        switchMasterPower = findViewById(R.id.switch_master_power);

        badgeBlockedHeader = findViewById(R.id.badge_blocked_header);
        cardSelectNyx = findViewById(R.id.card_select_nyx);
        cardSelectBud = findViewById(R.id.card_select_bud);
        cardSelectNeo = findViewById(R.id.card_select_neo);
        petThumbNyx = findViewById(R.id.pet_thumb_nyx);
        petThumbBud = findViewById(R.id.pet_thumb_bud);
        petThumbNeo = findViewById(R.id.pet_thumb_neo);

        cardPetShowcase = findViewById(R.id.card_pet_showcase);
        tvLevelBadge = findViewById(R.id.tv_level_badge);
        petHeroView = findViewById(R.id.pet_hero_view);
        tvPetStatusText = findViewById(R.id.tv_pet_status_text);
        tvActiveGoalPill = findViewById(R.id.tv_active_goal_pill);
        tvDashboardGuiltBanner = findViewById(R.id.tv_dashboard_guilt_banner);
        tvProgressRatio = findViewById(R.id.tv_progress_ratio);
        tvProgressPercent = findViewById(R.id.tv_progress_percent);
        pbDailyProgress = findViewById(R.id.pb_daily_progress);
        tvTodayDate = findViewById(R.id.tv_today_date);

        tvDashSpent = findViewById(R.id.tv_dash_spent);
        tvReclaimedTime = findViewById(R.id.tv_reclaimed_time);
        tvDashStreak = findViewById(R.id.tv_dash_streak);

        btnSimulateScroll = findViewById(R.id.btn_simulate_scroll);
        btnResetCounter = findViewById(R.id.btn_reset_counter);
        btnOpenLockScreen = findViewById(R.id.btn_open_lock_screen);

        chartWeeklyHistory = findViewById(R.id.chart_weekly_history);
        tvSplitReelsCount = findViewById(R.id.tv_split_reels_count);
        pbSplitReels = findViewById(R.id.pb_split_reels);
        tvSplitShortsCount = findViewById(R.id.tv_split_shorts_count);
        pbSplitShorts = findViewById(R.id.pb_split_shorts);
        tvBingePace = findViewById(R.id.tv_binge_pace);
        tvInsightsStreak = findViewById(R.id.tv_insights_streak);
        tvInsightsSpent = findViewById(R.id.tv_insights_spent);
        tvInsightsReclaimed = findViewById(R.id.tv_insights_reclaimed);

        etUserGoal = findViewById(R.id.et_user_goal);
        chipGroupGoalPresets = findViewById(R.id.chip_group_goal_presets);
        seekbarDailyLimit = findViewById(R.id.seekbar_daily_limit);
        etDailyLimit = findViewById(R.id.et_daily_limit);
        chipGroupBlockMode = findViewById(R.id.chip_group_block_mode);
        switchMindfulPause = findViewById(R.id.switch_mindful_pause);
        cardBonusDuration = findViewById(R.id.card_bonus_duration);
        tvBonusDurationLabel = findViewById(R.id.tv_bonus_duration_label);
        seekbarBonusDuration = findViewById(R.id.seekbar_bonus_duration);
        chipGroupBonusPresets = findViewById(R.id.chip_group_bonus_presets);
        badgeOverlayStatus = findViewById(R.id.badge_overlay_status);
        badgeAccessibilityStatus = findViewById(R.id.badge_accessibility_status);
    }

    private void configurePetViews() {
        petHeroView.setMiniMode(false);
        petHeroView.setAmbientAnimationEnabled(true);
        configureMiniThumb(petThumbNyx, PetType.NYX);
        configureMiniThumb(petThumbBud, PetType.BUD);
        configureMiniThumb(petThumbNeo, PetType.NEO);
    }

    private void configureMiniThumb(@NonNull PetView view, @NonNull PetType type) {
        view.setMiniMode(true);
        view.setAmbientAnimationEnabled(false);
        view.setPet(type, PetState.LEVEL_1, false);
    }

    private void setupNavigationTabs() {
        navTabDashboard.setOnClickListener(v -> selectTab(TAB_DASHBOARD, true));
        navTabInsights.setOnClickListener(v -> selectTab(TAB_INSIGHTS, true));
        navTabSettings.setOnClickListener(v -> selectTab(TAB_SETTINGS, true));
    }

    private void selectTab(int tab, boolean animate) {
        currentTab = tab;
        if (animate) {
            Fade fade = new Fade();
            fade.setDuration(180L);
            TransitionManager.beginDelayedTransition(tabsTransitionRoot, fade);
        }

        layoutTabDashboard.setVisibility(tab == TAB_DASHBOARD ? View.VISIBLE : View.GONE);
        layoutTabInsights.setVisibility(tab == TAB_INSIGHTS ? View.VISIBLE : View.GONE);
        layoutTabSettings.setVisibility(tab == TAB_SETTINGS ? View.VISIBLE : View.GONE);

        PetThemeManager.PetTheme theme = PetThemeManager.getTheme(statsManager.getSelectedPet());
        styleNavPill(navTabDashboard, tab == TAB_DASHBOARD, theme);
        styleNavPill(navTabInsights, tab == TAB_INSIGHTS, theme);
        styleNavPill(navTabSettings, tab == TAB_SETTINGS, theme);

        mainScrollView.scrollTo(0, 0);
        if (tab == TAB_INSIGHTS) {
            renderInsights(true);
        }
    }

    private void styleNavPill(@NonNull TextView tabView, boolean selected, @NonNull PetThemeManager.PetTheme theme) {
        if (selected) {
            tabView.setBackground(PetThemeManager.createGlassPill(this, theme, true));
            tabView.setTextColor(0xFFFFFFFF);
            tabView.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            tabView.setBackground(null);
            tabView.setTextColor(0xFFCBD5E1);
            tabView.setTypeface(Typeface.DEFAULT);
        }
    }

    private void setupGoalAndLimitControls() {
        for (String preset : GuiltMessageEngine.GOAL_PRESETS) {
            Chip chip = new Chip(this);
            chip.setText(preset);
            chip.setCheckable(false);
            chip.setTextColor(0xFFE2E8F0);
            chip.setChipBackgroundColor(ColorStateList.valueOf(0x26FFFFFF));
            chip.setChipStrokeColor(ColorStateList.valueOf(0x38FFFFFF));
            chip.setChipStrokeWidth(1f);
            chip.setOnClickListener(v -> {
                syncingGoalInput = true;
                etUserGoal.setText(preset);
                if (etUserGoal.getText() != null) {
                    etUserGoal.setSelection(etUserGoal.getText().length());
                }
                syncingGoalInput = false;
                statsManager.setUserGoal(preset);
                renderAll(false);
            });
            chipGroupGoalPresets.addView(chip);
        }

        etUserGoal.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (syncingGoalInput) {
                    return;
                }
                statsManager.setUserGoal(s != null ? s.toString() : "");
            }
        });

        // Global Master ON/OFF switch
        switchMasterPower.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (syncingMasterSwitch) {
                return;
            }
            statsManager.setAppEnabled(isChecked);
            ReelsCounterService.notifyCountChanged();
            renderMasterSwitchState(isChecked);
        });

        seekbarDailyLimit.setMax(ReelStatsManager.MAX_DAILY_LIMIT);
        seekbarDailyLimit.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || syncingLimitControls) {
                    return;
                }
                int limit = ReelStatsManager.clampLimit(progress);
                syncingLimitControls = true;
                etDailyLimit.setText(String.valueOf(limit));
                etDailyLimit.setSelection(etDailyLimit.getText().length());
                syncingLimitControls = false;
                statsManager.setDailyLimit(limit);
                ReelsCounterService.notifyCountChanged();
                renderAll(true);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        etDailyLimit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (syncingLimitControls || s == null) {
                    return;
                }
                String text = s.toString().trim();
                if (text.isEmpty()) {
                    return;
                }
                try {
                    int parsed = Integer.parseInt(text);
                    int clamped = ReelStatsManager.clampLimit(parsed);
                    syncingLimitControls = true;
                    seekbarDailyLimit.setProgress(clamped);
                    syncingLimitControls = false;
                    statsManager.setDailyLimit(clamped);
                    ReelsCounterService.notifyCountChanged();
                    renderAll(true);
                } catch (NumberFormatException ignored) {
                    // Wait for valid number.
                }
            }
        });

        etDailyLimit.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                syncLimitInputsFromStore();
            }
        });

        chipGroupBlockMode.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (syncingBlockModeChips || checkedIds.isEmpty()) {
                return;
            }
            int id = checkedIds.get(0);
            String mode = (id == R.id.chip_mode_full_app)
                    ? ReelStatsManager.BLOCK_MODE_FULL_APP
                    : ReelStatsManager.BLOCK_MODE_REELS_ONLY;
            statsManager.setBlockMode(mode);
        });

        switchMindfulPause.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (syncingPauseSwitch) {
                return;
            }
            statsManager.setPreEntryPauseEnabled(isChecked);
        });

        // Customizable Extra Time (Bonus Duration): 1..60 min (default 15 min)
        int[] bonusPresets = new int[]{5, 10, 15, 30, 60};
        for (int mins : bonusPresets) {
            Chip chip = new Chip(this);
            chip.setText(mins + "m");
            chip.setCheckable(false);
            chip.setTextColor(0xFFE2E8F0);
            chip.setChipBackgroundColor(ColorStateList.valueOf(0x26FFFFFF));
            chip.setChipStrokeColor(ColorStateList.valueOf(0x38FFFFFF));
            chip.setChipStrokeWidth(1f);
            chip.setOnClickListener(v -> {
                statsManager.setBonusDurationMinutes(mins);
                syncBonusDurationControl();
            });
            chipGroupBonusPresets.addView(chip);
        }
        seekbarBonusDuration.setMax(ReelStatsManager.MAX_BONUS_DURATION_MINUTES - ReelStatsManager.MIN_BONUS_DURATION_MINUTES);
        seekbarBonusDuration.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || syncingBonusSeekbar) {
                    return;
                }
                int mins = ReelStatsManager.MIN_BONUS_DURATION_MINUTES + progress;
                statsManager.setBonusDurationMinutes(mins);
                tvBonusDurationLabel.setText(getString(R.string.label_extra_time_value, mins));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private void setupActionListeners() {
        cardSelectNyx.setOnClickListener(v -> selectPet(PetType.NYX));
        cardSelectBud.setOnClickListener(v -> selectPet(PetType.BUD));
        cardSelectNeo.setOnClickListener(v -> selectPet(PetType.NEO));

        btnSimulateScroll.setOnClickListener(v -> simulateScroll());
        btnResetCounter.setOnClickListener(v -> resetCounter());
        btnOpenLockScreen.setOnClickListener(v -> showPetLockDialog());

        MaterialButton btnDashShare = findViewById(R.id.btn_dash_share_card);
        MaterialButton btnInsightsShare = findViewById(R.id.btn_insights_share_card);
        btnDashShare.setOnClickListener(v -> ShareCardHelper.shareDailyFocusCard(this, statsManager));
        btnInsightsShare.setOnClickListener(v -> ShareCardHelper.shareDailyFocusCard(this, statsManager));

        MaterialButton btnOverlayPermission = findViewById(R.id.btn_overlay_permission);
        MaterialButton btnAccessibilitySettings = findViewById(R.id.btn_accessibility_settings);
        btnOverlayPermission.setOnClickListener(v -> openOverlayPermissionSettings());
        btnAccessibilitySettings.setOnClickListener(v -> openAccessibilitySettings());
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        statsManager.getPreferences().registerOnSharedPreferenceChangeListener(prefsListener);
        syncInputsFromStore();
        renderAll(false);
        renderPermissionBadges();

        Intent currentIntent = getIntent();
        if (currentIntent != null && currentIntent.getBooleanExtra(EXTRA_OPEN_PROOF_TASK, false)) {
            currentIntent.removeExtra(EXTRA_OPEN_PROOF_TASK);
            dismissDialogSafely(activeLockDialog);
            showProofGatekeeperDialog();
            return;
        }

        if (statsManager.isAppEnabled()
                && statsManager.isBlockedToday()
                && !lockDialogDismissedThisSession
                && !isAnyGateDialogShowing()) {
            showPetLockDialog();
        }
    }

    @Override
    protected void onPause() {
        uiHandler.removeCallbacks(bonusUiTickRunnable);
        statsManager.getPreferences().unregisterOnSharedPreferenceChangeListener(prefsListener);
        if (progressAnimator != null) {
            progressAnimator.cancel();
            progressAnimator = null;
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        dismissDialogSafely(activeLockDialog);
        dismissDialogSafely(activeProofDialog);
        super.onDestroy();
    }

    private void syncInputsFromStore() {
        syncingGoalInput = true;
        String goal = statsManager.getUserGoal();
        String currentText = etUserGoal.getText() != null ? etUserGoal.getText().toString() : "";
        if (!goal.equals(currentText)) {
            etUserGoal.setText(goal);
        }
        syncingGoalInput = false;

        syncLimitInputsFromStore();

        syncingBlockModeChips = true;
        String mode = statsManager.getBlockMode();
        chipGroupBlockMode.check(ReelStatsManager.BLOCK_MODE_FULL_APP.equals(mode)
                ? R.id.chip_mode_full_app
                : R.id.chip_mode_reels_only);
        syncingBlockModeChips = false;

        syncingPauseSwitch = true;
        switchMindfulPause.setChecked(statsManager.isPreEntryPauseEnabled());
        syncingPauseSwitch = false;

        boolean enabled = statsManager.isAppEnabled();
        syncingMasterSwitch = true;
        switchMasterPower.setChecked(enabled);
        syncingMasterSwitch = false;
        renderMasterSwitchState(enabled);

        syncBonusDurationControl();
    }

    private void syncBonusDurationControl() {
        int mins = statsManager.getBonusDurationMinutes();
        syncingBonusSeekbar = true;
        seekbarBonusDuration.setProgress(mins - ReelStatsManager.MIN_BONUS_DURATION_MINUTES);
        syncingBonusSeekbar = false;
        tvBonusDurationLabel.setText(getString(R.string.label_extra_time_value, mins));
    }

    private void renderMasterSwitchState(boolean enabled) {
        tvMasterStatusTitle.setText(enabled ? R.string.master_status_active : R.string.master_status_paused);
        tvMasterStatusTitle.setTextColor(enabled ? 0xFF6EE7B7 : 0xFFFDE68A);
        tvMasterStatusDesc.setText(enabled ? R.string.master_desc_active : R.string.master_desc_paused);
        dotMasterStatus.setBackgroundTintList(ColorStateList.valueOf(enabled ? 0xFF34D399 : 0xFFFBBF24));
        cardPetShowcase.animate().alpha(enabled ? 1.0f : 0.62f).setDuration(200L).start();
    }

    private void syncLimitInputsFromStore() {
        int limit = statsManager.getDailyLimit();
        syncingLimitControls = true;
        seekbarDailyLimit.setProgress(limit);
        etDailyLimit.setText(String.valueOf(limit));
        syncingLimitControls = false;
    }

    private void selectPet(@NonNull PetType type) {
        statsManager.setSelectedPet(type);
        ReelsCounterService.notifyCountChanged();
        // Smooth crossfade & bounce on pet switch
        petHeroView.animate().alpha(0.30f).scaleX(0.90f).scaleY(0.90f).setDuration(90L).withEndAction(() -> {
            renderAll(true);
            petHeroView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200L).start();
            petHeroView.playReactionBounce();
        }).start();
    }

    private void simulateScroll() {
        // Alternate simulated Reels & Shorts so Insights split chart stays vivid during demos
        String platform = (statsManager.getTodayCount() % 3 == 2)
                ? ReelStatsManager.PLATFORM_SHORTS
                : ReelStatsManager.PLATFORM_REELS;
        int newCount = statsManager.incrementPlatformCount(platform);
        int limit = statsManager.getDailyLimit();
        ReelsCounterService.notifyCountChanged();
        renderAll(true);
        petHeroView.playReactionBounce();

        if (GuiltMessageEngine.shouldShowGuiltLine(newCount, limit)) {
            String line = GuiltMessageEngine.getGuiltLine(statsManager.getUserGoal(), newCount);
            tvDashboardGuiltBanner.setText(line);
            tvDashboardGuiltBanner.setVisibility(View.VISIBLE);
        }
    }

    private void resetCounter() {
        lockDialogDismissedThisSession = false;
        statsManager.resetTodayCount();
        tvDashboardGuiltBanner.setVisibility(View.GONE);
        ReelsCounterService.notifyCountChanged();
        renderAll(true);
        Snackbar.make(btnResetCounter, R.string.msg_count_reset, Snackbar.LENGTH_SHORT).show();
    }

    private void renderAll(boolean animate) {
        renderShowcase(animate);
        renderInsights(animate && currentTab == TAB_INSIGHTS);
    }

    private void renderShowcase(boolean animate) {
        PetType selectedPet = statsManager.getSelectedPet();
        PetThemeManager.PetTheme theme = PetThemeManager.getTheme(selectedPet);
        int count = statsManager.getTodayCount();
        int limit = statsManager.getDailyLimit();
        long bonusRemainingMs = statsManager.getBonusRemainingMs();
        long totalBonusMs = statsManager.getBonusDurationTotalMs();
        boolean bonusActive = bonusRemainingMs > 0L;
        boolean blocked = !bonusActive && statsManager.isBlockedToday();
        String goal = statsManager.getUserGoal();

        // During bonus mode, drive pet mood & progress bar from ELAPSED BONUS TIME (starts at Tier 1!)
        float fraction = bonusActive
                ? ReelStatsManager.computeBonusElapsedRatio(bonusRemainingMs, totalBonusMs)
                : ReelStatsManager.getProgressFraction(count, limit);
        int percent = Math.round(bonusActive
                ? fraction * 100f
                : (count * 100f) / Math.max(1, limit));
        int level = bonusActive
                ? ReelStatsManager.computeBonusPetLevel(bonusRemainingMs, totalBonusMs)
                : PetState.computeLevel(count, limit);
        PetState state = PetState.forLevel(selectedPet, level);

        // Apply dynamic per-pet color theme across entire app (zero restart needed!)
        applyDynamicPetTheme(theme);

        uiHandler.removeCallbacks(bonusUiTickRunnable);
        if (bonusActive) {
            badgeBlockedHeader.setText("⏱ " + ReelStatsManager.formatBonusRemaining(bonusRemainingMs));
            badgeBlockedHeader.setBackgroundTintList(null);
            badgeBlockedHeader.setBackground(PetThemeManager.createGlassPill(this, theme, true));
            badgeBlockedHeader.setTextColor(level >= PetState.LEVEL_4 ? 0xFFFF8A80 : theme.primaryAccent);
            badgeBlockedHeader.setVisibility(View.VISIBLE);
            uiHandler.postDelayed(bonusUiTickRunnable, BONUS_UI_TICK_MS);
        } else if (blocked) {
            badgeBlockedHeader.setText(R.string.badge_blocked_active);
            badgeBlockedHeader.setBackgroundResource(R.drawable.bg_status_badge);
            badgeBlockedHeader.setBackgroundTintList(ColorStateList.valueOf(0xFFC62828));
            badgeBlockedHeader.setTextColor(0xFFFFFFFF);
            badgeBlockedHeader.setVisibility(View.VISIBLE);
        } else {
            badgeBlockedHeader.setVisibility(View.GONE);
        }
        btnOpenLockScreen.setVisibility(blocked ? View.VISIBLE : View.GONE);

        petThumbNyx.setPet(PetType.NYX, level, false);
        petThumbBud.setPet(PetType.BUD, level, false);
        petThumbNeo.setPet(PetType.NEO, level, false);
        PetThemeManager.stylePetSelectorCard(cardSelectNyx, selectedPet == PetType.NYX, theme);
        PetThemeManager.stylePetSelectorCard(cardSelectBud, selectedPet == PetType.BUD, theme);
        PetThemeManager.stylePetSelectorCard(cardSelectNeo, selectedPet == PetType.NEO, theme);

        // Dynamic pet-tinted glass showcase card
        cardPetShowcase.setCardBackgroundColor(theme.glassCardStrong);
        cardPetShowcase.setStrokeColor(state.isOverLimit() && !bonusActive ? 0xFFFF5252 : theme.borderStroke);
        cardPetShowcase.setStrokeWidth(Math.round(
                (state.isOverLimit() && !bonusActive ? 2.2f : 1.2f) * getResources().getDisplayMetrics().density
        ));

        petHeroView.setPet(selectedPet, level, animate);

        tvLevelBadge.setText(state.getLevelBadgeText());
        applyBadgeColor(tvLevelBadge, state.getAccentColor());
        tvLevelBadge.setTextColor(0xFFFFFFFF);

        tvPetStatusText.setText(state.getStatusText());
        tvPetStatusText.setTextColor(state.isOverLimit() ? 0xFFFF8A80 : state.getProgressColor());

        if (!goal.isEmpty()) {
            tvActiveGoalPill.setText("🎯 " + goal);
            tvActiveGoalPill.setVisibility(View.VISIBLE);
        } else {
            tvActiveGoalPill.setVisibility(View.GONE);
        }

        tvProgressRatio.setText(getString(R.string.dashboard_count_ratio, count, limit));
        tvProgressPercent.setText(getString(R.string.dashboard_percent, percent));
        tvProgressPercent.setTextColor(state.isOverLimit() ? 0xFFFF8A80 : 0xFFE2E8F0);
        tvTodayDate.setText(ReelStatsManager.getTodayKey());

        int spent = statsManager.getEstimatedMinutesSpent();
        int reclaimed = statsManager.getReclaimedMinutes();
        int streak = statsManager.getCleanStreakDays();
        tvDashSpent.setText(getString(R.string.value_minutes, spent));
        tvReclaimedTime.setText(getString(R.string.value_minutes, reclaimed));
        tvDashStreak.setText(getString(R.string.value_streak, streak));

        if (count < limit) {
            tvDashboardGuiltBanner.setVisibility(View.GONE);
        }

        applyProgressTint(pbDailyProgress, state.isOverLimit() && !bonusActive ? 0xFFFF5252 : theme.primaryAccent,
                state.isOverLimit() && !bonusActive ? 0x55FF5252 : 0x2EFFFFFF);
        PetThemeManager.applyPrimaryButton(btnSimulateScroll, theme);

        int targetProgress = Math.round(fraction * PROGRESS_MAX);
        if (animate) {
            animateDashboardProgress(targetProgress);
        } else {
            if (progressAnimator != null) {
                progressAnimator.cancel();
            }
            pbDailyProgress.setProgress(targetProgress);
        }
    }

    private void applyDynamicPetTheme(@NonNull PetThemeManager.PetTheme theme) {
        if (rootGlassContainer != null) {
            rootGlassContainer.setBackground(PetThemeManager.createAuroraBackground(this, theme));
        }
        if (bottomGlassNav != null) {
            GradientDrawable navBg = PetThemeManager.createGlassCard(this, theme, 999f, true);
            bottomGlassNav.setBackground(navBg);
        }
        PetThemeManager.applyGlassCard(cardMasterSwitch, theme, 22f, true);
        PetThemeManager.applyGlassCard(cardBonusDuration, theme, 22f, false);
        PetThemeManager.applySeekBarTint(seekbarDailyLimit, theme);
        PetThemeManager.applySeekBarTint(seekbarBonusDuration, theme);
        PetThemeManager.applySwitchTint(switchMasterPower, theme);
        PetThemeManager.applySwitchTint(switchMindfulPause, theme);
        if (tvMasterStatusTitle != null && statsManager.isAppEnabled()) {
            tvMasterStatusTitle.setTextColor(theme.primaryAccent);
        }
        if (dotMasterStatus != null && statsManager.isAppEnabled()) {
            dotMasterStatus.setBackgroundTintList(ColorStateList.valueOf(theme.primaryAccent));
        }
        if (tvActiveGoalPill != null) {
            tvActiveGoalPill.setBackground(PetThemeManager.createGlassPill(this, theme, false));
        }
        // Refresh active/inactive nav pill styling
        styleNavPill(navTabDashboard, currentTab == TAB_DASHBOARD, theme);
        styleNavPill(navTabInsights, currentTab == TAB_INSIGHTS, theme);
        styleNavPill(navTabSettings, currentTab == TAB_SETTINGS, theme);
        MaterialButton btnInsightsShare = findViewById(R.id.btn_insights_share_card);
        PetThemeManager.applyPrimaryButton(btnInsightsShare, theme);
    }

    private void renderInsights(boolean animateChart) {
        int reels = statsManager.getReelsCount();
        int shorts = statsManager.getShortsCount();
        int total = Math.max(1, reels + shorts);
        int limit = statsManager.getDailyLimit();

        chartWeeklyHistory.setData(statsManager.getLast7DaysHistory(), limit, animateChart);

        tvSplitReelsCount.setText(String.valueOf(reels));
        tvSplitShortsCount.setText(String.valueOf(shorts));
        pbSplitReels.setProgress(Math.round((reels * 100f) / total));
        pbSplitShorts.setProgress(Math.round((shorts * 100f) / total));
        applyProgressTint(pbSplitReels, 0xFFFF7A8A, 0x22FFFFFF);
        applyProgressTint(pbSplitShorts, 0xFF56CCF2, 0x22FFFFFF);

        float pace = statsManager.getBingePacePerMinute();
        tvBingePace.setText(pace > 0f
                ? String.format(Locale.US, getString(R.string.value_binge_pace), pace)
                : getString(R.string.value_binge_pace_idle));
        tvInsightsStreak.setText(getString(R.string.value_streak, statsManager.getCleanStreakDays()));
        tvInsightsSpent.setText(getString(R.string.value_minutes, statsManager.getEstimatedMinutesSpent()));
        tvInsightsReclaimed.setText(getString(R.string.value_minutes, statsManager.getReclaimedMinutes()));
    }

    // =========================================================================
    // VIRTUAL PET LOCK SCREEN & PROOF-OF-TASK GATEKEEPER
    // =========================================================================
    private void showPetLockDialog() {
        dismissDialogSafely(activeLockDialog);

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_pet_lock, null);
        PetThemeManager.PetTheme lockTheme = PetThemeManager.getTheme(statsManager.getSelectedPet());
        applyOpaqueDialogCard(dialogView, lockTheme, 28f);
        PetView petLockView = dialogView.findViewById(R.id.pet_lock_view);
        TextView tvLockMessage = dialogView.findViewById(R.id.tv_lock_message);
        TextView tvGuiltQuote = dialogView.findViewById(R.id.tv_lock_guilt_quote);
        MaterialButton btnOpenAnyway = dialogView.findViewById(R.id.btn_lock_open_anyway);
        MaterialButton btnDirectUnblock = dialogView.findViewById(R.id.btn_lock_direct_unblock);

        petLockView.setMiniMode(false);
        petLockView.setAmbientAnimationEnabled(true);
        petLockView.setPet(statsManager.getSelectedPet(), PetState.LEVEL_5, true);

        String goal = statsManager.getUserGoal();
        tvLockMessage.setText(goal.isEmpty()
                ? getString(R.string.lock_message_default)
                : getString(R.string.lock_message_goal, goal));
        tvGuiltQuote.setText(GuiltMessageEngine.getGuiltLine(goal, statsManager.getTodayCount()));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();
        applyDialogWindowScrim(dialog);

        dialog.setOnCancelListener(d -> lockDialogDismissedThisSession = true);

        btnOpenAnyway.setOnClickListener(v -> {
            dismissDialogSafely(activeLockDialog);
            showProofGatekeeperDialog();
        });
        btnDirectUnblock.setOnClickListener(v -> confirmDirectUnblock(dialog));

        activeLockDialog = dialog;
        dialog.show();
    }

    private void showProofGatekeeperDialog() {
        dismissDialogSafely(activeProofDialog);
        selectedProofImageUri = null;
        selectedProofBitmap = null;

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_proof_gatekeeper, null);
        PetThemeManager.PetTheme proofTheme = PetThemeManager.getTheme(statsManager.getSelectedPet());
        applyOpaqueDialogCard(dialogView, proofTheme, 26f);
        PetView petProofView = dialogView.findViewById(R.id.pet_proof_view);
        TextView tvProofTask = dialogView.findViewById(R.id.tv_proof_task);
        TextInputLayout tilProofNotes = dialogView.findViewById(R.id.til_proof_notes);
        TextInputEditText etProofNotes = dialogView.findViewById(R.id.et_proof_notes);

        MaterialButton btnGallery = dialogView.findViewById(R.id.btn_proof_gallery);
        MaterialButton btnCamera = dialogView.findViewById(R.id.btn_proof_camera);
        MaterialButton btnRemovePhoto = dialogView.findViewById(R.id.btn_proof_remove_photo);
        activeProofPreviewLayout = dialogView.findViewById(R.id.layout_proof_preview);
        activeProofPreviewImage = dialogView.findViewById(R.id.iv_proof_preview);

        MaterialButton btnSubmitProof = dialogView.findViewById(R.id.btn_proof_submit);
        MaterialButton btnDirectUnblock = dialogView.findViewById(R.id.btn_proof_direct_unblock);

        petProofView.setMiniMode(false);
        petProofView.setAmbientAnimationEnabled(false);
        petProofView.setPet(statsManager.getSelectedPet(), PetState.LEVEL_4, false);

        tvProofTask.setText(GuiltMessageEngine.generateMediumTask(statsManager.getUserGoal()));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();
        applyDialogWindowScrim(dialog);

        btnGallery.setOnClickListener(v -> {
            try {
                galleryPickerLauncher.launch("image/*");
            } catch (ActivityNotFoundException e) {
                Snackbar.make(btnSimulateScroll, R.string.msg_settings_unavailable, Snackbar.LENGTH_SHORT).show();
            }
        });
        btnCamera.setOnClickListener(v -> {
            try {
                cameraPreviewLauncher.launch(null);
            } catch (ActivityNotFoundException e) {
                Snackbar.make(btnSimulateScroll, R.string.msg_settings_unavailable, Snackbar.LENGTH_SHORT).show();
            }
        });
        btnRemovePhoto.setOnClickListener(v -> {
            selectedProofImageUri = null;
            selectedProofBitmap = null;
            renderProofImagePreview();
        });

        btnSubmitProof.setOnClickListener(v -> {
            String note = etProofNotes.getText() != null ? etProofNotes.getText().toString().trim() : "";
            if (note.length() < MIN_PROOF_CHARS) {
                tilProofNotes.setError(getString(R.string.msg_proof_too_short));
                return;
            }
            tilProofNotes.setError(null);
            statsManager.recordProofSubmission(note);
            int bonusMins = statsManager.getBonusDurationMinutes();
            lockDialogDismissedThisSession = false;
            dismissDialogSafely(activeProofDialog);
            ReelsCounterService.notifyCountChanged();
            renderAll(true);
            Snackbar.make(btnSimulateScroll, getString(R.string.msg_proof_unlocked, bonusMins), Snackbar.LENGTH_LONG).show();
        });

        btnDirectUnblock.setOnClickListener(v -> confirmDirectUnblock(dialog));

        dialog.setOnDismissListener(d -> {
            activeProofPreviewLayout = null;
            activeProofPreviewImage = null;
        });

        activeProofDialog = dialog;
        dialog.show();
    }

    private void renderProofImagePreview() {
        if (activeProofPreviewLayout == null || activeProofPreviewImage == null) {
            return;
        }
        if (selectedProofBitmap != null) {
            activeProofPreviewImage.setImageBitmap(selectedProofBitmap);
            activeProofPreviewLayout.setVisibility(View.VISIBLE);
        } else if (selectedProofImageUri != null) {
            activeProofPreviewImage.setImageURI(selectedProofImageUri);
            activeProofPreviewLayout.setVisibility(View.VISIBLE);
        } else {
            activeProofPreviewLayout.setVisibility(View.GONE);
        }
    }

    private void confirmDirectUnblock(@Nullable AlertDialog parentDialog) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.confirm_unblock_title)
                .setMessage(R.string.confirm_unblock_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_confirm_unblock, (d, which) -> {
                    statsManager.setBlockedToday(false);
                    lockDialogDismissedThisSession = false;
                    dismissDialogSafely(parentDialog);
                    dismissDialogSafely(activeLockDialog);
                    dismissDialogSafely(activeProofDialog);
                    ReelsCounterService.notifyCountChanged();
                    renderAll(true);
                    Snackbar.make(btnSimulateScroll, R.string.msg_direct_unblocked, Snackbar.LENGTH_SHORT).show();
                })
                .show();
    }

    private void applyDialogWindowScrim(@NonNull AlertDialog dialog) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            dialog.getWindow().setDimAmount(0.80f);
        }
    }

    private void applyOpaqueDialogCard(@NonNull View cardView, @NonNull PetThemeManager.PetTheme theme, float cornerDp) {
        float density = getResources().getDisplayMetrics().density;
        GradientDrawable card = new GradientDrawable();
        card.setShape(GradientDrawable.RECTANGLE);
        card.setCornerRadius(cornerDp * density);
        card.setColor((0xF8 << 24) | (theme.glassTint & 0x00FFFFFF));
        card.setStroke(Math.max(1, Math.round(1.2f * density)), theme.borderStroke);
        cardView.setBackground(card);
    }

    private boolean isAnyGateDialogShowing() {
        return (activeLockDialog != null && activeLockDialog.isShowing())
                || (activeProofDialog != null && activeProofDialog.isShowing());
    }

    private static void dismissDialogSafely(@Nullable AlertDialog dialog) {
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private void styleSelectorCard(@NonNull MaterialCardView card, boolean selected, @NonNull PetState state) {
        float density = getResources().getDisplayMetrics().density;
        card.setCardBackgroundColor(selected
                ? ((0x3A << 24) | (state.getAccentColor() & 0x00FFFFFF))
                : 0x1EFFFFFF);
        card.setStrokeColor(selected ? state.getProgressColor() : 0x36FFFFFF);
        card.setStrokeWidth(Math.round((selected ? 2.0f : 1.0f) * density));
    }

    private void animateDashboardProgress(int targetProgress) {
        if (progressAnimator != null) {
            progressAnimator.cancel();
        }
        int start = pbDailyProgress.getProgress();
        if (start == targetProgress) {
            return;
        }
        progressAnimator = ValueAnimator.ofInt(start, targetProgress);
        progressAnimator.setDuration(260L);
        progressAnimator.setInterpolator(new DecelerateInterpolator());
        progressAnimator.addUpdateListener(anim ->
                pbDailyProgress.setProgress((int) anim.getAnimatedValue()));
        progressAnimator.start();
    }

    private void applyProgressTint(@NonNull ProgressBar bar, int fillColor, int bgColor) {
        Drawable drawable = bar.getProgressDrawable();
        if (!(drawable instanceof LayerDrawable)) {
            return;
        }
        LayerDrawable layers = (LayerDrawable) drawable.mutate();
        Drawable progressLayer = layers.findDrawableByLayerId(android.R.id.progress);
        if (progressLayer instanceof ClipDrawable) {
            Drawable inner = ((ClipDrawable) progressLayer).getDrawable();
            if (inner instanceof GradientDrawable) {
                ((GradientDrawable) inner.mutate()).setColor(fillColor);
            }
        }
        Drawable bgLayer = layers.findDrawableByLayerId(android.R.id.background);
        if (bgLayer instanceof GradientDrawable) {
            ((GradientDrawable) bgLayer.mutate()).setColor(bgColor);
        }
    }

    private void renderPermissionBadges() {
        updateStatusBadge(badgeOverlayStatus, ReelStatsManager.isOverlayPermissionGranted(this));
        updateStatusBadge(badgeAccessibilityStatus, ReelStatsManager.isAccessibilityServiceEnabled(this));
    }

    private void updateStatusBadge(@NonNull TextView badge, boolean enabled) {
        badge.setText(enabled ? R.string.status_active : R.string.status_inactive);
        int bgColor = ContextCompat.getColor(
                this,
                enabled ? R.color.status_enabled_bg : R.color.status_disabled_bg
        );
        int textColor = ContextCompat.getColor(
                this,
                enabled ? R.color.status_enabled_text : R.color.status_disabled_text
        );
        applyBadgeColor(badge, bgColor);
        badge.setTextColor(textColor);
    }

    private void applyBadgeColor(@NonNull TextView badge, int color) {
        Drawable background = badge.getBackground();
        if (background instanceof GradientDrawable) {
            ((GradientDrawable) background.mutate()).setColor(color);
        } else {
            badge.setBackgroundColor(color);
        }
    }

    private void openOverlayPermissionSettings() {
        Intent intent = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())
        );
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (ActivityNotFoundException fallbackError) {
                Snackbar.make(btnResetCounter, R.string.msg_settings_unavailable, Snackbar.LENGTH_SHORT)
                        .show();
            }
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (ActivityNotFoundException e) {
            Snackbar.make(btnResetCounter, R.string.msg_settings_unavailable, Snackbar.LENGTH_SHORT)
                    .show();
        }
    }
}
