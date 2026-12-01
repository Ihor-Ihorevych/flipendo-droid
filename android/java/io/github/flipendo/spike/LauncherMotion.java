package io.github.flipendo.spike;

import android.animation.LayoutTransition;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * How the launcher moves (LauncherArt draws it). The start screen comes in part by part; one screen hands over to the next over the
 * same night sky (Stage) instead of jumping; the gold of a switch glides to the half picked (Switch); what shows or hides in a panel
 * fades in place while the rest slides over to make room (smooth). All of it runs at the system's animation speed and stands still
 * when the player turned the animations off (LauncherArt.motion).
 */
final class LauncherMotion {
    private LauncherMotion() {
    }

    /** Fast off the mark, a long soft landing: things arriving on the screen. */
    static final TimeInterpolator SETTLE = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    /** Easing in and out: things going from one place to another. */
    static final TimeInterpolator GLIDE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    /** Speeding up as it goes: things leaving. */
    static final TimeInterpolator LEAVE = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    private static float px(View v) {
        return v.getResources().getDisplayMetrics().density;
    }

    /** `v` comes in from (dx, dy) dp away, faded out, `delay` ms from now: the parts of the start screen, one after the other. */
    static void enter(View v, float dxDp, float dyDp, long delay) {
        if (!LauncherArt.motion(v.getContext())) return;
        float px = px(v);
        v.setAlpha(0f);
        v.setTranslationX(dxDp * px);
        v.setTranslationY(dyDp * px);
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder(v, PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                PropertyValuesHolder.ofFloat(View.TRANSLATION_X, dxDp * px, 0f), PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, dyDp * px, 0f));
        a.setDuration(600);
        a.setStartDelay(delay);
        a.setInterpolator(SETTLE);
        a.start();
    }

    /** The children of `row` come in one after the other from `dx` dp to the right, each to the opacity it has now (the saved games). */
    static void cascade(ViewGroup row, float dxDp, long stepMs) {
        if (!LauncherArt.motion(row.getContext())) return;
        float px = px(row);
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            float alpha = v.getAlpha();
            v.setAlpha(0f);
            v.setTranslationX(dxDp * px);
            ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder(v, PropertyValuesHolder.ofFloat(View.ALPHA, 0f, alpha),
                    PropertyValuesHolder.ofFloat(View.TRANSLATION_X, dxDp * px, 0f));
            a.setDuration(460);
            a.setStartDelay(60 + i * stepMs);
            a.setInterpolator(SETTLE);
            a.start();
        }
    }

    /** `v` (a saved game just picked) grows into its place with a small overshoot. */
    static void pop(View v) {
        if (!LauncherArt.motion(v.getContext())) return;
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder(v, PropertyValuesHolder.ofFloat(View.SCALE_X, 0.92f, 1f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.92f, 1f));
        a.setDuration(380);
        a.setInterpolator(new OvershootInterpolator(2.2f));
        a.start();
    }

    /**
     * What shows or hides in `group` fades in place, rising a little as it comes, while the rest slides over to make room (and the
     * panels around it grow or shrink with it) instead of jumping. `fadeIn` false: what appears is left to the caller (the covers come
     * back to their own lit or dimmed look, styleCover).
     */
    static void smooth(ViewGroup group, boolean fadeIn) {
        if (!LauncherArt.motion(group.getContext())) return;
        float px = px(group);
        LayoutTransition t = new LayoutTransition();
        t.setAnimator(LayoutTransition.APPEARING, fadeIn ? ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f), PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 8f * px, 0f)) : null);
        // from where it is (a dimmed cover leaves from its dim); LayoutTransition gives the view its opacity back once it is gone
        t.setAnimator(LayoutTransition.DISAPPEARING, ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.ALPHA, 0f)));
        t.setDuration(260);
        t.setDuration(LayoutTransition.DISAPPEARING, 150);
        t.setStartDelay(LayoutTransition.APPEARING, 90);
        t.setStartDelay(LayoutTransition.DISAPPEARING, 0);
        t.setStartDelay(LayoutTransition.CHANGE_APPEARING, 0);
        t.setStartDelay(LayoutTransition.CHANGE_DISAPPEARING, 0);
        t.setInterpolator(LayoutTransition.APPEARING, SETTLE);
        t.setInterpolator(LayoutTransition.DISAPPEARING, LEAVE);
        t.setInterpolator(LayoutTransition.CHANGE_APPEARING, GLIDE);
        t.setInterpolator(LayoutTransition.CHANGE_DISAPPEARING, GLIDE);
        group.setLayoutTransition(t);
    }

    static void smooth(ViewGroup group) {
        smooth(group, true);
    }

    /** Touches that no button on the screen took stop at it, not on the screen still fading out under it. */
    private static final View.OnTouchListener KEEP = new View.OnTouchListener() {
        public boolean onTouch(View v, MotionEvent e) {
            return true;
        }
    };

    /**
     * The launcher's window: the night sky (one for every screen, so it never jumps or starts over), and over it the screen shown
     * (the start screen, a card). A new screen rises in while the old one sinks back and fades, then is taken away; only the screen
     * on top takes touches and a gamepad's focus.
     */
    static final class Stage extends FrameLayout {
        final LauncherArt.Sky sky;
        private View current;

        Stage(Context context) {
            super(context);
            sky = new LauncherArt.Sky(context);
            addView(sky, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        // The safe area in pixels: a system bar (the navigation bar sits on the right in landscape, three-button navigation) or a camera
        // cutout. Phones on Android 15+ draw an app under the bars, so the sky bleeds under them while every screen keeps clear.
        private int insL, insT, insR, insB;

        @Override
        public android.view.WindowInsets onApplyWindowInsets(android.view.WindowInsets in) {
            int l = in.getSystemWindowInsetLeft(), t = in.getSystemWindowInsetTop(), r = in.getSystemWindowInsetRight(), b = in.getSystemWindowInsetBottom();
            android.view.DisplayCutout cutout = in.getDisplayCutout();
            if (cutout != null) {
                l = Math.max(l, cutout.getSafeInsetLeft());
                t = Math.max(t, cutout.getSafeInsetTop());
                r = Math.max(r, cutout.getSafeInsetRight());
                b = Math.max(b, cutout.getSafeInsetBottom());
            }
            if (l != insL || t != insT || r != insR || b != insB) {
                insL = l;
                insT = t;
                insR = r;
                insB = b;
                for (int i = 0; i < getChildCount(); i++) keepClear(getChildAt(i));
            }
            return super.onApplyWindowInsets(in);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            requestApplyInsets();
        }

        /** The screens (not the sky) stay out from under the bars: the insets as margins. */
        private void keepClear(View screen) {
            if (screen == sky) return;
            LayoutParams lp = (LayoutParams) screen.getLayoutParams();
            if (lp.leftMargin == insL && lp.topMargin == insT && lp.rightMargin == insR && lp.bottomMargin == insB) return;
            lp.setMargins(insL, insT, insR, insB);
            screen.setLayoutParams(lp);
        }

        /**
         * Puts `screen` up (it fills the stage). Animated, a card comes up from a little below and small, the start screen settles
         * from a little large (as if the card had stood in front of it). Not animated, the old screen goes at once (the same page
         * built again with what changed).
         */
        void show(View screen, boolean card, boolean animate) {
            if (screen == current) return;
            final View old = current;
            current = screen;
            boolean motion = animate && LauncherArt.motion(getContext());
            float px = px(this);
            if (screen.getParent() == this) {
                screen.animate().cancel(); // it was still going away: it comes back from where it got to
                screen.bringToFront();
            } else {
                if (screen.getParent() instanceof ViewGroup) ((ViewGroup) screen.getParent()).removeView(screen);
                rest(screen);
                if (motion) {
                    screen.setAlpha(0f);
                    float s = card ? 0.94f : 1.04f;
                    screen.setScaleX(s);
                    screen.setScaleY(s);
                    screen.setTranslationY(card ? 20f * px : 0f);
                }
                LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
                lp.setMargins(insL, insT, insR, insB);
                addView(screen, lp);
            }
            screen.setOnTouchListener(KEEP);
            if (screen instanceof ViewGroup) ((ViewGroup) screen).setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);
            if (motion) {
                screen.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setStartDelay(60).setDuration(card ? 420 : 340)
                        .setInterpolator(SETTLE).start();
            } else {
                screen.animate().cancel();
                rest(screen);
            }
            if (card || lastFocus.containsKey(screen)) giveFocus(screen);
            if (old == null) return;
            if (old instanceof ViewGroup) ((ViewGroup) old).setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            View focus = old.findFocus();
            if (focus != null) {
                lastFocus.put(old, new java.lang.ref.WeakReference<View>(focus)); // back on this screen, the pad is where it was
                focus.clearFocus();
            }
            if (motion) {
                old.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).translationY(0f).setStartDelay(0).setDuration(180).setInterpolator(LEAVE)
                        .withEndAction(new Runnable() {
                            public void run() {
                                if (old != current) {
                                    removeView(old);
                                    rest(old);
                                }
                            }
                        }).start();
            } else {
                old.animate().cancel();
                removeView(old);
                rest(old);
            }
        }

        private final java.util.WeakHashMap<View, java.lang.ref.WeakReference<View>> lastFocus = new java.util.WeakHashMap<>();

        /** A gamepad needs a focus on the screen that came up: where it was when the screen went (the control that opened the card),
         *  else the first control a pad can reach. Only when a pad is in use (a touch has no focus). */
        private void giveFocus(final View screen) {
            post(new Runnable() {
                public void run() {
                    if (screen != current || screen.findFocus() != null || isInTouchMode()) return;
                    java.lang.ref.WeakReference<View> r = lastFocus.get(screen);
                    View f = r != null ? r.get() : null;
                    if (f != null && f.isAttachedToWindow() && f.getVisibility() == VISIBLE && f.requestFocus()) return;
                    screen.requestFocus(FOCUS_DOWN);
                }
            });
        }

        private static void rest(View v) {
            v.setAlpha(1f);
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationX(0f);
            v.setTranslationY(0f);
        }
    }

    /**
     * A switch of two or three halves (the platform, the renderer), the halves its children: the chosen half's gold (LauncherArt.Gold)
     * is drawn under their text and glides to the half picked, its leading edge a little ahead of the other, so it stretches on the
     * way; the text of a half turns dark as the gold comes over it.
     */
    static final class Switch extends LinearLayout {
        private final LauncherArt.Gold gold;
        private final int onColor, offColor;
        private final RectF from = new RectF(), shown = new RectF(), target = new RectF();
        private int chosen = -1;
        private float progress = 1f; // of the glide from `from` to the chosen half
        private boolean forward, drawn;
        private ValueAnimator glide;

        Switch(Context context, float px, float radiusDp, int onColor, int offColor) {
            super(context);
            setOrientation(HORIZONTAL);
            gold = new LauncherArt.Gold(px, radiusDp);
            gold.setCallback(this);
            this.onColor = onColor;
            this.offColor = offColor;
        }

        @Override
        protected boolean verifyDrawable(Drawable who) {
            return who == gold || super.verifyDrawable(who);
        }

        /** Picks half `index`: the gold glides there when the switch is on screen, else it is there at once. */
        void choose(int index) {
            if (index == chosen) return;
            boolean glides = chosen >= 0 && drawn && isAttachedToWindow() && getWindowVisibility() == VISIBLE && LauncherArt.motion(getContext());
            chosen = index;
            if (glide != null) glide.cancel();
            if (!glides) {
                progress = 1f;
                tint();
                invalidate();
                return;
            }
            from.set(shown);
            half(index, target);
            forward = target.centerX() >= from.centerX();
            progress = 0f;
            glide = ValueAnimator.ofFloat(0f, 1f);
            glide.setDuration(360);
            glide.setInterpolator(new LinearInterpolator()); // each edge has its own easing (place)
            glide.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) {
                    progress = (Float) a.getAnimatedValue();
                    tint();
                    invalidate();
                }
            });
            glide.start();
        }

        private void half(int index, RectF out) {
            View v = index >= 0 && index < getChildCount() ? getChildAt(index) : null;
            if (v == null) {
                out.setEmpty();
            } else {
                out.set(v.getLeft(), v.getTop(), v.getRight(), v.getBottom());
            }
        }

        /** Where the gold is now: the chosen half, or on its way there (the leading edge ahead, the trailing one behind). */
        private void place(RectF out) {
            half(chosen, target);
            if (progress >= 1f) {
                out.set(target);
                return;
            }
            float lead = GLIDE.getInterpolation(Math.min(1f, progress * 1.35f));
            float trail = GLIDE.getInterpolation(Math.max(0f, (progress - 0.2f) / 0.8f));
            float body = GLIDE.getInterpolation(progress);
            float l = forward ? trail : lead, r = forward ? lead : trail;
            out.set(from.left + (target.left - from.left) * l, from.top + (target.top - from.top) * body,
                    from.right + (target.right - from.right) * r, from.bottom + (target.bottom - from.bottom) * body);
        }

        /** Each half's text: dark where the gold covers it, light where it does not, in between while the gold passes. */
        private void tint() {
            place(shown);
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (!(v instanceof TextView)) continue;
                float cover;
                if (v.getWidth() > 0) {
                    cover = Math.max(0f, Math.min(shown.right, v.getRight()) - Math.max(shown.left, v.getLeft())) / v.getWidth();
                } else {
                    cover = i == chosen ? 1f : 0f; // not laid out yet
                }
                ((TextView) v).setTextColor(blend(offColor, onColor, Math.min(1f, cover)));
            }
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (progress >= 1f) tint(); // the halves have their sizes now
        }

        @Override
        protected void dispatchDraw(Canvas c) {
            if (chosen >= 0 && chosen < getChildCount()) {
                place(shown);
                drawn = true;
                gold.setBounds(Math.round(shown.left), Math.round(shown.top), Math.round(shown.right), Math.round(shown.bottom));
                gold.draw(c);
            }
            super.dispatchDraw(c);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (glide != null) glide.end();
            super.onDetachedFromWindow();
        }

        private static int blend(int a, int b, float t) {
            int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
            int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
            return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8)
                    | Math.round(ab + (bb - ab) * t);
        }
    }
}
