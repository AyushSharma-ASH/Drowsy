package com.reelpulse.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputEditText;

/**
 * First-time 4-step frosted-glass onboarding flow for Drowsy:
 *  1. Pick Your Companion (NYX, BUD, NEO)
 *  2. Set Your Goal
 *  3. Daily Limit (5..400, default 30) & Block Mode
 *  4. Permissions & Finish
 */
public class OnboardingActivity extends AppCompatActivity {

    private static final int TOTAL_STEPS = 4;

    private ReelStatsManager statsManager;
    private int currentStep = 0;

    private TextView tvStepLabel;
    private View[] stepDots;
    private View[] stepLayouts;

    private PetView petPreview;
    private TextView tvPetName;
    private MaterialCardView cardNyx;
    private MaterialCardView cardBud;
    private MaterialCardView cardNeo;

    private TextInputEditText etGoal;
    private ChipGroup chipGroupGoals;

    private SeekBar seekBarLimit;
    private EditText etLimit;
    private ChipGroup chipGroupMode;

    private TextView badgeOverlay;
    private TextView badgeAccessibility;

    private MaterialButton btnBack;
    private MaterialButton btnNext;

    private boolean syncingLimit = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);

        statsManager = new ReelStatsManager(this);

        tvStepLabel = findViewById(R.id.tv_onboarding_step_label);
        stepDots = new View[]{
                findViewById(R.id.dot_step_1),
                findViewById(R.id.dot_step_2),
                findViewById(R.id.dot_step_3),
                findViewById(R.id.dot_step_4)
        };
        stepLayouts = new View[]{
                findViewById(R.id.step_layout_1),
                findViewById(R.id.step_layout_2),
                findViewById(R.id.step_layout_3),
                findViewById(R.id.step_layout_4)
        };

        petPreview = findViewById(R.id.pet_onboarding_preview);
        tvPetName = findViewById(R.id.tv_onboarding_pet_name);
        cardNyx = findViewById(R.id.onb_card_nyx);
        cardBud = findViewById(R.id.onb_card_bud);
        cardNeo = findViewById(R.id.onb_card_neo);

        PetView thumbNyx = findViewById(R.id.onb_thumb_nyx);
        PetView thumbBud = findViewById(R.id.onb_thumb_bud);
        PetView thumbNeo = findViewById(R.id.onb_thumb_neo);
        thumbNyx.setMiniMode(true);
        thumbBud.setMiniMode(true);
        thumbNeo.setMiniMode(true);
        thumbNyx.setPet(PetType.NYX, PetState.LEVEL_1, false);
        thumbBud.setPet(PetType.BUD, PetState.LEVEL_1, false);
        thumbNeo.setPet(PetType.NEO, PetState.LEVEL_1, false);

        petPreview.setMiniMode(false);
        petPreview.setAmbientAnimationEnabled(true);

        cardNyx.setOnClickListener(v -> selectPet(PetType.NYX));
        cardBud.setOnClickListener(v -> selectPet(PetType.BUD));
        cardNeo.setOnClickListener(v -> selectPet(PetType.NEO));

        // Step 2: Goals
        etGoal = findViewById(R.id.et_onboarding_goal);
        chipGroupGoals = findViewById(R.id.onb_chip_group_goals);
        etGoal.setText(statsManager.getUserGoal());
        for (String preset : GuiltMessageEngine.GOAL_PRESETS) {
            Chip chip = new Chip(this);
            chip.setText(preset);
            chip.setCheckable(false);
            chip.setTextColor(0xFFE2E8F0);
            chip.setChipBackgroundColor(ColorStateList.valueOf(0x28FFFFFF));
            chip.setChipStrokeColor(ColorStateList.valueOf(0x40FFFFFF));
            chip.setChipStrokeWidth(1f);
            chip.setOnClickListener(v -> {
                etGoal.setText(preset);
                if (etGoal.getText() != null) {
                    etGoal.setSelection(etGoal.getText().length());
                }
                statsManager.setUserGoal(preset);
            });
            chipGroupGoals.addView(chip);
        }

        // Step 3: Limit (5..400, default 30) & Block Mode
        seekBarLimit = findViewById(R.id.onb_seekbar_limit);
        etLimit = findViewById(R.id.onb_et_limit);
        chipGroupMode = findViewById(R.id.onb_chip_group_mode);

        int initialLimit = statsManager.getDailyLimit();
        seekBarLimit.setMax(ReelStatsManager.MAX_DAILY_LIMIT);
        syncingLimit = true;
        seekBarLimit.setProgress(initialLimit);
        etLimit.setText(String.valueOf(initialLimit));
        syncingLimit = false;

        seekBarLimit.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || syncingLimit) return;
                int clamped = ReelStatsManager.clampLimit(progress);
                syncingLimit = true;
                etLimit.setText(String.valueOf(clamped));
                etLimit.setSelection(etLimit.getText().length());
                syncingLimit = false;
                statsManager.setDailyLimit(clamped);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        etLimit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (syncingLimit || s == null) return;
                String str = s.toString().trim();
                if (str.isEmpty()) return;
                try {
                    int clamped = ReelStatsManager.clampLimit(Integer.parseInt(str));
                    syncingLimit = true;
                    seekBarLimit.setProgress(clamped);
                    syncingLimit = false;
                    statsManager.setDailyLimit(clamped);
                } catch (NumberFormatException ignored) {}
            }
        });

        chipGroupMode.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            statsManager.setBlockMode(
                    checkedIds.get(0) == R.id.onb_chip_full_app
                            ? ReelStatsManager.BLOCK_MODE_FULL_APP
                            : ReelStatsManager.BLOCK_MODE_REELS_ONLY
            );
        });

        // Step 4: Permissions
        badgeOverlay = findViewById(R.id.onb_badge_overlay);
        badgeAccessibility = findViewById(R.id.onb_badge_accessibility);
        findViewById(R.id.onb_btn_overlay).setOnClickListener(v -> openOverlaySettings());
        findViewById(R.id.onb_btn_accessibility).setOnClickListener(v -> openAccessibilitySettings());

        // Navigation buttons
        btnBack = findViewById(R.id.onb_btn_back);
        btnNext = findViewById(R.id.onb_btn_next);
        btnBack.setOnClickListener(v -> {
            if (currentStep > 0) showStep(currentStep - 1, false);
        });
        btnNext.setOnClickListener(v -> {
            if (currentStep == 1 && etGoal.getText() != null) {
                statsManager.setUserGoal(etGoal.getText().toString());
            }
            if (currentStep < TOTAL_STEPS - 1) {
                showStep(currentStep + 1, true);
            } else {
                finishOnboarding();
            }
        });

        selectPet(statsManager.getSelectedPet());
        showStep(0, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionBadges();
    }

    private void selectPet(@NonNull PetType type) {
        statsManager.setSelectedPet(type);
        PetThemeManager.PetTheme theme = PetThemeManager.getTheme(type);
        View root = findViewById(android.R.id.content);
        if (root instanceof ViewGroup && ((ViewGroup) root).getChildCount() > 0) {
            ((ViewGroup) root).getChildAt(0).setBackground(
                    PetThemeManager.createAuroraBackground(this, theme)
            );
        }
        PetThemeManager.applySeekBarTint(seekBarLimit, theme);
        PetThemeManager.applyPrimaryButton(btnNext, theme);
        for (View stepView : stepLayouts) {
            PetThemeManager.applyGlassCard(stepView, theme, 26f, true);
        }
        petPreview.animate().alpha(0.35f).setDuration(90L).withEndAction(() -> {
            petPreview.setPet(type, PetState.LEVEL_1, true);
            petPreview.animate().alpha(1f).setDuration(180L).start();
        }).start();
        tvPetName.setText(getString(type.getNameRes()) + " • " + getString(type.getRoleRes()));
        tvPetName.setTextColor(theme.primaryAccent);
        PetThemeManager.stylePetSelectorCard(cardNyx, type == PetType.NYX, theme);
        PetThemeManager.stylePetSelectorCard(cardBud, type == PetType.BUD, theme);
        PetThemeManager.stylePetSelectorCard(cardNeo, type == PetType.NEO, theme);
    }

    private void stylePetCard(@NonNull MaterialCardView card, boolean selected) {
        float d = getResources().getDisplayMetrics().density;
        card.setCardBackgroundColor(selected ? 0x3334D399 : 0x1EFFFFFF);
        card.setStrokeColor(selected ? 0xFF34D399 : 0x38FFFFFF);
        card.setStrokeWidth(Math.round((selected ? 2.0f : 1.0f) * d));
    }

    private void showStep(int step, boolean forward) {
        int prev = currentStep;
        currentStep = step;

        tvStepLabel.setText(getString(R.string.onboarding_step_format, step + 1));
        btnBack.setVisibility(step > 0 ? View.VISIBLE : View.INVISIBLE);
        btnNext.setText(step == TOTAL_STEPS - 1 ? R.string.btn_finish_start : R.string.btn_next);

        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < stepDots.length; i++) {
            ViewGroup.LayoutParams lp = stepDots[i].getLayoutParams();
            lp.width = Math.round((i == step ? 28 : 12) * d);
            stepDots[i].setLayoutParams(lp);
            stepDots[i].setAlpha(i == step ? 1f : 0.4f);
        }

        for (int i = 0; i < stepLayouts.length; i++) {
            View v = stepLayouts[i];
            if (i == step) {
                v.setVisibility(View.VISIBLE);
                v.setAlpha(0f);
                v.setTranslationX((forward ? 32f : -32f) * d);
                v.animate()
                        .alpha(1f)
                        .translationX(0f)
                        .setDuration(240L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else if (i == prev) {
                v.animate().cancel();
                v.setVisibility(View.GONE);
            } else {
                v.setVisibility(View.GONE);
            }
        }
    }

    private void updatePermissionBadges() {
        applyBadge(badgeOverlay, ReelStatsManager.isOverlayPermissionGranted(this));
        applyBadge(badgeAccessibility, ReelStatsManager.isAccessibilityServiceEnabled(this));
    }

    private void applyBadge(@NonNull TextView badge, boolean active) {
        badge.setText(active ? R.string.status_active : R.string.status_inactive);
        int bg = ContextCompat.getColor(this, active ? R.color.status_enabled_bg : R.color.status_disabled_bg);
        int txt = ContextCompat.getColor(this, active ? R.color.status_enabled_text : R.color.status_disabled_text);
        Drawable d = badge.getBackground();
        if (d instanceof GradientDrawable) {
            ((GradientDrawable) d.mutate()).setColor(bg);
        }
        badge.setTextColor(txt);
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (ActivityNotFoundException ignored) {}
    }

    private void finishOnboarding() {
        if (etGoal.getText() != null) {
            statsManager.setUserGoal(etGoal.getText().toString());
        }
        statsManager.setAppEnabled(true);
        statsManager.setHasCompletedOnboarding(true);
        startActivity(new Intent(this, MainActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }
}
