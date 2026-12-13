package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass;

import android.animation.TimeInterpolator;
import android.app.Activity;
import android.view.View;
import android.view.animation.Interpolator;

import androidx.annotation.Nullable;
import androidx.core.view.animation.PathInterpolatorCompat;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.convx.music.designsystem.MotionTokens;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * View-system adapter for Convx / Tubio Music's {@link MotionTokens}.
 * Every View focus spring, liquid glass capsule motion, popover, spotlight fade,
 * and screen transition reads directly from {@link MotionTokens} so video and music share
 * one unified physics clock and easing language.
 */
public final class ConvxMotion {
    private static final Interpolator PUSH_INTERPOLATOR = PathInterpolatorCompat.create(
            MotionTokens.PushBezierX1,
            MotionTokens.PushBezierY1,
            MotionTokens.PushBezierX2,
            MotionTokens.PushBezierY2
    );

    private static final TimeInterpolator ARTWORK_INTERPOLATOR =
            fraction -> MotionTokens.INSTANCE.artworkProgress(fraction);

    private ConvxMotion() {
    }

    public static Interpolator pushInterpolator() {
        return PUSH_INTERPOLATOR;
    }

    public static TimeInterpolator artworkInterpolator() {
        return ARTWORK_INTERPOLATOR;
    }

    public static long pushDurationMs() {
        return MotionTokens.PushMillis;
    }

    public static long artworkDurationMs() {
        return MotionTokens.ArtworkMillis;
    }

    public static long fadeInDurationMs() {
        return MotionTokens.SwapEnterMillis;
    }

    public static long fadeOutDurationMs() {
        return MotionTokens.SwapExitMillis;
    }

    public static long pageEnterDurationMs() {
        return MotionTokens.PageEnterMillis;
    }

    public static long pageExitDurationMs() {
        return MotionTokens.PageExitMillis;
    }

    public static void animateFocus(@Nullable View view, boolean focused, float scale) {
        animateFocus(view, focused, scale, 6f);
    }

    /** Spring-driven focus lift matching {@link MotionTokens#select()} + {@link TubioFocus}. */
    public static void animateFocus(@Nullable View view, boolean focused, float scale, float elevationDp) {
        if (view == null) {
            return;
        }
        float target = focused ? scale : 1f;
        springScale(view, target, MotionTokens.SelectStiffness, MotionTokens.SelectDamping);
        view.setTranslationZ(focused ? view.getResources().getDisplayMetrics().density * elevationDp : 0f);
    }

    /** Spring-driven capsule pill focus using {@link MotionTokens#TabMorphStiffness} / {@link MotionTokens#TabMorphDamping}. */
    public static void animateCapsuleTabFocus(@Nullable View view, boolean focused, float scale) {
        if (view == null) {
            return;
        }
        springScale(view, focused ? scale : 1f, MotionTokens.TabMorphStiffness, MotionTokens.TabMorphDamping);
    }

    /** Spring scale + Convx fade for anchored popovers and glass panels entering in place. */
    public static void animatePopIn(@Nullable View view) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        cancelSpring(view, R.id.convx_spring_scale_x);
        cancelSpring(view, R.id.convx_spring_scale_y);
        cancelSpring(view, R.id.convx_spring_translation_x);

        springScale(view, 1f, MotionTokens.AppearStiffness, MotionTokens.AppearDamping);
        view.animate()
                .alpha(1f)
                .setDuration(MotionTokens.SwapEnterMillis)
                .setInterpolator(PUSH_INTERPOLATOR)
                .start();
    }

    /** Spring translation + scale + fade using {@link MotionTokens#appear()} / {@link MotionTokens#PageEnterMillis}. */
    public static void animatePanelEnter(@Nullable View view, float fromOffsetPx) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        cancelSpring(view, R.id.convx_spring_scale_x);
        cancelSpring(view, R.id.convx_spring_scale_y);
        cancelSpring(view, R.id.convx_spring_translation_x);

        view.setAlpha(0f);
        view.setTranslationX(fromOffsetPx);
        view.setScaleX(0.98f);
        view.setScaleY(0.98f);

        springTo(view, R.id.convx_spring_translation_x, DynamicAnimation.TRANSLATION_X,
                0f, MotionTokens.AppearStiffness, MotionTokens.AppearDamping);
        springScale(view, 1f, MotionTokens.AppearStiffness, MotionTokens.AppearDamping);
        view.animate()
                .alpha(1f)
                .setDuration(MotionTokens.PageEnterMillis)
                .setInterpolator(PUSH_INTERPOLATOR)
                .start();
    }

    /** Anchored panel dismissal using Convx exit timing ({@link MotionTokens#SwapExitMillis}) & Push bezier. */
    public static void animatePopOut(@Nullable View view, float targetScale, @Nullable Runnable endAction) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        cancelSpring(view, R.id.convx_spring_scale_x);
        cancelSpring(view, R.id.convx_spring_scale_y);

        android.view.ViewPropertyAnimator animator = view.animate()
                .alpha(0f)
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(MotionTokens.SwapExitMillis)
                .setInterpolator(PUSH_INTERPOLATOR);
        if (endAction != null) {
            animator.withEndAction(endAction);
        }
        animator.start();
    }

    public static void animateFade(@Nullable View view, float targetAlpha) {
        if (view == null) {
            return;
        }
        long durationMs = targetAlpha > view.getAlpha()
                ? MotionTokens.SwapEnterMillis
                : MotionTokens.SwapExitMillis;
        animateFade(view, targetAlpha, durationMs);
    }

    /** Unified fade using Convx swap duration and Push curve. */
    public static void animateFade(@Nullable View view, float targetAlpha, long durationMs) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.animate()
                .alpha(targetAlpha)
                .setDuration(durationMs)
                .setInterpolator(PUSH_INTERPOLATOR)
                .start();
    }

    /** Artwork crossfade/reveal using {@link MotionTokens#ArtworkMillis} & damped {@link MotionTokens#artworkProgress(float)}. */
    public static void animateArtworkReveal(@Nullable View view, float targetAlpha) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.animate()
                .alpha(targetAlpha)
                .setDuration(MotionTokens.ArtworkMillis)
                .setInterpolator(ARTWORK_INTERPOLATOR)
                .start();
    }

    public static void cancelAll(@Nullable View view) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        cancelSpring(view, R.id.convx_spring_scale_x);
        cancelSpring(view, R.id.convx_spring_scale_y);
        cancelSpring(view, R.id.convx_spring_alpha);
        cancelSpring(view, R.id.convx_spring_translation_x);
    }

    @SuppressWarnings("deprecation")
    public static void applyPageEnterTransition(@Nullable Activity activity) {
        if (activity != null) {
            activity.overridePendingTransition(com.convx.music.R.anim.convx_page_enter, com.convx.music.R.anim.convx_page_exit);
        }
    }

    @SuppressWarnings("deprecation")
    public static void applyPageExitTransition(@Nullable Activity activity) {
        if (activity != null) {
            activity.overridePendingTransition(com.convx.music.R.anim.convx_page_pop_enter, com.convx.music.R.anim.convx_page_pop_exit);
        }
    }

    private static void springScale(View view, float targetScale, float stiffness, float dampingRatio) {
        springTo(view, R.id.convx_spring_scale_x, DynamicAnimation.SCALE_X, targetScale, stiffness, dampingRatio);
        springTo(view, R.id.convx_spring_scale_y, DynamicAnimation.SCALE_Y, targetScale, stiffness, dampingRatio);
    }

    private static void springTo(
            View view,
            int tagId,
            DynamicAnimation.ViewProperty property,
            float target,
            float stiffness,
            float dampingRatio
    ) {
        Object existing = view.getTag(tagId);
        SpringAnimation anim;
        if (existing instanceof SpringAnimation) {
            anim = (SpringAnimation) existing;
        } else {
            anim = new SpringAnimation(view, property);
            anim.setSpring(new SpringForce());
            view.setTag(tagId, anim);
        }
        SpringForce force = anim.getSpring();
        if (force == null) {
            force = new SpringForce();
            anim.setSpring(force);
        }
        force.setStiffness(stiffness);
        force.setDampingRatio(dampingRatio);
        force.setFinalPosition(target);
        anim.animateToFinalPosition(target);
    }

    private static void cancelSpring(View view, int tagId) {
        Object existing = view.getTag(tagId);
        if (existing instanceof SpringAnimation) {
            ((SpringAnimation) existing).cancel();
        }
    }
}
