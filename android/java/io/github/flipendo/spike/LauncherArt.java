package io.github.flipendo.spike;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Random;

/**
 * The start screen's art, drawn in code (the logo is the only picture): the night sky behind the screen, with its stars and the
 * floating candles of the Great Hall, lit from below in the colour of the game picked; the games' covers, bound like books in
 * their colour with a gilt frame and the thing each game is named after; the gold of the main buttons; the top bar's icons.
 * Sizes are in dp (`px` is one dp in pixels), so the launcher's Interface size scales them with everything else.
 */
final class LauncherArt {
    private LauncherArt() {
    }

    static final int GOLD = SetupActivity.GOLD, GOLD_LIGHT = 0xFFFBE3A0, GOLD_DEEP = 0xFFBF8E34;
    /** The text on gold. */
    static final int INK_ON_GOLD = 0xFF1C1505;

    /** False when the player turned the system's animations off (Developer options, or Accessibility: Remove animations). */
    static boolean motion(Context c) {
        try {
            return android.provider.Settings.Global.getFloat(c.getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** The light a game casts over the screen: its cover's colour, brighter. */
    static int light(String game) {
        return "hp3".equals(game) ? 0xFF4C45BC : "hp2".equals(game) ? 0xFF1E8C63 : 0xFFA02B3C;
    }

    static int alpha(int color, float a) {
        return (Math.round(Math.max(0f, Math.min(1f, a)) * 255f) << 24) | (color & 0xFFFFFF);
    }

    /** The bar of the unpacking progress: a dim track and a gold fill, both rounded. */
    static Drawable progress(float px) {
        GradientDrawable track = new GradientDrawable();
        track.setColor(0x26FFFFFF);
        track.setCornerRadius(3f * px);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] { GOLD_DEEP, GOLD, GOLD_LIGHT });
        fill.setCornerRadius(3f * px);
        LayerDrawable layers = new LayerDrawable(new Drawable[] { track, new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL) });
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        return layers;
    }

    /**
     * The sky behind the start screen and its cards: night blue, stars that twinkle, a few candles floating high up, and from the
     * lower left the light of the game picked, which fades to the next game's when another is picked. It moves only while it is
     * on screen, at about 30 frames a second, and stands still when the system's animations are off.
     */
    static final class Sky extends View {
        private static final int STARS = 70, CANDLES = 7;
        private static final long FRAME_MS = 33;
        /** One clock for every sky: a launcher started again (a new language, Interface size) keeps its stars where they were. */
        private static final long BORN = SystemClock.uptimeMillis();
        private final float px;
        private final boolean motion;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final Path flame = new Path();
        private final float[] starX = new float[STARS], starY = new float[STARS], starR = new float[STARS], starA = new float[STARS],
                starSpeed = new float[STARS], starPhase = new float[STARS];
        private final float[] candleX = new float[CANDLES], candleY = new float[CANDLES], candleDepth = new float[CANDLES],
                candlePeriod = new float[CANDLES], candlePhase = new float[CANDLES];
        private final Shader wax, halo;
        private Shader night, vignette, lightFrom, lightTo;
        private int colorFrom, colorTo = light("hp1");
        private boolean gameSet;
        private float mix = 1f;
        private ValueAnimator fade;
        private boolean running;
        private final Runnable tick = new Runnable() {
            public void run() {
                invalidate();
            }
        };

        Sky(Context context) {
            super(context);
            px = context.getResources().getDisplayMetrics().density;
            motion = motion(context);
            Random r = new Random(2001);
            for (int i = 0; i < STARS; i++) {
                starX[i] = r.nextFloat();
                starY[i] = (float) Math.pow(r.nextFloat(), 1.7) * 0.9f; // more of them high up
                starR[i] = (0.5f + r.nextFloat() * r.nextFloat() * 1.2f) * px;
                starA[i] = 0.25f + r.nextFloat() * 0.6f;
                starSpeed[i] = 0.5f + r.nextFloat() * 1.5f;
                starPhase[i] = r.nextFloat() * 6.2832f;
            }
            for (int i = 0; i < CANDLES; i++) {
                candleX[i] = (i + 0.2f + r.nextFloat() * 0.6f) / CANDLES;
                candleY[i] = 0.1f + r.nextFloat() * 0.38f;
                candleDepth[i] = 0.6f + r.nextFloat() * 0.55f;
                candlePeriod[i] = 4.5f + r.nextFloat() * 3.5f;
                candlePhase[i] = r.nextFloat() * 6.2832f;
            }
            wax = new LinearGradient(0, 0, 0, 14f * px, 0xF2F3E9D0, 0x00F3E9D0, Shader.TileMode.CLAMP);
            halo = new RadialGradient(0, -3.6f * px, 20f * px, new int[] { 0x73FFC86E, 0x24FFB347, 0x00FFB347 }, new float[] { 0f, 0.35f, 1f },
                    Shader.TileMode.CLAMP);
            flame.moveTo(0, -7.4f * px);
            flame.quadTo(1.9f * px, -3f * px, 0, -0.6f * px);
            flame.quadTo(-1.9f * px, -3f * px, 0, -7.4f * px);
            flame.close();
        }

        /** The game whose light is on the screen (hp1, hp2 or hp3): the first one at once, later ones fade in. */
        void setGame(String game) {
            int color = light(game);
            if (gameSet && color == colorTo) {
                return;
            }
            int w = getWidth(), h = getHeight();
            if (!gameSet) {
                gameSet = true;
                colorTo = color;
                if (w > 0) lightTo = lightShader(colorTo, w, h);
                invalidate();
                return;
            }
            colorFrom = colorTo;
            colorTo = color;
            if (w > 0) {
                lightFrom = lightShader(colorFrom, w, h);
                lightTo = lightShader(colorTo, w, h);
            }
            if (fade != null) fade.cancel();
            mix = 0f;
            fade = ValueAnimator.ofFloat(0f, 1f);
            fade.setDuration(700);
            fade.setInterpolator(LauncherMotion.GLIDE);
            fade.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) {
                    mix = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            fade.start();
        }

        private static Shader lightShader(int color, int w, int h) {
            return new RadialGradient(w * 0.22f, h * 1.05f, Math.max(w, h) * 0.72f,
                    new int[] { alpha(color, 0.62f), alpha(color, 0.22f), alpha(color, 0f) }, new float[] { 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            night = new LinearGradient(0, 0, 0, h, SetupActivity.NIGHT_TOP, SetupActivity.NIGHT_BOTTOM, Shader.TileMode.CLAMP);
            vignette = new RadialGradient(w * 0.5f, h * 0.45f, Math.max(w, h) * 0.75f, new int[] { 0, 0, 0x80000000 }, new float[] { 0f, 0.55f, 1f },
                    Shader.TileMode.CLAMP);
            lightFrom = colorFrom != 0 ? lightShader(colorFrom, w, h) : null;
            lightTo = lightShader(colorTo, w, h);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            running = true;
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            running = false;
            removeCallbacks(tick);
            if (fade != null) fade.end();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            running = visibility == VISIBLE && isAttachedToWindow();
            if (running) {
                invalidate();
            } else {
                removeCallbacks(tick);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            if (night == null) return;
            int w = getWidth(), h = getHeight();
            float t = motion ? (SystemClock.uptimeMillis() - BORN) / 1000f : 0f;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(night);
            paint.setAlpha(255);
            c.drawRect(0, 0, w, h, paint);
            if (mix < 1f && lightFrom != null) {
                paint.setShader(lightFrom);
                paint.setAlpha(Math.round(255 * (1f - mix)));
                c.drawRect(0, 0, w, h, paint);
            }
            paint.setShader(lightTo);
            paint.setAlpha(Math.round(255 * mix));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            for (int i = 0; i < STARS; i++) {
                float a = starA[i] * (0.65f + 0.35f * (float) Math.sin(t * starSpeed[i] + starPhase[i]));
                paint.setColor(alpha(0xF4EEDC, a));
                c.drawCircle(starX[i] * w, starY[i] * h, starR[i], paint);
            }
            for (int i = 0; i < CANDLES; i++) {
                candle(c, i, t, w, h);
            }
            paint.setShader(vignette);
            paint.setAlpha(255);
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            if (running && motion) {
                removeCallbacks(tick);
                postDelayed(tick, FRAME_MS);
            }
        }

        /** One candle: its light, the wax fading out downwards (they float), the flame and its white heart; the far ones smaller and dimmer. */
        private void candle(Canvas c, int i, float t, int w, int h) {
            float d = candleDepth[i];
            float near = (d - 0.6f) / 0.55f;
            float bob = motion ? (float) Math.sin(t * 6.2832f / candlePeriod[i] + candlePhase[i]) * 3f * px : 0f;
            float flicker = motion ? 0.84f + 0.1f * (float) Math.sin(t * 11f + candlePhase[i] * 3f) + 0.06f * (float) Math.sin(t * 17.3f + candlePhase[i] * 5f) : 0.9f;
            int save = c.save();
            c.translate(candleX[i] * w, candleY[i] * h + bob);
            c.scale(d, d);
            paint.setShader(halo);
            paint.setAlpha(Math.round(255 * flicker * (0.55f + 0.45f * near)));
            c.drawCircle(0, -3.6f * px, 20f * px, paint);
            paint.setShader(wax);
            paint.setAlpha(Math.round(255 * (0.55f + 0.45f * near)));
            oval.set(-1.7f * px, 0, 1.7f * px, 14f * px);
            c.drawRoundRect(oval, 0.8f * px, 0.8f * px, paint);
            paint.setShader(null);
            paint.setColor(alpha(0xFFD98A, flicker));
            c.drawPath(flame, paint);
            paint.setColor(alpha(0xFFFFFF, 0.85f * flicker));
            oval.set(-0.6f * px, -3.8f * px, 0.6f * px, -1.0f * px);
            c.drawOval(oval, paint);
            c.restoreToCount(save);
        }
    }

    /** A pale grain like book cloth, laid over the covers. */
    private static Shader grain;

    private static Shader grain() {
        if (grain == null) {
            int n = 96;
            int[] pixels = new int[n * n];
            Random r = new Random(7);
            for (int i = 0; i < pixels.length; i++) {
                int v = r.nextInt(100);
                pixels[i] = v < 12 ? 0x12FFFFFF : v < 26 ? 0x1A000000 : 0;
            }
            grain = new BitmapShader(Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }
        return grain;
    }

    /**
     * A game's cover, bound like a book: its colour from top to bottom with a grain and a lamp to the upper left, the spine on the
     * left, what the game is named after in metal (the Stone, a cut gem, in gold; the Chamber's serpent in silver; a crescent moon
     * over Azkaban in moonlight), a gilt frame of two rules, and darker at the foot for the title. The chosen one is lit from
     * inside with a gold edge; a gamepad's focus is a white edge; a finger on it shades it. sweep() passes a light over it once.
     */
    static final class Cover extends Drawable {
        final String game;
        final float px;
        boolean selected, focused;
        private boolean pressed;
        private float sweep = -1f;
        private ValueAnimator sweeping;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF(), rule = new RectF();
        private final Path clip = new Path(), emblem = new Path();

        Cover(String game, float px) {
            this.game = game;
            this.px = px;
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        private int top() {
            return "hp3".equals(game) ? SetupActivity.AZKABAN : "hp2".equals(game) ? SetupActivity.EMERALD : SetupActivity.CRIMSON;
        }

        private int deep() {
            return "hp3".equals(game) ? SetupActivity.AZKABAN_DEEP : "hp2".equals(game) ? SetupActivity.EMERALD_DEEP : SetupActivity.CRIMSON_DEEP;
        }

        /** The emblem's metal, light and dark. */
        private int[] metal() {
            return "hp3".equals(game) ? new int[] { 0xFFEDEBFF, 0xFF8C88CC } : "hp2".equals(game) ? new int[] { 0xFFEEF4F0, 0xFF8EA99B }
                    : new int[] { GOLD_LIGHT, GOLD_DEEP };
        }

        /** A light passes over the cover once, `delayMs` from now (when it is picked). */
        void sweep(long delayMs) {
            if (sweeping != null) sweeping.cancel();
            sweeping = ValueAnimator.ofFloat(0f, 1f);
            sweeping.setDuration(950);
            sweeping.setStartDelay(delayMs);
            sweeping.setInterpolator(new DecelerateInterpolator(1.2f));
            sweeping.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) {
                    sweep = (Float) a.getAnimatedValue();
                    invalidateSelf();
                }
            });
            sweeping.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator a) {
                    sweep = -1f;
                    invalidateSelf();
                }
            });
            sweeping.start();
        }

        @Override
        public void draw(Canvas c) {
            box.set(getBounds());
            float w = box.width(), h = box.height(), r = 10f * px, spine = 6f * px;
            if (w <= 0 || h <= 0) return;
            clip.reset();
            clip.addRoundRect(box, r, r, Path.Direction.CW);
            int save = c.save();
            c.clipPath(clip);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, box.top, 0, box.bottom, top(), deep(), Shader.TileMode.CLAMP));
            c.drawRect(box, paint);
            paint.setShader(grain());
            c.drawRect(box, paint);
            paint.setShader(new RadialGradient(box.left + w * 0.3f, box.top + h * 0.1f, Math.max(w, h) * 0.8f, 0x30FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRect(box, paint);
            paint.setShader(null);
            // the spine
            paint.setColor(0x47000000);
            c.drawRect(box.left, box.top, box.left + spine, box.bottom, paint);
            paint.setColor(0x24FFFFFF);
            c.drawRect(box.left + spine, box.top, box.left + spine + px, box.bottom, paint);
            drawEmblem(c, box.left + spine + (w - spine) * 0.5f, box.top + h * 0.3f, Math.min((w - spine) * 0.3f, h * 0.17f));
            // darker at the foot, for the title
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, box.top + h * 0.42f, 0, box.bottom, 0x00000000, 0xB3000000, Shader.TileMode.CLAMP));
            c.drawRect(box, paint);
            paint.setShader(null);
            // the gilt frame: two rules, a small diamond at each corner of the outer one
            float l = box.left + spine + 5f * px, tp = box.top + 7f * px, rt = box.right - 7f * px, bt = box.bottom - 7f * px;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(px);
            paint.setColor(alpha(GOLD, 0.5f));
            rule.set(l, tp, rt, bt);
            c.drawRect(rule, paint);
            paint.setColor(alpha(GOLD, 0.22f));
            rule.inset(3f * px, 3f * px);
            c.drawRect(rule, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(alpha(GOLD, 0.8f));
            diamond(c, l, tp);
            diamond(c, rt, tp);
            diamond(c, l, bt);
            diamond(c, rt, bt);
            // chosen: lit from inside
            if (selected) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.6f * px);
                for (int k = 0; k < 6; k++) {
                    paint.setColor(alpha(GOLD, 0.26f * (1f - k / 6f)));
                    float in = (k * 1.6f + 0.8f) * px;
                    c.drawRoundRect(box.left + in, box.top + in, box.right - in, box.bottom - in, r, r, paint);
                }
            }
            if (sweep >= 0f) {
                float band = w * 0.3f;
                float reach = w * 0.5f * 0.951f + h * 0.5f * 0.309f + band; // half the cover's width across a band tilted by 18 degrees
                float bx = box.centerX() - reach + 2f * reach * sweep;
                int s2 = c.save();
                c.rotate(18f, box.centerX(), box.centerY());
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                paint.setShader(new LinearGradient(bx - band, 0, bx + band, 0, new int[] { 0x00FFFFFF, 0x38FFF4D6, 0x00FFFFFF }, null, Shader.TileMode.CLAMP));
                c.drawRect(bx - band, box.top - h, bx + band, box.bottom + h, paint);
                paint.setShader(null);
                c.restoreToCount(s2);
            }
            if (pressed) {
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(null);
                paint.setColor(0x2E000000);
                c.drawRect(box, paint);
            }
            c.restoreToCount(save);
            // the edge
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth((selected || focused ? 2f : 1f) * px);
            paint.setColor(focused ? 0xFFFFFFFF : selected ? GOLD : 0x33E8C15A);
            float in = paint.getStrokeWidth() / 2f;
            c.drawRoundRect(box.left + in, box.top + in, box.right - in, box.bottom - in, r, r, paint);
        }

        private void diamond(Canvas c, float x, float y) {
            float d = 2.6f * px;
            emblem.reset();
            emblem.moveTo(x, y - d);
            emblem.lineTo(x + d, y);
            emblem.lineTo(x, y + d);
            emblem.lineTo(x - d, y);
            emblem.close();
            c.drawPath(emblem, paint);
        }

        /** The thing the game is named after, centred on (cx, cy), `s` across: a soft glow of its metal under it, then the metal. */
        private void drawEmblem(Canvas c, float cx, float cy, float s) {
            emblem.reset();
            float stroke;
            float headX = 0, headY = 0;
            if ("hp1".equals(game)) {
                // a cut gem: the table, the girdle, the point, and the facets between them
                stroke = 1.6f;
                cy -= s * 0.3f;
                float tx = s * 0.5f, ty = cy - s * 0.35f, gx = s * 0.85f, mx = s * 0.25f, by = cy + s * 0.95f;
                emblem.moveTo(cx - tx, ty);
                emblem.lineTo(cx + tx, ty);
                emblem.lineTo(cx + gx, cy);
                emblem.lineTo(cx, by);
                emblem.lineTo(cx - gx, cy);
                emblem.close();
                line(cx - gx, cy, cx + gx, cy);
                line(cx - tx, ty, cx - mx, cy);
                line(cx - mx, cy, cx, by);
                line(cx + tx, ty, cx + mx, cy);
                line(cx + mx, cy, cx, by);
                line(cx, ty, cx - mx, cy);
                line(cx, ty, cx + mx, cy);
            } else if ("hp2".equals(game)) {
                // the serpent, head up
                stroke = 3f;
                cy -= s * 0.2f;
                float x0 = cx, y0 = cy - s * 0.75f;
                emblem.moveTo(x0, y0);
                emblem.cubicTo(x0 + s, y0 + s * 0.2f, x0 - s, y0 + s * 0.6f, x0, y0 + s * 0.9f);
                emblem.cubicTo(x0 + s * 0.9f, y0 + s * 1.2f, x0 - s * 0.6f, y0 + s * 1.55f, x0 + s * 0.15f, y0 + s * 1.9f);
                headX = x0;
                headY = y0;
            } else {
                // a crescent: the outer circle's arc where the inner circle, set off to the right, does not cover it
                stroke = 3f;
                float outer = s * 0.85f, inner = outer * 0.8f, off = outer * 0.5f, my = cy;
                float ix = (outer * outer - inner * inner + off * off) / (2f * off);
                float iy = (float) Math.sqrt(Math.max(0f, outer * outer - ix * ix));
                float a1 = (float) Math.toDegrees(Math.atan2(iy, ix)), a2 = (float) Math.toDegrees(Math.atan2(iy, ix - off));
                rule.set(cx - outer, my - outer, cx + outer, my + outer);
                emblem.arcTo(rule, a1, 360f - 2f * a1, true);
                rule.set(cx + off - inner, my - inner, cx + off + inner, my + inner);
                emblem.arcTo(rule, a2, 360f - 2f * a2, true);
            }
            int[] m = metal();
            paint.setStyle(Paint.Style.STROKE);
            paint.setShader(null);
            paint.setColor(alpha(m[0], 0.16f));
            paint.setStrokeWidth(stroke * 3.4f * px);
            c.drawPath(emblem, paint);
            paint.setColor(0xD9FFFFFF);
            paint.setShader(new LinearGradient(0, cy - s, 0, cy + s, m[0], m[1], Shader.TileMode.CLAMP));
            paint.setStrokeWidth(stroke * px);
            c.drawPath(emblem, paint);
            paint.setShader(null);
            if (headY != 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(alpha(m[0], 0.16f));
                c.drawCircle(headX, headY, 8f * px, paint);
                paint.setColor(alpha(m[0], 0.9f));
                c.drawCircle(headX, headY, 4.2f * px, paint);
            }
        }

        private void line(float x0, float y0, float x1, float y1) {
            emblem.moveTo(x0, y0);
            emblem.lineTo(x1, y1);
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            boolean p = false;
            for (int s : state) {
                if (s == android.R.attr.state_pressed) p = true;
            }
            if (p == pressed) return false;
            pressed = p;
            invalidateSelf();
            return true;
        }

        @Override
        public void getOutline(Outline outline) {
            outline.setRoundRect(getBounds(), 10f * px);
            outline.setAlpha(1f);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Gold for the main buttons (Play, the main action of a card) and the chosen half of a switch: lighter at the top with a sheen,
     * darker below; a white ring while a gamepad has the focus, a shade while it is pressed. sweep() passes a light over it once.
     */
    static final class Gold extends Drawable {
        private final float px, radius;
        private boolean focused, pressed;
        private float sweep = -1f;
        private ValueAnimator sweeping;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final Path clip = new Path();

        Gold(float px, float radiusDp) {
            this.px = px;
            this.radius = radiusDp * px;
        }

        void sweep(long delayMs) {
            if (sweeping != null) sweeping.cancel();
            sweeping = ValueAnimator.ofFloat(0f, 1f);
            sweeping.setDuration(1100);
            sweeping.setStartDelay(delayMs);
            sweeping.setInterpolator(new DecelerateInterpolator(1.1f));
            sweeping.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) {
                    sweep = (Float) a.getAnimatedValue();
                    invalidateSelf();
                }
            });
            sweeping.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator a) {
                    sweep = -1f;
                    invalidateSelf();
                }
            });
            sweeping.start();
        }

        @Override
        public void draw(Canvas c) {
            box.set(getBounds());
            float w = box.width(), h = box.height();
            if (w <= 0 || h <= 0) return;
            float r = Math.min(radius, h / 2f);
            clip.reset();
            clip.addRoundRect(box, r, r, Path.Direction.CW);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, box.top, 0, box.bottom, new int[] { GOLD_LIGHT, GOLD, GOLD_DEEP }, new float[] { 0f, 0.45f, 1f },
                    Shader.TileMode.CLAMP));
            c.drawPath(clip, paint);
            int save = c.save();
            c.clipPath(clip);
            paint.setShader(new LinearGradient(0, box.top, 0, box.top + h * 0.55f, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRect(box.left, box.top, box.right, box.top + h * 0.55f, paint);
            if (sweep >= 0f) {
                float band = Math.max(h, w * 0.12f);
                float bx = box.left - band * 2f + (w + band * 4f) * sweep;
                int tilted = c.save();
                c.rotate(20f, box.centerX(), box.centerY());
                paint.setShader(new LinearGradient(bx - band, 0, bx + band, 0, new int[] { 0x00FFFFFF, 0x80FFFBEA, 0x00FFFFFF }, null, Shader.TileMode.CLAMP));
                c.drawRect(bx - band, box.top - w, bx + band, box.bottom + w, paint);
                c.restoreToCount(tilted);
            }
            paint.setShader(null);
            if (pressed) {
                paint.setColor(0x26000000);
                c.drawPath(clip, paint);
            }
            c.restoreToCount(save);
            paint.setStyle(Paint.Style.STROKE);
            if (focused) {
                paint.setStrokeWidth(2f * px);
                paint.setColor(0xFFFFFFFF);
                c.drawRoundRect(box.left + px, box.top + px, box.right - px, box.bottom - px, r, r, paint);
            } else {
                paint.setStrokeWidth(px);
                paint.setColor(0x4DFFF6DA);
                c.drawRoundRect(box.left + px * 0.5f, box.top + px * 0.5f, box.right - px * 0.5f, box.bottom - px * 0.5f, r, r, paint);
            }
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            boolean f = false, p = false;
            for (int s : state) {
                if (s == android.R.attr.state_focused) f = true;
                if (s == android.R.attr.state_pressed) p = true;
            }
            if (f == focused && p == pressed) return false;
            focused = f;
            pressed = p;
            invalidateSelf();
            return true;
        }

        @Override
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            outline.setRoundRect(b, Math.min(radius, b.height() / 2f));
            outline.setAlpha(1f);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** The small line icons of the start screen, drawn on a 24-unit square in the colour given. spin() turns one round its middle. */
    static final class Glyph extends Drawable {
        static final int PLANE = 0, FOLDER = 1, GLOBE = 2, UPDATE = 3, SPARK = 4;
        private final int kind, size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF oval = new RectF();
        private float turn; // degrees
        private ValueAnimator spinning;

        Glyph(int kind, int color, int sizePx) {
            this.kind = kind;
            this.size = sizePx;
            paint.setColor(color);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        /** Turns the icon round `turns` times, easing in and out (the update arrows when an update is found); 0: round and round at an
         *  even pace until stop() (while the updates are looked for). */
        void spin(int turns) {
            stop();
            spinning = ValueAnimator.ofFloat(0f, 360f * Math.max(turns, 1));
            if (turns <= 0) {
                spinning.setDuration(1100);
                spinning.setRepeatCount(ValueAnimator.INFINITE);
                spinning.setInterpolator(new android.view.animation.LinearInterpolator());
            } else {
                spinning.setDuration(700L + 500L * turns);
                spinning.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            }
            spinning.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator a) {
                    turn = (Float) a.getAnimatedValue() % 360f;
                    invalidateSelf();
                }
            });
            spinning.start();
        }

        void stop() {
            if (spinning != null) spinning.cancel();
            spinning = null;
            turn = 0f;
            invalidateSelf();
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float k = Math.min(b.width(), b.height()) / 24f;
            int save = c.save();
            c.translate(b.left + (b.width() - 24f * k) / 2f, b.top + (b.height() - 24f * k) / 2f);
            c.scale(k, k);
            if (turn != 0f) c.rotate(turn, 12f, 12f);
            path.reset();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.9f);
            switch (kind) {
                case PLANE: // a paper plane with its fold
                    path.moveTo(2.5f, 11.2f);
                    path.lineTo(21f, 3.8f);
                    path.lineTo(17.8f, 20f);
                    path.lineTo(11.4f, 15.2f);
                    path.close();
                    path.moveTo(11.4f, 15.2f);
                    path.lineTo(20.2f, 5f);
                    path.moveTo(11.4f, 15.2f);
                    path.lineTo(10.6f, 19.6f);
                    path.lineTo(13.6f, 16.8f);
                    break;
                case FOLDER:
                    path.moveTo(3f, 6.5f);
                    path.lineTo(9.5f, 6.5f);
                    path.lineTo(11.5f, 8.7f);
                    path.lineTo(21f, 8.7f);
                    path.lineTo(21f, 18.5f);
                    path.lineTo(3f, 18.5f);
                    path.close();
                    break;
                case GLOBE:
                    path.addCircle(12f, 12f, 8.6f, Path.Direction.CW);
                    oval.set(8.2f, 3.4f, 15.8f, 20.6f);
                    path.addOval(oval, Path.Direction.CW);
                    path.moveTo(3.4f, 12f);
                    path.lineTo(20.6f, 12f);
                    break;
                case UPDATE: { // a circle of arrow, open at the upper right
                    oval.set(4.5f, 4.5f, 19.5f, 19.5f);
                    path.addArc(oval, 30f, 280f);
                    double end = Math.toRadians(310);
                    float ex = 12f + 7.5f * (float) Math.cos(end), ey = 12f + 7.5f * (float) Math.sin(end);
                    float dx = -(float) Math.sin(end), dy = (float) Math.cos(end); // the way the arc goes at its end
                    float nx = -dy, ny = dx;                                         // across it
                    float tx = ex + dx * 1.2f, ty = ey + dy * 1.2f;                  // the arrow's tip, a chevron behind it
                    path.moveTo(tx - dx * 3.2f + nx * 3f, ty - dy * 3.2f + ny * 3f);
                    path.lineTo(tx, ty);
                    path.lineTo(tx - dx * 3.2f - nx * 3f, ty - dy * 3.2f - ny * 3f);
                    break;
                }
                default: // SPARK: a four-pointed star
                    paint.setStyle(Paint.Style.FILL);
                    path.moveTo(12f, 2.5f);
                    path.quadTo(13f, 11f, 21.5f, 12f);
                    path.quadTo(13f, 13f, 12f, 21.5f);
                    path.quadTo(11f, 13f, 2.5f, 12f);
                    path.quadTo(11f, 11f, 12f, 2.5f);
                    path.close();
                    break;
            }
            c.drawPath(path, paint);
            c.restoreToCount(save);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
