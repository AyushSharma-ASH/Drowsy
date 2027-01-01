package com.reelpulse.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Custom-drawn animated Virtual Pet companion supporting 3 unique characters
 * (NYX, BUD, NEO) across 5 distinct reaction levels, plus a crisp simplified
 * mini mode for the floating overlay pill and pet selector cards.
 */
public class PetView extends View {

    private static final int DEFAULT_HERO_SIZE_DP = 180;
    private static final long AMBIENT_TICK_MS = 33L; // ~30 fps smooth idle animation

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint whitePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path path = new Path();
    private final RectF rect = new RectF();

    @NonNull
    private PetType petType = PetType.NYX;
    private int level = PetState.LEVEL_1;

    private boolean miniMode = false;
    private boolean hasUserSetMiniMode = false;
    private boolean ambientAnimationEnabled = true;

    private float bounceScale = 1f;
    @Nullable
    private ValueAnimator bounceAnimator;

    private final Runnable ambientTicker = new Runnable() {
        @Override
        public void run() {
            if (!shouldRunAmbientTicker()) {
                return;
            }
            invalidate();
            postDelayed(this, AMBIENT_TICK_MS);
        }
    };

    public PetView(@NonNull Context context) {
        super(context);
        init();
    }

    public PetView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public PetView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        accentPaint.setStyle(Paint.Style.FILL);
        whitePaint.setStyle(Paint.Style.FILL);
        whitePaint.setColor(Color.WHITE);
        glowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(0x1E000000);

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
    }

    public void setMiniMode(boolean miniMode) {
        this.hasUserSetMiniMode = true;
        this.miniMode = miniMode;
        if (miniMode) {
            this.ambientAnimationEnabled = false;
        }
        updateAmbientTicker();
        invalidate();
    }

    public void setAmbientAnimationEnabled(boolean enabled) {
        this.ambientAnimationEnabled = enabled;
        updateAmbientTicker();
    }

    public void setPet(@NonNull PetType type, int newLevel, boolean animate) {
        int clamped = Math.max(PetState.LEVEL_1, Math.min(PetState.LEVEL_5, newLevel));
        boolean changed = (this.petType != type) || (this.level != clamped);
        this.petType = type;
        this.level = clamped;

        if (animate && changed && isAttachedToWindow()) {
            playReactionBounce();
        } else {
            invalidate();
        }
        updateAmbientTicker();
    }

    public void playReactionBounce() {
        if (bounceAnimator != null) {
            bounceAnimator.cancel();
        }
        bounceAnimator = ValueAnimator.ofFloat(1.15f, 1.0f);
        bounceAnimator.setDuration(300L);
        bounceAnimator.setInterpolator(new OvershootInterpolator(2.4f));
        bounceAnimator.addUpdateListener(anim -> {
            bounceScale = (float) anim.getAnimatedValue();
            invalidate();
        });
        bounceAnimator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int defaultPx = Math.round(DEFAULT_HERO_SIZE_DP * getResources().getDisplayMetrics().density);
        setMeasuredDimension(
                resolveSize(defaultPx, widthMeasureSpec),
                resolveSize(defaultPx, heightMeasureSpec)
        );
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!hasUserSetMiniMode) {
            float dp = Math.min(w, h) / getResources().getDisplayMetrics().density;
            miniMode = dp <= 50f;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateAmbientTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(ambientTicker);
        if (bounceAnimator != null) {
            bounceAnimator.cancel();
            bounceAnimator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateAmbientTicker();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        float cx = w * 0.5f;
        float cy = h * (miniMode ? 0.53f : 0.54f);
        float unit = Math.min(w, h) * (miniMode ? 0.43f : 0.34f);
        float time = (ambientAnimationEnabled && !miniMode)
                ? (SystemClock.uptimeMillis() / 1000f)
                : 0.35f;

        // Ambient body motion scaled by anger / excitement level
        float bobY = 0f;
        float shakeX = 0f;
        float tilt = 0f;
        if (ambientAnimationEnabled && !miniMode) {
            switch (level) {
                case 1:
                    bobY = (float) Math.sin(time * 2.0) * unit * 0.045f;
                    break;
                case 2:
                    bobY = (float) Math.sin(time * 3.0) * unit * 0.045f;
                    break;
                case 3:
                    bobY = (float) Math.sin(time * 4.2) * unit * 0.032f;
                    shakeX = (float) Math.sin(time * 14.0) * unit * 0.012f;
                    break;
                case 4:
                    tilt = (float) Math.sin(time * 5.0) * 2.5f;
                    shakeX = (float) Math.sin(time * 18.0) * unit * 0.016f;
                    break;
                case 5:
                default:
                    bobY = (float) Math.abs(Math.sin(time * 7.5)) * -unit * 0.055f;
                    shakeX = (float) Math.sin(time * 36.0) * unit * 0.032f;
                    tilt = (float) Math.sin(time * 24.0) * 4.2f;
                    break;
            }
        }

        // Ground shadow (hero mode)
        if (!miniMode) {
            float sx = unit * 0.78f;
            float sy = unit * 0.13f;
            rect.set(cx - sx, cy + unit * 0.94f - sy, cx + sx, cy + unit * 0.94f + sy);
            canvas.drawOval(rect, shadowPaint);
        }

        canvas.save();
        canvas.translate(cx + shakeX, cy + bobY);
        canvas.rotate(tilt);
        canvas.scale(bounceScale, bounceScale);

        // Fiery glow aura behind Level 5 scolding pets
        if (level == 5 && !miniMode) {
            float pulse = 1.0f + 0.08f * (float) Math.sin(time * 10.0);
            glowPaint.setShader(new RadialGradient(
                    0f, 0f, unit * 1.48f * pulse,
                    new int[]{0x88FF5252, 0x44FF8A65, 0x00FF5252},
                    new float[]{0.2f, 0.65f, 1.0f},
                    Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(0f, 0f, unit * 1.48f * pulse, glowPaint);
            glowPaint.setShader(null);
        }

        switch (petType) {
            case NYX:
                drawNyx(canvas, unit, time);
                break;
            case BUD:
                drawBud(canvas, unit, time);
                break;
            case NEO:
                drawNeo(canvas, unit, time);
                break;
        }

        canvas.restore();
    }

    // =========================================================================
    // NYX — THE VOID CAT SPRITE
    // =========================================================================
    private void drawNyx(@NonNull Canvas canvas, float u, float time) {
        // Tail (swaying behind)
        if (!miniMode) {
            float tailSwing = (float) Math.sin(time * (level >= 4 ? 7f : 2.5f)) * u * 0.14f;
            path.reset();
            path.moveTo(u * 0.66f, u * 0.56f);
            path.cubicTo(u * 1.15f, u * 0.52f, u * 1.24f, u * 0.02f + tailSwing, u * 0.98f, -u * 0.10f + tailSwing);
            strokePaint.setColor(level == 5 ? 0xFF4A1818 : 0xFF232234);
            strokePaint.setStrokeWidth(u * 0.17f);
            canvas.drawPath(path, strokePaint);
        }

        // Body color shifts slightly glowing red-orange when furious at Level 5
        int bodyTop = level == 5 ? 0xFF5D1E1E : (level == 4 ? 0xFF362436 : 0xFF26263A);
        int bodyBot = level == 5 ? 0xFF2B1214 : 0xFF171624;
        fillPaint.setShader(new LinearGradient(0, -u, 0, u, bodyTop, bodyBot, Shader.TileMode.CLAMP));

        // Pointed cat ears
        drawCatEar(canvas, -u * 0.50f, -u * 0.64f, -22f, u, level == 5 ? 0xFFFF7043 : 0xFFB39DDB);
        drawCatEar(canvas, u * 0.50f, -u * 0.64f, 22f, u, level == 5 ? 0xFFFF7043 : 0xFFB39DDB);

        // Squishy cat body
        drawMochiBody(canvas, u * 0.92f, u * 0.78f, u * 0.80f);
        fillPaint.setShader(null);

        // Glowing rim border on flushed Level 5 face
        if (level == 5) {
            strokePaint.setColor(0xCCFF6E40);
            strokePaint.setStrokeWidth(u * (miniMode ? 0.09f : 0.055f));
            canvas.drawPath(path, strokePaint);
        } else if (miniMode) {
            strokePaint.setColor(0x44FFFFFF);
            strokePaint.setStrokeWidth(u * 0.08f);
            canvas.drawPath(path, strokePaint);
        }

        // Level 1: Headphones
        if (level == 1) {
            drawHeadphones(canvas, u, 0xFF4DB6AC, 0xFF80CBC4);
        }

        // Flushed angry cheeks on L4/L5
        drawBlush(canvas, u, level == 5 ? 0xFFFF5252 : 0xFFCE93D8, level == 5 ? 0xCC : 0x66);

        // Cute cat whiskers (hero mode)
        if (!miniMode) {
            strokePaint.setColor(level == 5 ? 0xAAFFAB91 : 0x88CFD8DC);
            strokePaint.setStrokeWidth(u * 0.032f);
            canvas.drawLine(-u * 0.68f, u * 0.08f, -u * 0.98f, u * 0.02f, strokePaint);
            canvas.drawLine(-u * 0.68f, u * 0.20f, -u * 0.98f, u * 0.26f, strokePaint);
            canvas.drawLine(u * 0.68f, u * 0.08f, u * 0.98f, u * 0.02f, strokePaint);
            canvas.drawLine(u * 0.68f, u * 0.20f, u * 0.98f, u * 0.26f, strokePaint);
        }

        // Glowing cat eyes (high contrast against dark void fur!)
        int eyeColor = level == 5 ? 0xFFFFEB3B : (level == 4 ? 0xFFFFAB40 : (level == 1 ? 0xFFA7FFEB : 0xFFFFFFFF));
        drawExpressiveFace(canvas, u, eyeColor, 0xFF1A1016, 0xFFFFFFFF, time, false);

        // Level 3: Sweat drop + tiny clock
        if (level == 3) {
            drawSweatDrop(canvas, u * 0.64f, -u * 0.30f, u * (miniMode ? 0.25f : 0.19f), (time * 0.9f) % 1f);
            if (!miniMode) {
                drawPocketWatch(canvas, u * 0.88f, u * 0.44f, u * 0.27f, time);
            }
        }

        // Level 2: Peeking popcorn bucket
        if (level == 2 && !miniMode) {
            drawPopcornBucket(canvas, u * 0.0f, u * 0.72f + (float) Math.sin(time * 3f) * u * 0.02f, u * 0.46f);
        }

        // Level 4: Crossed arms + warning mark
        if (level == 4 && !miniMode) {
            drawCrossedArms(canvas, u, 0xFF2B1E2E, 0xFF6D4C41);
            drawExclamation(canvas, u * 0.86f, -u * 0.62f, u * 0.24f, 0xFFFF9100);
        }

        // Level 5: Tightly crossed arms + STOP sign + anger vein
        if (level == 5 && !miniMode) {
            drawCrossedArms(canvas, u, 0xFF421515, 0xFFFF6E40);
            drawStopSign(canvas, u * 0.96f, u * 0.18f, u * 0.36f);
            drawAngerMark(canvas, -u * 0.56f, -u * 0.54f, u * 0.19f, time);
        }
    }

    // =========================================================================
    // BUD — THE MOSS GUARDIAN
    // =========================================================================
    private void drawBud(@NonNull Canvas canvas, float u, float time) {
        int bodyTop = level == 5 ? 0xFFFF7043 : (level == 4 ? 0xFFFFB74D : (level == 3 ? 0xFFDCE775 : 0xFF81C784));
        int bodyBot = level == 5 ? 0xFFD32F2F : (level == 4 ? 0xFFEF6C00 : (level == 3 ? 0xFF9CCC65 : 0xFF388E3C));
        fillPaint.setShader(new LinearGradient(0, -u, 0, u, bodyTop, bodyBot, Shader.TileMode.CLAMP));

        // Cute spinning sprout leaf on top!
        drawSproutLeaf(canvas, u, time, level == 5 ? 0xFFFF8A65 : 0xFF4CAF50);

        // Plump guardian body
        drawMochiBody(canvas, u * 0.94f, u * 0.78f, u * 0.82f);
        fillPaint.setShader(null);

        if (level == 5) {
            strokePaint.setColor(0xCCFFEB3B);
            strokePaint.setStrokeWidth(u * (miniMode ? 0.09f : 0.055f));
            canvas.drawPath(path, strokePaint);
        } else {
            strokePaint.setColor(miniMode ? 0x44FFFFFF : 0x22000000);
            strokePaint.setStrokeWidth(u * (miniMode ? 0.08f : 0.045f));
            canvas.drawPath(path, strokePaint);
        }

        // Glossy jelly highlight
        canvas.save();
        canvas.translate(-u * 0.36f, -u * 0.44f);
        canvas.rotate(-25f);
        rect.set(-u * 0.19f, -u * 0.08f, u * 0.19f, u * 0.08f);
        fillPaint.setColor(0x45FFFFFF);
        canvas.drawOval(rect, fillPaint);
        canvas.restore();

        // Puffed cheeks get extra big at Level 4!
        float cheekBoost = level == 4 ? 1.45f : 1.0f;
        drawBlushSized(canvas, u, level >= 4 ? 0xFFFF5252 : 0xFFFF8A9B, level >= 4 ? 0xBB : 0x77, cheekBoost);

        // Expressive woodland face
        drawExpressiveFace(canvas, u, 0xFFFFFFFF, 0xFF1F2A1C, 0xFF1F2A1C, time, true);

        // Level 1: Fresh floating sparkles
        if (level == 1 && !miniMode) {
            drawSparkle(canvas, u * 0.88f, -u * 0.56f, u * 0.14f * (0.75f + 0.25f * (float) Math.sin(time * 3f)));
            drawSparkle(canvas, -u * 0.92f, -u * 0.28f, u * 0.10f * (0.75f + 0.25f * (float) Math.cos(time * 2.5f)));
        }

        // Level 2: Ticking pocket watch
        if (level == 2 && !miniMode) {
            drawPocketWatch(canvas, u * 0.86f, u * 0.36f, u * 0.30f, time * 1.8f);
        }

        // Level 3: Sweating + leaf wristband
        if (level == 3) {
            drawSweatDrop(canvas, u * 0.66f, -u * 0.30f, u * (miniMode ? 0.25f : 0.19f), (time * 0.9f) % 1f);
            if (!miniMode) {
                // Leaf wristband cuff
                rect.set(u * 0.60f, u * 0.28f, u * 1.04f, u * 0.50f);
                fillPaint.setColor(0xFF2E7D32);
                canvas.drawRoundRect(rect, u * 0.1f, u * 0.1f, fillPaint);
                fillPaint.setColor(0xFFA5D6A7);
                canvas.drawCircle(u * 0.82f, u * 0.39f, u * 0.06f, fillPaint);
            }
        }

        // Level 4: Hands on hips
        if (level == 4 && !miniMode) {
            drawHandsOnHips(canvas, u, 0xFFEF6C00);
        }

        // Level 5: Folded arms + "WALK!" signboard + anger puff
        if (level == 5 && !miniMode) {
            drawCrossedArms(canvas, u, 0xFFC62828, 0xFFFFCCBC);
            drawWalkSign(canvas, u * 0.94f, u * 0.12f, u * 0.42f);
            drawAngerMark(canvas, -u * 0.56f, -u * 0.52f, u * 0.18f, time);
        }
    }

    // =========================================================================
    // NEO — THE CYBER-BYTE DROID
    // =========================================================================
    private void drawNeo(@NonNull Canvas canvas, float u, float time) {
        int visorColor;
        int ledColor;
        int shellTint;
        switch (level) {
            case 1:
                visorColor = 0xFF003B46;
                ledColor = 0xFF26F7FF;
                shellTint = 0xFFECEFF1;
                break;
            case 2:
                visorColor = 0xFF0A244D;
                ledColor = 0xFF64B5F6;
                shellTint = 0xFFE3F2FD;
                break;
            case 3:
                visorColor = 0xFF3E2D00;
                ledColor = 0xFFFFEA00;
                shellTint = 0xFFFFF8E1;
                break;
            case 4:
                visorColor = 0xFF421900;
                ledColor = 0xFFFF9100;
                shellTint = 0xFFFFE0B2;
                break;
            case 5:
            default:
                visorColor = 0xFF3B0000;
                ledColor = 0xFFFF3D00;
                shellTint = 0xFFFFCDD2;
                break;
        }

        // Antenna + glowing orb
        float antH = u * 0.30f;
        strokePaint.setColor(0xFF455A64);
        strokePaint.setStrokeWidth(u * 0.08f);
        canvas.drawLine(0f, -u * 0.72f, 0f, -u * 0.72f - antH, strokePaint);
        float orbPulse = (level == 5) ? (0.85f + 0.30f * (float) Math.abs(Math.sin(time * 12f))) : 1f;
        fillPaint.setColor(ledColor);
        canvas.drawCircle(0f, -u * 0.72f - antH, u * 0.13f * orbPulse, fillPaint);

        // Side ear pods
        fillPaint.setColor(0xFF546E7A);
        rect.set(-u * 1.06f, -u * 0.24f, -u * 0.80f, u * 0.24f);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, fillPaint);
        rect.set(u * 0.80f, -u * 0.24f, u * 1.06f, u * 0.24f);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, fillPaint);

        // Arms (waving on L1, hands on hips on L4, crossed on L5)
        if (!miniMode) {
            if (level == 1) {
                float wave = (float) Math.sin(time * 6.0) * 18f;
                canvas.save();
                canvas.translate(u * 0.90f, u * 0.22f);
                canvas.rotate(-35f + wave);
                strokePaint.setColor(0xFF546E7A);
                strokePaint.setStrokeWidth(u * 0.14f);
                canvas.drawLine(0f, 0f, u * 0.34f, -u * 0.26f, strokePaint);
                fillPaint.setColor(ledColor);
                canvas.drawCircle(u * 0.34f, -u * 0.26f, u * 0.09f, fillPaint);
                canvas.restore();
            } else if (level == 4) {
                drawHandsOnHips(canvas, u, 0xFF546E7A);
            }
        }

        // Rounded chunky droid chassis
        rect.set(-u * 0.90f, -u * 0.72f, u * 0.90f, u * 0.76f);
        fillPaint.setColor(shellTint);
        canvas.drawRoundRect(rect, u * 0.42f, u * 0.42f, fillPaint);
        strokePaint.setColor(level == 5 ? 0xFFFF3D00 : 0xFF90A4AE);
        strokePaint.setStrokeWidth(u * (miniMode ? 0.09f : 0.055f));
        canvas.drawRoundRect(rect, u * 0.42f, u * 0.42f, strokePaint);

        // Inner glowing LED visor screen
        rect.set(-u * 0.74f, -u * 0.54f, u * 0.74f, u * 0.46f);
        fillPaint.setColor(visorColor);
        canvas.drawRoundRect(rect, u * 0.26f, u * 0.26f, fillPaint);

        // Subtle visor sheen
        rect.set(-u * 0.66f, -u * 0.48f, u * 0.18f, -u * 0.26f);
        fillPaint.setColor(0x26FFFFFF);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, fillPaint);

        // LED face expressions
        strokePaint.setColor(ledColor);
        fillPaint.setColor(ledColor);
        strokePaint.setStrokeWidth(u * (miniMode ? 0.11f : 0.075f));

        float ex = u * 0.30f;
        float ey = -u * 0.08f;

        if (level == 1) {
            // Cheerful ^ ^ digital eyes + happy smile
            path.reset();
            path.moveTo(-ex - u * 0.12f, ey + u * 0.04f);
            path.lineTo(-ex, ey - u * 0.10f);
            path.lineTo(-ex + u * 0.12f, ey + u * 0.04f);
            canvas.drawPath(path, strokePaint);

            path.reset();
            path.moveTo(ex - u * 0.12f, ey + u * 0.04f);
            path.lineTo(ex, ey - u * 0.10f);
            path.lineTo(ex + u * 0.12f, ey + u * 0.04f);
            canvas.drawPath(path, strokePaint);

            rect.set(-u * 0.22f, u * 0.06f, u * 0.22f, u * 0.30f);
            canvas.drawArc(rect, 15f, 150f, false, strokePaint);
        } else if (level == 2) {
            // Alert scanning pixel eyes + mini bar chart pips
            float scan = miniMode ? 0f : (float) Math.sin(time * 3.0) * u * 0.06f;
            rect.set(-ex - u * 0.12f + scan, ey - u * 0.12f, -ex + u * 0.12f + scan, ey + u * 0.12f);
            canvas.drawRoundRect(rect, u * 0.06f, u * 0.06f, fillPaint);
            rect.set(ex - u * 0.12f + scan, ey - u * 0.12f, ex + u * 0.12f + scan, ey + u * 0.12f);
            canvas.drawRoundRect(rect, u * 0.06f, u * 0.06f, fillPaint);
            // Tiny flat analyzing line
            canvas.drawLine(-u * 0.18f, u * 0.24f, u * 0.18f, u * 0.24f, strokePaint);
            if (!miniMode) {
                drawMiniBarChart(canvas, u * 0.96f, -u * 0.56f, u * 0.26f, ledColor, time);
            }
        } else if (level == 3) {
            // Warning eyes + wavy line + sweating + lightning bolt
            canvas.drawCircle(-ex, ey, u * 0.12f, fillPaint);
            canvas.drawCircle(ex, ey, u * 0.12f, fillPaint);
            strokePaint.setStrokeWidth(u * 0.055f);
            canvas.drawLine(-ex - u * 0.13f, ey - u * 0.20f, -ex + u * 0.12f, ey - u * 0.26f, strokePaint);
            canvas.drawLine(ex - u * 0.12f, ey - u * 0.26f, ex + u * 0.13f, ey - u * 0.20f, strokePaint);
            canvas.drawLine(-u * 0.20f, u * 0.22f, 0f, u * 0.16f, strokePaint);
            canvas.drawLine(0f, u * 0.16f, u * 0.20f, u * 0.22f, strokePaint);
            drawSweatDrop(canvas, u * 0.62f, -u * 0.30f, u * (miniMode ? 0.24f : 0.18f), (time * 0.9f) % 1f);
            if (!miniMode) {
                drawLightningBolt(canvas, -u * 0.92f, -u * 0.66f, u * 0.28f, ledColor);
            }
        } else if (level == 4) {
            // Angry orange visor angled eyes
            rect.set(-ex - u * 0.14f, ey - u * 0.06f, -ex + u * 0.12f, ey + u * 0.12f);
            canvas.drawRoundRect(rect, u * 0.05f, u * 0.05f, fillPaint);
            rect.set(ex - u * 0.12f, ey - u * 0.06f, ex + u * 0.14f, ey + u * 0.12f);
            canvas.drawRoundRect(rect, u * 0.05f, u * 0.05f, fillPaint);
            strokePaint.setStrokeWidth(u * (miniMode ? 0.09f : 0.07f));
            canvas.drawLine(-ex - u * 0.15f, ey - u * 0.26f, -ex + u * 0.12f, ey - u * 0.12f, strokePaint);
            canvas.drawLine(ex - u * 0.12f, ey - u * 0.12f, ex + u * 0.15f, ey - u * 0.26f, strokePaint);
            // Frown bar
            canvas.drawLine(-u * 0.22f, u * 0.26f, u * 0.22f, u * 0.20f, strokePaint);
        } else {
            // Level 5: Fierce glowing red digital brow + flashing "TIME OUT" matrix!
            boolean flashOn = miniMode || ((int) (time * 4.5f) % 2 == 0);
            strokePaint.setStrokeWidth(u * (miniMode ? 0.10f : 0.075f));
            canvas.drawLine(-ex - u * 0.15f, ey - u * 0.28f, -ex + u * 0.10f, ey - u * 0.10f, strokePaint);
            canvas.drawLine(ex - u * 0.10f, ey - u * 0.10f, ex + u * 0.15f, ey - u * 0.28f, strokePaint);

            // Glowing fierce slit eyes
            canvas.drawLine(-ex - u * 0.12f, ey + u * 0.02f, -ex + u * 0.08f, ey + u * 0.02f, strokePaint);
            canvas.drawLine(ex - u * 0.08f, ey + u * 0.02f, ex + u * 0.12f, ey + u * 0.02f, strokePaint);

            if (!miniMode) {
                textPaint.setColor(flashOn ? 0xFFFFEB3B : 0xFFFF5252);
                textPaint.setTextSize(u * 0.23f);
                canvas.drawText("TIME OUT", 0f, u * 0.34f, textPaint);
                drawCrossedArms(canvas, u, 0xFF455A64, 0xFFFF3D00);
            } else {
                canvas.drawLine(-u * 0.22f, u * 0.24f, u * 0.22f, u * 0.24f, strokePaint);
            }
        }

        // Tiny glowing battery bar on chin (hero mode)
        if (!miniMode) {
            int barColor = level <= 2 ? ledColor : (level == 3 ? 0xFFFFEA00 : 0xFFFF3D00);
            rect.set(-u * 0.26f, u * 0.56f, u * 0.26f, u * 0.65f);
            fillPaint.setColor(0x33000000);
            canvas.drawRoundRect(rect, u * 0.05f, u * 0.05f, fillPaint);
            float fillRatio = Math.max(0.15f, (6 - level) / 5f);
            rect.set(-u * 0.24f, u * 0.575f, -u * 0.24f + u * 0.48f * fillRatio, u * 0.635f);
            fillPaint.setColor(barColor);
            canvas.drawRoundRect(rect, u * 0.04f, u * 0.04f, fillPaint);
        }
    }

    // =========================================================================
    // SHARED DRAWING PRIMITIVES & PROPS
    // =========================================================================
    private void drawMochiBody(@NonNull Canvas canvas, float w, float hTop, float hBot) {
        path.reset();
        path.moveTo(0f, -hTop);
        path.cubicTo(w * 0.72f, -hTop, w * 1.05f, -hTop * 0.30f, w, hBot * 0.22f);
        path.cubicTo(w * 0.96f, hBot * 0.92f, w * 0.52f, hBot, 0f, hBot);
        path.cubicTo(-w * 0.52f, hBot, -w * 0.96f, hBot * 0.92f, -w, hBot * 0.22f);
        path.cubicTo(-w * 1.05f, -hTop * 0.30f, -w * 0.72f, -hTop, 0f, -hTop);
        path.close();
        canvas.drawPath(path, fillPaint);
    }

    private void drawCatEar(@NonNull Canvas canvas, float x, float y, float rot, float u, int innerColor) {
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(rot);
        path.reset();
        path.moveTo(-u * 0.24f, u * 0.16f);
        path.quadTo(-u * 0.08f, -u * 0.36f, 0f, -u * 0.40f);
        path.quadTo(u * 0.08f, -u * 0.36f, u * 0.24f, u * 0.16f);
        path.close();
        canvas.drawPath(path, fillPaint);
        if (!miniMode) {
            accentPaint.setColor(innerColor);
            path.reset();
            path.moveTo(-u * 0.12f, u * 0.10f);
            path.quadTo(-u * 0.04f, -u * 0.20f, 0f, -u * 0.23f);
            path.quadTo(u * 0.04f, -u * 0.20f, u * 0.12f, u * 0.10f);
            path.close();
            canvas.drawPath(path, accentPaint);
        }
        canvas.restore();
    }

    private void drawSproutLeaf(@NonNull Canvas canvas, float u, float time, int leafColor) {
        float spin = miniMode ? 0f : (float) Math.sin(time * (level == 1 ? 4.5f : 2.0f)) * 12f;
        strokePaint.setColor(0xFF33691E);
        strokePaint.setStrokeWidth(u * (miniMode ? 0.09f : 0.07f));
        canvas.drawLine(0f, -u * 0.72f, 0f, -u * 1.00f, strokePaint);

        canvas.save();
        canvas.translate(0f, -u * 1.00f);
        canvas.rotate(spin);
        fillPaint.setColor(leafColor);
        // Left leaf
        canvas.save();
        canvas.rotate(-32f);
        rect.set(-u * 0.36f, -u * 0.14f, 0f, u * 0.08f);
        canvas.drawOval(rect, fillPaint);
        canvas.restore();
        // Right leaf
        canvas.save();
        canvas.rotate(32f);
        rect.set(0f, -u * 0.14f, u * 0.36f, u * 0.08f);
        canvas.drawOval(rect, fillPaint);
        canvas.restore();
        canvas.restore();
    }

    private void drawBlush(@NonNull Canvas canvas, float u, int rgbColor, int alpha) {
        drawBlushSized(canvas, u, rgbColor, alpha, 1.0f);
    }

    private void drawBlushSized(@NonNull Canvas canvas, float u, int rgbColor, int alpha, float scale) {
        accentPaint.setColor((alpha << 24) | (rgbColor & 0x00FFFFFF));
        float rx = u * 0.14f * scale;
        float ry = u * 0.085f * scale;
        float y = u * 0.18f;
        rect.set(-u * 0.48f - rx, y - ry, -u * 0.48f + rx, y + ry);
        canvas.drawOval(rect, accentPaint);
        rect.set(u * 0.48f - rx, y - ry, u * 0.48f + rx, y + ry);
        canvas.drawOval(rect, accentPaint);
    }

    private void drawExpressiveFace(
            @NonNull Canvas canvas,
            float u,
            int eyeBgColor,
            int pupilColor,
            int lineColor,
            float time,
            boolean darkOutlineEyes
    ) {
        float ex = u * 0.31f;
        float ey = -u * 0.04f;
        float lineW = u * (miniMode ? 0.11f : 0.072f);

        strokePaint.setColor(lineColor);
        strokePaint.setStrokeWidth(lineW);

        switch (level) {
            case 1:
                // Sleepy happy curved eyes + sweet smile
                rect.set(-ex - u * 0.13f, ey - u * 0.07f, -ex + u * 0.13f, ey + u * 0.11f);
                canvas.drawArc(rect, 200f, 140f, false, strokePaint);
                rect.set(ex - u * 0.13f, ey - u * 0.07f, ex + u * 0.13f, ey + u * 0.11f);
                canvas.drawArc(rect, 200f, 140f, false, strokePaint);
                path.reset();
                path.moveTo(-u * 0.17f, u * 0.22f);
                path.quadTo(0f, u * 0.38f, u * 0.17f, u * 0.22f);
                canvas.drawPath(path, strokePaint);
                break;

            case 2:
                // Wide curious peeking eyes + tiny 'o' mouth
                drawEyeCircle(canvas, -ex, ey, u * 0.155f, u * 0.088f, 0f, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                drawEyeCircle(canvas, ex, ey, u * 0.155f, u * 0.088f, 0f, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                accentPaint.setColor(lineColor);
                canvas.drawCircle(0f, u * 0.24f, u * 0.06f, accentPaint);
                break;

            case 3:
                // Worried darting eyes + raised inner brows + wavy mouth
                float dart = miniMode ? 0f : (float) Math.sin(time * 3.0) * u * 0.03f;
                drawEyeCircle(canvas, -ex, ey, u * 0.15f, u * 0.08f, dart, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                drawEyeCircle(canvas, ex, ey, u * 0.15f, u * 0.08f, dart, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                strokePaint.setColor(lineColor);
                strokePaint.setStrokeWidth(u * (miniMode ? 0.08f : 0.06f));
                canvas.drawLine(-ex - u * 0.13f, ey - u * 0.20f, -ex + u * 0.11f, ey - u * 0.30f, strokePaint);
                canvas.drawLine(ex - u * 0.11f, ey - u * 0.30f, ex + u * 0.13f, ey - u * 0.20f, strokePaint);
                path.reset();
                path.moveTo(-u * 0.20f, u * 0.28f);
                path.quadTo(-u * 0.10f, u * 0.17f, 0f, u * 0.28f);
                path.quadTo(u * 0.10f, u * 0.39f, u * 0.20f, u * 0.28f);
                canvas.drawPath(path, strokePaint);
                break;

            case 4:
                // Stern scowl brows + flat frown
                drawEyeCircle(canvas, -ex, ey + u * 0.02f, u * 0.13f, u * 0.075f, 0f, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                drawEyeCircle(canvas, ex, ey + u * 0.02f, u * 0.13f, u * 0.075f, 0f, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                strokePaint.setColor(lineColor);
                strokePaint.setStrokeWidth(u * (miniMode ? 0.09f : 0.07f));
                canvas.drawLine(-ex - u * 0.15f, ey - u * 0.22f, -ex + u * 0.12f, ey - u * 0.10f, strokePaint);
                canvas.drawLine(ex - u * 0.12f, ey - u * 0.10f, ex + u * 0.15f, ey - u * 0.22f, strokePaint);
                path.reset();
                path.moveTo(-u * 0.18f, u * 0.30f);
                path.quadTo(0f, u * 0.18f, u * 0.18f, u * 0.30f);
                canvas.drawPath(path, strokePaint);
                break;

            case 5:
            default:
                // Stubborn grumpy scold! Fierce V-brows, jittery intense eyes, grumpy scowl mouth
                float jx = miniMode ? 0f : (float) Math.sin(time * 40f) * u * 0.018f;
                drawEyeCircle(canvas, -ex, ey + u * 0.02f, u * 0.145f, u * 0.068f, jx, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                drawEyeCircle(canvas, ex, ey + u * 0.02f, u * 0.145f, u * 0.068f, jx, 0f, eyeBgColor, pupilColor, darkOutlineEyes);
                strokePaint.setColor(lineColor);
                strokePaint.setStrokeWidth(u * (miniMode ? 0.11f : 0.082f));
                canvas.drawLine(-ex - u * 0.17f, ey - u * 0.25f, -ex + u * 0.14f, ey - u * 0.06f, strokePaint);
                canvas.drawLine(ex - u * 0.14f, ey - u * 0.06f, ex + u * 0.17f, ey - u * 0.25f, strokePaint);
                // Grumpy upside-down scowl
                path.reset();
                path.moveTo(-u * 0.22f, u * 0.35f);
                path.quadTo(0f, u * 0.16f, u * 0.22f, u * 0.35f);
                canvas.drawPath(path, strokePaint);
                break;
        }
    }

    private void drawEyeCircle(
            @NonNull Canvas canvas,
            float cx,
            float cy,
            float whiteR,
            float pupilR,
            float dx,
            float dy,
            int eyeColor,
            int pupilColor,
            boolean outline
    ) {
        accentPaint.setColor(eyeColor);
        canvas.drawCircle(cx, cy, whiteR, accentPaint);
        if (outline) {
            strokePaint.setColor(pupilColor);
            strokePaint.setStrokeWidth(whiteR * 0.20f);
            canvas.drawCircle(cx, cy, whiteR, strokePaint);
        }
        accentPaint.setColor(pupilColor);
        canvas.drawCircle(cx + dx, cy + dy, pupilR, accentPaint);
        canvas.drawCircle(cx + dx - pupilR * 0.30f, cy + dy - pupilR * 0.32f, pupilR * 0.35f, whitePaint);
    }

    private void drawHeadphones(@NonNull Canvas canvas, float u, int bandColor, int cupColor) {
        strokePaint.setColor(bandColor);
        strokePaint.setStrokeWidth(u * (miniMode ? 0.12f : 0.09f));
        rect.set(-u * 0.94f, -u * 0.92f, u * 0.94f, u * 0.12f);
        canvas.drawArc(rect, 195f, 150f, false, strokePaint);
        accentPaint.setColor(cupColor);
        rect.set(-u * 1.04f, -u * 0.22f, -u * 0.78f, u * 0.24f);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, accentPaint);
        rect.set(u * 0.78f, -u * 0.22f, u * 1.04f, u * 0.24f);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, accentPaint);
    }

    private void drawCrossedArms(@NonNull Canvas canvas, float u, int fillColor, int trimColor) {
        strokePaint.setColor(trimColor);
        strokePaint.setStrokeWidth(u * 0.045f);
        // Left arm sloping down-right
        canvas.save();
        canvas.translate(-u * 0.12f, u * 0.56f);
        canvas.rotate(14f);
        rect.set(-u * 0.52f, -u * 0.13f, u * 0.42f, u * 0.13f);
        accentPaint.setColor(fillColor);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, accentPaint);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, strokePaint);
        canvas.restore();
        // Right arm sloping down-left
        canvas.save();
        canvas.translate(u * 0.12f, u * 0.56f);
        canvas.rotate(-14f);
        rect.set(-u * 0.42f, -u * 0.13f, u * 0.52f, u * 0.13f);
        accentPaint.setColor(fillColor);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, accentPaint);
        canvas.drawRoundRect(rect, u * 0.12f, u * 0.12f, strokePaint);
        canvas.restore();
    }

    private void drawHandsOnHips(@NonNull Canvas canvas, float u, int color) {
        strokePaint.setColor(color);
        strokePaint.setStrokeWidth(u * 0.13f);
        path.reset();
        path.moveTo(-u * 0.84f, u * 0.22f);
        path.lineTo(-u * 1.12f, u * 0.40f);
        path.lineTo(-u * 0.82f, u * 0.58f);
        canvas.drawPath(path, strokePaint);

        path.reset();
        path.moveTo(u * 0.84f, u * 0.22f);
        path.lineTo(u * 1.12f, u * 0.40f);
        path.lineTo(u * 0.82f, u * 0.58f);
        canvas.drawPath(path, strokePaint);
    }

    private void drawPopcornBucket(@NonNull Canvas canvas, float x, float y, float size) {
        canvas.save();
        canvas.translate(x, y);
        // Fluffy popcorn puffs
        accentPaint.setColor(0xFFFFF8E1);
        canvas.drawCircle(-size * 0.28f, -size * 0.22f, size * 0.20f, accentPaint);
        canvas.drawCircle(0f, -size * 0.30f, size * 0.23f, accentPaint);
        canvas.drawCircle(size * 0.28f, -size * 0.20f, size * 0.20f, accentPaint);
        // Red & white striped bucket
        path.reset();
        path.moveTo(-size * 0.46f, -size * 0.14f);
        path.lineTo(size * 0.46f, -size * 0.14f);
        path.lineTo(size * 0.34f, size * 0.44f);
        path.lineTo(-size * 0.34f, size * 0.44f);
        path.close();
        accentPaint.setColor(0xFFD32F2F);
        canvas.drawPath(path, accentPaint);
        accentPaint.setColor(0xFFFFFFFF);
        rect.set(-size * 0.14f, -size * 0.14f, size * 0.14f, size * 0.44f);
        canvas.drawRect(rect, accentPaint);
        canvas.restore();
    }

    private void drawPocketWatch(@NonNull Canvas canvas, float x, float y, float r, float time) {
        accentPaint.setColor(0xFFFFCA28);
        canvas.drawCircle(x, y, r, accentPaint);
        accentPaint.setColor(0xFFFFFFFF);
        canvas.drawCircle(x, y, r * 0.78f, accentPaint);
        strokePaint.setColor(0xFF4E342E);
        strokePaint.setStrokeWidth(r * 0.14f);
        double ang = time * 4.2;
        canvas.drawLine(x, y, x + (float) Math.sin(ang) * r * 0.55f, y - (float) Math.cos(ang) * r * 0.55f, strokePaint);
        canvas.drawLine(x, y, x + r * 0.34f, y, strokePaint);
    }

    private void drawStopSign(@NonNull Canvas canvas, float x, float y, float r) {
        // Pole
        strokePaint.setColor(0xFF78909C);
        strokePaint.setStrokeWidth(r * 0.18f);
        canvas.drawLine(x, y + r * 0.7f, x, y + r * 1.9f, strokePaint);
        // Red octagon
        path.reset();
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(22.5 + i * 45);
            float px = x + (float) Math.cos(a) * r;
            float py = y + (float) Math.sin(a) * r;
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        path.close();
        accentPaint.setColor(0xFFD50000);
        canvas.drawPath(path, accentPaint);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStrokeWidth(r * 0.12f);
        canvas.drawPath(path, strokePaint);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(r * 0.52f);
        canvas.drawText("STOP", x, y + r * 0.18f, textPaint);
    }

    private void drawWalkSign(@NonNull Canvas canvas, float x, float y, float w) {
        float h = w * 0.62f;
        strokePaint.setColor(0xFF5D4037);
        strokePaint.setStrokeWidth(w * 0.14f);
        canvas.drawLine(x, y + h * 0.45f, x, y + h * 1.55f, strokePaint);

        rect.set(x - w * 0.55f, y - h * 0.5f, x + w * 0.55f, y + h * 0.5f);
        accentPaint.setColor(0xFFFFF8E1);
        canvas.drawRoundRect(rect, w * 0.12f, w * 0.12f, accentPaint);
        strokePaint.setColor(0xFF2E7D32);
        strokePaint.setStrokeWidth(w * 0.08f);
        canvas.drawRoundRect(rect, w * 0.12f, w * 0.12f, strokePaint);
        textPaint.setColor(0xFF1B5E20);
        textPaint.setTextSize(w * 0.28f);
        canvas.drawText("WALK!", x, y + w * 0.10f, textPaint);
    }

    private void drawSweatDrop(@NonNull Canvas canvas, float x, float y, float size, float progress) {
        float dy = progress * size * 1.0f;
        int alpha = (int) (255 * Math.min(1f, 1f - progress * 0.55f));
        accentPaint.setColor((alpha << 24) | 0x4FC3F7);
        path.reset();
        path.moveTo(x, y + dy - size * 0.55f);
        path.cubicTo(x + size * 0.52f, y + dy + size * 0.05f, x + size * 0.42f, y + dy + size * 0.52f, x, y + dy + size * 0.52f);
        path.cubicTo(x - size * 0.42f, y + dy + size * 0.52f, x - size * 0.52f, y + dy + size * 0.05f, x, y + dy - size * 0.55f);
        path.close();
        canvas.drawPath(path, accentPaint);
    }

    private void drawAngerMark(@NonNull Canvas canvas, float x, float y, float r, float time) {
        float p = 0.9f + 0.18f * (float) Math.sin(time * 14f);
        float s = r * p;
        strokePaint.setColor(0xFFFF1744);
        strokePaint.setStrokeWidth(r * 0.24f);
        // Cute anime 4-corner anger vein
        canvas.drawLine(x - s, y - s * 0.2f, x - s * 0.25f, y - s * 0.2f, strokePaint);
        canvas.drawLine(x - s * 0.25f, y - s * 0.2f, x - s * 0.25f, y - s, strokePaint);
        canvas.drawLine(x + s, y + s * 0.2f, x + s * 0.25f, y + s * 0.2f, strokePaint);
        canvas.drawLine(x + s * 0.25f, y + s * 0.2f, x + s * 0.25f, y + s, strokePaint);
    }

    private void drawExclamation(@NonNull Canvas canvas, float x, float y, float size, int color) {
        strokePaint.setColor(color);
        strokePaint.setStrokeWidth(size * 0.30f);
        canvas.drawLine(x, y - size * 0.7f, x, y + size * 0.15f, strokePaint);
        accentPaint.setColor(color);
        canvas.drawCircle(x, y + size * 0.58f, size * 0.17f, accentPaint);
    }

    private void drawLightningBolt(@NonNull Canvas canvas, float x, float y, float s, int color) {
        path.reset();
        path.moveTo(x + s * 0.15f, y - s * 0.5f);
        path.lineTo(x - s * 0.28f, y + s * 0.05f);
        path.lineTo(x + s * 0.02f, y + s * 0.05f);
        path.lineTo(x - s * 0.16f, y + s * 0.58f);
        path.lineTo(x + s * 0.30f, y - s * 0.05f);
        path.lineTo(x, y - s * 0.05f);
        path.close();
        accentPaint.setColor(color);
        canvas.drawPath(path, accentPaint);
    }

    private void drawMiniBarChart(@NonNull Canvas canvas, float x, float y, float s, int color, float time) {
        accentPaint.setColor(color);
        float h1 = s * (0.4f + 0.2f * (float) Math.abs(Math.sin(time * 2.5f)));
        float h2 = s * (0.7f + 0.25f * (float) Math.abs(Math.cos(time * 3.1f)));
        float h3 = s * (0.5f + 0.3f * (float) Math.abs(Math.sin(time * 4.0f)));
        canvas.drawRoundRect(new RectF(x - s * 0.4f, y + s * 0.4f - h1, x - s * 0.18f, y + s * 0.4f), 3f, 3f, accentPaint);
        canvas.drawRoundRect(new RectF(x - s * 0.08f, y + s * 0.4f - h2, x + s * 0.14f, y + s * 0.4f), 3f, 3f, accentPaint);
        canvas.drawRoundRect(new RectF(x + s * 0.24f, y + s * 0.4f - h3, x + s * 0.46f, y + s * 0.4f), 3f, 3f, accentPaint);
    }

    private void drawSparkle(@NonNull Canvas canvas, float x, float y, float r) {
        path.reset();
        path.moveTo(x, y - r);
        path.quadTo(x, y, x + r, y);
        path.quadTo(x, y, x, y + r);
        path.quadTo(x, y, x - r, y);
        path.quadTo(x, y, x, y - r);
        path.close();
        accentPaint.setColor(0xDDFFFFFF);
        canvas.drawPath(path, accentPaint);
    }

    private boolean shouldRunAmbientTicker() {
        return ambientAnimationEnabled
                && !miniMode
                && isAttachedToWindow()
                && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE;
    }

    private void updateAmbientTicker() {
        removeCallbacks(ambientTicker);
        if (shouldRunAmbientTicker()) {
            postDelayed(ambientTicker, AMBIENT_TICK_MS);
        }
    }
}
