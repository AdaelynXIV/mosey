    /** Brings the rows in one after the other. Nothing moves if animations are off on the phone. */
    private static void enter(ViewGroup list) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        float far = 10 * list.getResources().getDisplayMetrics().density;
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            row.setAlpha(0);
            row.setTranslationY(far);
            row.animate()
                    .alpha(1)
                    .translationY(0)
                    .setStartDelay(Math.min(i, 12) * 14L)
                    .setDuration(180)
                    .setInterpolator(Interpolators.STANDARD_INTERPOLATOR)
                    .start();
        }
    }

