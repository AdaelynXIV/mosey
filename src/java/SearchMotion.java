package org.chromium.chrome.browser.search_app;

import android.animation.ValueAnimator;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.view.animation.AnimationSet;
import android.view.animation.LayoutAnimationController;
import android.view.animation.TranslateAnimation;

import org.chromium.ui.interpolators.Interpolators;

/** Rows that come in one after the other. Nothing moves if animations are off on the phone. */
public class SearchMotion {
    /** For a list that hasn't been laid out yet. */
    public static void enter(ViewGroup list) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        AnimationSet row = new AnimationSet(true);
        row.addAnimation(new AlphaAnimation(0, 1));
        row.addAnimation(
                new TranslateAnimation(
                        0, 0, 16 * list.getResources().getDisplayMetrics().density, 0));
        row.setDuration(220);
        row.setInterpolator(Interpolators.STANDARD_INTERPOLATOR);
        list.setLayoutAnimation(new LayoutAnimationController(row, 0.08f));
    }
}
