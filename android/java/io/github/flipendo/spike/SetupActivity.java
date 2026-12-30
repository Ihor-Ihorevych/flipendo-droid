package io.github.flipendo.spike;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Launcher activity. The games live in the app's own folder (AppPaths: no permission needed; "All files access" is asked only for
 * a game folder at the storage root). When this APK carries the game ("self pack", assets/gamedata/),
 * it unpacks it into the game folder with a progress bar before starting the game. A plain APK has no bundled data and
 * goes straight on. Files that already exist are never overwritten (saves, ini files, the user's own copy).
 */
public class SetupActivity extends Activity {
    private static final String BUNDLE = "gamedata";
    private static final String HP2_BUNDLE = "hp2data"; // Harry Potter 2 in a self pack (build-apk.sh --hp2)
    private static final String HP3_BUNDLE = "hp3data"; // Harry Potter 3 in a self pack (build-apk.sh --hp3)
    private static final String MARKER = ".selfpack-installed";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status;
    private ProgressBar bar;
    private android.view.View startScreen; // the splash with the progress: what the problem cards go back to
    private boolean started;
    private boolean gameReady;  // the game data is there: start the game once the splash has been up long enough
    private long splashUntil;   // uptime until which the splash stays (held while the channel link is open)
    static final String CHANNEL_URL = "https://t.me/flipendodroid";

    /** The launcher's size: every size here is in dp / sp, so the screen's density scaled by this makes the whole launcher larger
     *  (text, buttons, boxes) at once. Steps of the "Interface size" control; the default is 100%. */
    static final String PREF_UI = "launcherScale";
    static final float[] UI_STEPS = { 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f };
    static final float UI_DEFAULT = 1.0f;

    /** A launcher text in the chosen language (Tr: English is the key; the in-game overlay uses the same table). */
    static String tr(String en) {
        return Tr.tr(en);
    }

    private static float savedUiScale(android.content.Context c) {
        return c.getSharedPreferences("setup", MODE_PRIVATE).getFloat(PREF_UI, UI_DEFAULT);
    }

    @Override
    protected void attachBaseContext(android.content.Context base) {
        android.content.res.Configuration config = new android.content.res.Configuration(base.getResources().getConfiguration());
        config.densityDpi = Math.round(config.densityDpi * savedUiScale(base));
        Tr.init(base);
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    /** "Interface size": a step smaller, the size, a step larger. The launcher starts again at the new size. */
    private LinearLayout uiSizeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final float current = savedUiScale(this);
        int at = 0;
        for (int i = 0; i < UI_STEPS.length; i++) if (Math.abs(UI_STEPS[i] - current) < Math.abs(UI_STEPS[at] - current)) at = i;
        final int index = at;
        TextView smaller = uiStepButton("A\u2212", index > 0 ? UI_STEPS[index - 1] : -1f);
        TextView larger = uiStepButton("A+", index < UI_STEPS.length - 1 ? UI_STEPS[index + 1] : -1f);
        TextView value = new TextView(this);
        value.setTextColor(INK_MUTED);
        value.setTextSize(13);
        value.setGravity(Gravity.CENTER);
        value.setText(Math.round(UI_STEPS[index] * 100) + "%");
        value.setContentDescription(tr("Interface size ") + Math.round(UI_STEPS[index] * 100) + "%");
        row.addView(smaller, new LinearLayout.LayoutParams(dp(40), dp(34)));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vp.leftMargin = dp(8);
        vp.rightMargin = dp(8);
        row.addView(value, vp);
        row.addView(larger, new LinearLayout.LayoutParams(dp(40), dp(34)));
        return row;
    }

    private TextView uiStepButton(String label, final float scale) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(scale > 0 ? GOLD : 0x55FFFFFF);
        b.setBackground(roundedFocus(0x59070918, 17, 0x3DE8C15A));
        if (scale > 0) {
            pressable(b);
            b.setFocusable(true);
            b.setOnClickListener(new android.view.View.OnClickListener() {
                public void onClick(android.view.View v) {
                    getSharedPreferences("setup", MODE_PRIVATE).edit().putFloat(PREF_UI, scale).commit();
                    recreate();
                }
            });
        }
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        assetContext = getApplicationContext();
        // the in-game "Play the other game" button names the game here (this process keeps its own copy of the preferences)
        String requested = getIntent().getStringExtra("game");
        if ("hp1".equals(requested) || "hp2".equals(requested) || "hp3".equals(requested)) {
            getSharedPreferences("setup", MODE_PRIVATE).edit().putString(PREF_GAME, requested).commit();
        }
        splashUntil = android.os.SystemClock.uptimeMillis() + 2500;

        // The start screen: the name and the links along the top, the games as covers on the left (the one to play lit),
        // the saved games and the renderer on the right, and Play pinned under them, so it never scrolls away. On a screen
        // too narrow for two columns the covers go above the rest. Everything in dp/sp (Interface size scales it all).
        // Behind it all the night sky (LauncherArt.Sky), lit in the colour of the game picked: the stage every screen stands on
        // (LauncherMotion.Stage), so going to a card and back hands one screen over to the other over the same sky.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float widthDp = Math.max(dm.widthPixels, dm.heightPixels) / dm.density; // the activity is landscape
        boolean wide = widthDp >= 560;
        stage = new LauncherMotion.Stage(this);
        sky = stage.sky;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(12), dp(24), dp(14));
        LinearLayout top = topBar();
        root.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout covers = shelfColumn(wide);
        LinearLayout details = detailsHolder();
        LinearLayout footer = footer();
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = dp(12);
        android.view.View detailsSide; // what comes in from the right (wide: the details with Play under them)
        if (wide) {
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.HORIZONTAL);
            body.addView(covers, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
            LinearLayout right = new LinearLayout(this);
            detailsSide = right;
            right.setOrientation(LinearLayout.VERTICAL);
            android.widget.ScrollView scroll = new android.widget.ScrollView(this);
            scroll.addView(details);
            right.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            right.addView(footer, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            rl.leftMargin = dp(24);
            body.addView(right, rl);
            root.addView(body, bodyLp);
        } else {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(covers, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dl.topMargin = dp(8);
            col.addView(details, dl);
            detailsSide = details;
            android.widget.ScrollView scroll = new android.widget.ScrollView(this);
            scroll.setVerticalFadingEdgeEnabled(true);
            scroll.addView(col);
            root.addView(scroll, bodyLp);
            root.addView(footer, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        // The start screen comes in part by part: the top bar drops in, the switch above the covers, the covers rise one after the
        // other (styleCover), the details come in from the right and Play last. Still when the system's animations are off.
        boolean motion = LauncherArt.motion(this);
        coversEntering = motion;
        applyPlatform();
        coversEntering = false;
        startScreen = root;
        stage.show(root, false, false);
        setContentView(stage);
        if (motion) {
            LauncherMotion.enter(top, 0, -14, 0);
            LauncherMotion.enter(platformSwitch, 0, -10, 70);
            LauncherMotion.enter(detailsSide, wide ? 28 : 0, wide ? 0 : 24, 200);
            if (!wide) LauncherMotion.enter(footer, 0, 16, 300);
        }
        checkUpdatesQuietly();
    }

    private LauncherMotion.Stage stage; // the launcher's window: the night sky and the screen shown over it
    private LauncherArt.Sky sky;        // the stage's sky
    private boolean coversEntering;     // the start screen is coming in: styleCover lets the covers rise one after the other

    /** A screen of its own (a card: the folder settings, a problem) to put on the stage, over the night sky lit for the game picked. */
    private android.widget.FrameLayout skyScreen() {
        sky.setGame(isPs2() ? "hp2" : isPs1() ? ps1Game() : chosenGame());
        return new android.widget.FrameLayout(this);
    }

    /** The panels over the sky (the details on the right, each game's folder card): dark ink with a gilt hairline. */
    private android.graphics.drawable.GradientDrawable panel() {
        return rounded(0x8C070918, 18, 0x38E8C15A);
    }

    /** A track for a switch of two or three halves (the platform, the renderer): the chosen half is gold on it. */
    private android.graphics.drawable.GradientDrawable track() {
        return rounded(0x73070918, 15, 0x33E8C15A);
    }

    /** Pressing shrinks a button a little, letting go brings it back. */
    private void pressable(android.view.View v) {
        android.animation.StateListAnimator states = new android.animation.StateListAnimator();
        states.addState(new int[] { android.R.attr.state_pressed }, pressTo(0.96f));
        states.addState(new int[0], pressTo(1f));
        v.setStateListAnimator(states);
    }

    private static android.animation.Animator pressTo(float scale) {
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofPropertyValuesHolder((Object) null,
                android.animation.PropertyValuesHolder.ofFloat("scaleX", scale), android.animation.PropertyValuesHolder.ofFloat("scaleY", scale));
        a.setDuration(90);
        return a;
    }

    // The start screen's palette: a night sky over the castle, parchment for the text, the candle gold of the in-game settings,
    // and each game's cover in its own colour (the Philosopher's Stone red, the Chamber's serpent green)
    static final int NIGHT_TOP = 0xFF1A1F45, NIGHT_BOTTOM = 0xFF0B0E26, PARCHMENT = 0xFFF1E6CC, INK_MUTED = 0xFFA9A7C6,
            CRIMSON = 0xFF7E1B2A, CRIMSON_DEEP = 0xFF2C0A12, EMERALD = 0xFF145A42, EMERALD_DEEP = 0xFF07231B,
            AZKABAN = 0xFF2B2766, AZKABAN_DEEP = 0xFF0C0B22;
    private static final android.graphics.Typeface SERIF_BOLD = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD);

    /** The logo and the version on the left; the channel, the game folders, the language, the updates and the interface size on the right. */
    private LinearLayout topBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        // the logo (android/res/drawable-nodpi/launcher_logo.png, from images/branding/flipendo-logo-dark.png); the name in type without it
        int logoId = getResources().getIdentifier("launcher_logo", "drawable", getPackageName());
        if (logoId != 0) {
            android.widget.ImageView logo = new android.widget.ImageView(this);
            logo.setImageResource(logoId);
            if (logo.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
                // drawn at a third of its size or less: mipmaps keep the edges clean
                ((android.graphics.drawable.BitmapDrawable) logo.getDrawable()).getBitmap().setHasMipMap(true);
            }
            logo.setAdjustViewBounds(true);
            logo.setScaleType(android.widget.ImageView.ScaleType.FIT_START);
            logo.setContentDescription("Flipendo");
            bar.addView(logo, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));
        } else {
            TextView title = new TextView(this);
            title.setTextColor(PARCHMENT);
            title.setTextSize(24);
            title.setIncludeFontPadding(false);
            title.setTypeface(SERIF_BOLD);
            title.setText("Flipendo");
            bar.addView(title);
        }
        // the version beside it in gold: one tap on it is an easter egg (the link of the game picked below)
        TextView versionChip = new TextView(this);
        versionChip.setText("v" + LogReport.version(this));
        versionChip.setTextColor(GOLD);
        versionChip.setTextSize(12);
        versionChip.setSingleLine(true);
        versionChip.setPadding(dp(10), dp(3), dp(10), dp(3));
        versionChip.setBackground(roundedFocus(0x22E8C15A, 12, 0x66E8C15A));
        versionChip.setFocusable(false); // tappable, but not a stop for a gamepad: its A plays the sound and opens a link
        versionChip.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                versionTap();
            }
        });
        LinearLayout.LayoutParams vcl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vcl.leftMargin = dp(10);
        bar.addView(versionChip, vcl);
        // the links, at the right end; they scroll sideways when the screen is too narrow for them (a large Interface size)
        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        android.widget.HorizontalScrollView linkScroll = new android.widget.HorizontalScrollView(this);
        linkScroll.setHorizontalScrollBarEnabled(false);
        linkScroll.setHorizontalFadingEdgeEnabled(true);
        linkScroll.setFillViewport(true);
        linkScroll.addView(links);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sl.leftMargin = dp(12);
        bar.addView(linkScroll, sl);
        TextView telegram = chip("", 0xFF8CC8FF, LauncherArt.Glyph.PLANE, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                splashUntil = Long.MAX_VALUE; // hold the splash while the channel is open; onResume lets it go
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL_URL)));
            }
        });
        telegram.setContentDescription("Telegram");
        links.addView(telegram);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fl.leftMargin = dp(8);
        links.addView(chip(tr("Game folders"), GOLD, LauncherArt.Glyph.FOLDER, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                showFolderSettings();
            }
        }), fl);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ll.leftMargin = dp(8);
        // the language by its name, the globe saying what it is
        TextView language = chip(Tr.NAMES[Tr.index()], PARCHMENT, LauncherArt.Glyph.GLOBE, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                showDlg(new android.app.AlertDialog.Builder(SetupActivity.this)
                        .setTitle(tr("Language"))
                        .setItems(Tr.orderedNames(), new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int which) {
                                Tr.save(SetupActivity.this, Tr.ORDER[which]); // the game's overlay reads the same file
                                Tr.init(SetupActivity.this);
                                recreate();
                            }
                        }).create());
            }
        });
        language.setContentDescription(tr("Language") + ": " + Tr.NAMES[Tr.index()]);
        links.addView(language, ll);
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        LinearLayout.LayoutParams upl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        upl.leftMargin = dp(8);
        updateChip = chip(tr("Updates"), PARCHMENT, LauncherArt.Glyph.UPDATE, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                onUpdateChip();
            }
        });
        links.addView(updateChip, upl);
        ul.leftMargin = dp(14);
        links.addView(uiSizeRow(), ul);
        return bar;
    }

    // Updates from GitHub Releases (Updater, UpdateRules): the chip in the top bar says when a newer release is out and opens
    // the update; with nothing new it opens the check and the switch for the automatic check.
    static final String PREF_UPDATE_AUTO = "updateAuto"; // on by default
    static final String PREF_UPDATE_LAST = "updateLastCheck";
    static final String PREF_UPDATE_SKIP = "updateSkipped";
    private static final long UPDATE_INTERVAL_MS = 12L * 3600 * 1000;
    private TextView updateChip;
    private UpdateRules.Candidate availableUpdate;
    private volatile boolean updateCancelled;

    private void refreshUpdateChip() {
        if (updateChip == null) return;
        boolean any = availableUpdate != null;
        updateChip.setText(any ? tr("Update") + " " + availableUpdate.version() : tr("Updates"));
        updateChip.setTextColor(any ? GOLD : PARCHMENT);
        chipIcon(updateChip, LauncherArt.Glyph.UPDATE, any ? GOLD : PARCHMENT);
    }

    /** Once the start screen is up: looks for a newer release without a word, when the player allows it and the last look was a while ago. */
    private void checkUpdatesQuietly() {
        android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
        if (!p.getBoolean(PREF_UPDATE_AUTO, true) || !UpdateRules.due(System.currentTimeMillis(), p.getLong(PREF_UPDATE_LAST, 0), UPDATE_INTERVAL_MS)) {
            return;
        }
        checkUpdates(false);
    }

    private void checkUpdates(final boolean manual) {
        if (manual) {
            android.widget.Toast.makeText(this, tr("Looking for updates..."), android.widget.Toast.LENGTH_SHORT).show();
            spinUpdateIcon(0); // until the answer comes (finishUpdateCheck)
        }
        new Thread(new Runnable() {
            public void run() {
                UpdateRules.Candidate found = null;
                String problem = null;
                try {
                    found = Updater.check(SetupActivity.this);
                } catch (java.io.IOException e) {
                    problem = e.getMessage() != null ? e.getMessage() : e.toString();
                }
                final UpdateRules.Candidate result = found;
                final String error = problem;
                ui.post(new Runnable() {
                    public void run() {
                        finishUpdateCheck(result, error, manual);
                    }
                });
            }
        }, "update-check").start();
    }

    private void finishUpdateCheck(UpdateRules.Candidate found, String error, boolean manual) {
        spinUpdateIcon(-1);
        android.util.Log.i("flipendo", "update check (" + (manual ? "asked" : "automatic") + "): installed " + LogReport.version(this)
                + ", " + (error != null ? "failed: " + error : found != null ? "release " + found.tag + " is out" : "nothing newer"));
        if (isFinishing()) return;
        android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
        if (error == null) {
            p.edit().putLong(PREF_UPDATE_LAST, System.currentTimeMillis()).apply();
        }
        availableUpdate = found != null && (manual || !found.version().equals(p.getString(PREF_UPDATE_SKIP, ""))) ? found : null;
        refreshUpdateChip();
        if (availableUpdate != null) spinUpdateIcon(2); // the chip turned gold: its arrows go round twice
        if (error != null) {
            if (manual) {
                android.widget.Toast.makeText(this, tr("Could not look for updates: ") + error, android.widget.Toast.LENGTH_LONG).show();
            }
        } else if (found == null) {
            if (manual) {
                android.widget.Toast.makeText(this, tr("You have the latest version."), android.widget.Toast.LENGTH_SHORT).show();
            }
        } else if (manual) {
            showUpdateDialog(found);
        } else if (availableUpdate != null) {
            android.widget.Toast.makeText(this, tr("Update") + " " + found.version() + " " + tr("is available."), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void onUpdateChip() {
        if (availableUpdate != null) {
            showUpdateDialog(availableUpdate);
            return;
        }
        final android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
        boolean auto = p.getBoolean(PREF_UPDATE_AUTO, true);
        String[] items = { tr("Check now"), tr("Check automatically") + ": " + (auto ? tr("on") : tr("off")) };
        showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("Updates") + " (v" + LogReport.version(this) + ")")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            checkUpdates(true);
                        } else {
                            p.edit().putBoolean(PREF_UPDATE_AUTO, !p.getBoolean(PREF_UPDATE_AUTO, true)).apply();
                        }
                    }
                }).create());
    }

    private void showUpdateDialog(final UpdateRules.Candidate c) {
        String size = c.size > 0 ? " (" + Math.max(1, (c.size + 524288) / 1048576) + " MB)" : "";
        String message = tr("Installed: ") + LogReport.version(this) + "\n" + tr("Available: ") + c.version() + size + "\n"
                + tr("Your games and saves stay.") + "\n\n" + UpdateRules.excerpt(c.notes, 900);
        showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("Update") + " " + c.version())
                .setMessage(message)
                .setPositiveButton(tr("Update"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        startUpdate(c);
                    }
                })
                .setNeutralButton(tr("Skip this version"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        getSharedPreferences("setup", MODE_PRIVATE).edit().putString(PREF_UPDATE_SKIP, c.version()).apply();
                        availableUpdate = null;
                        refreshUpdateChip();
                    }
                })
                .setNegativeButton(tr("Later"), null)
                .create());
    }

    /** Downloads the release's APK (a dialog shows how far it is) and hands it to the system installer. */
    private void startUpdate(final UpdateRules.Candidate c) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            // the system asks the app's permission to install apps once: it is given on its own page, then Update is pressed again
            android.widget.Toast.makeText(this, tr("Allow Flipendo to install updates, then press Update again."), android.widget.Toast.LENGTH_LONG).show();
            splashUntil = Long.MAX_VALUE;
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        updateCancelled = false;
        final TextView text = new TextView(this);
        text.setPadding(dp(24), dp(16), dp(24), dp(8));
        text.setText(tr("Downloading") + "...");
        final android.app.AlertDialog dialog = showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("Update") + " " + c.version())
                .setView(text)
                .setCancelable(false)
                .setNegativeButton(tr("Cancel"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        updateCancelled = true;
                    }
                }).create());
        new Thread(new Runnable() {
            public void run() {
                String problem = null;
                java.io.File apk = null;
                try {
                    apk = Updater.download(SetupActivity.this, c, new Updater.Progress() {
                        private long shown;
                        public boolean update(final long done, final long total) {
                            long now = android.os.SystemClock.uptimeMillis();
                            if (now - shown > 250) {
                                shown = now;
                                ui.post(new Runnable() {
                                    public void run() {
                                        text.setText(tr("Downloading") + " " + (done / 1048576) + (total > 0 ? " / " + (total / 1048576) : "") + " MB");
                                    }
                                });
                            }
                            return updateCancelled;
                        }
                    });
                    if (apk != null) {
                        ui.post(new Runnable() {
                            public void run() {
                                text.setText(tr("Installing") + "...");
                            }
                        });
                        Updater.install(SetupActivity.this, apk);
                    }
                } catch (java.io.IOException | RuntimeException e) {
                    problem = e.getMessage() != null ? e.getMessage() : e.toString();
                }
                final String error = problem;
                ui.post(new Runnable() {
                    public void run() {
                        dialog.dismiss();
                        if (error != null) {
                            android.widget.Toast.makeText(SetupActivity.this, tr("The update failed: ") + error, android.widget.Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }, "update-download").start();
    }

    private boolean eggPending;

    /** One tap on the version: a toast with a line of the game picked on the start screen, and two seconds later its easter egg link. */
    private void versionTap() {
        if (eggPending) return;
        eggPending = true;
        final boolean hp2 = isHp2();
        final String url = isHp3() ? FlipendoActivity.Overlay.EGG_HP3_URL : hp2 ? FlipendoActivity.Overlay.EGG_HP2_URL : FlipendoActivity.Overlay.EGG_HP1_URL;
        VersionSound.play(this);
        if (!isHp3()) android.widget.Toast.makeText(this, hp2 ? "КАКОГО ДЬЯВОЛА ТЫ ЗДЕСЬ ШУМИШЬ" : "Я должен был наложить здесь кирпичей, профессор Макгоннагал", android.widget.Toast.LENGTH_SHORT).show();
        ui.postDelayed(new Runnable() {
            public void run() {
                eggPending = false;
                splashUntil = Long.MAX_VALUE; // hold the splash while the link is open; onResume lets it go
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (RuntimeException ignored) {
                }
            }
        }, 2000);
    }

    /** A link of the top bar: its icon (LauncherArt.Glyph) and its text in the same colour, on ink with a gilt hairline. No text: the icon alone. */
    private TextView chip(String text, int color, int glyph, android.view.View.OnClickListener click) {
        TextView c = new TextView(this);
        c.setText(text);
        c.setTextColor(color);
        c.setTextSize(13);
        c.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        c.setSingleLine(true);
        c.setGravity(Gravity.CENTER);
        boolean bare = text.isEmpty();
        c.setPadding(dp(bare ? 9 : 11), dp(8), dp(bare ? 9 : 14), dp(8));
        c.setBackground(roundedFocus(0x59070918, 18, 0x3DE8C15A));
        chipIcon(c, glyph, color);
        c.setFocusable(true);
        c.setOnClickListener(click);
        pressable(c);
        return c;
    }

    /** The arrows of the Updates chip go round: on and on while updates are looked for (0), `turns` times when one is found, -1 stops them. */
    private void spinUpdateIcon(int turns) {
        android.graphics.drawable.Drawable d = updateChip != null ? updateChip.getCompoundDrawablesRelative()[0] : null;
        if (!(d instanceof LauncherArt.Glyph)) return;
        if (turns < 0 || !LauncherArt.motion(this)) {
            ((LauncherArt.Glyph) d).stop();
        } else {
            ((LauncherArt.Glyph) d).spin(turns);
        }
    }

    private void chipIcon(TextView c, int glyph, int color) {
        android.graphics.drawable.Drawable old = c.getCompoundDrawablesRelative()[0];
        if (old instanceof LauncherArt.Glyph) ((LauncherArt.Glyph) old).stop(); // a spinning icon is replaced: its turning ends with it
        LauncherArt.Glyph g = new LauncherArt.Glyph(glyph, color, dp(16));
        g.setBounds(0, 0, dp(16), dp(16));
        c.setCompoundDrawablesRelative(g, null, null, null);
        c.setCompoundDrawablePadding(c.getText().length() > 0 ? dp(6) : 0);
    }

    /** The games side by side, as covers: a tap picks the one to play. */
    private LinearLayout coverShelf(boolean wide) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        hp1Pill = cover("hp1");
        hp2Pill = cover("hp2");
        hp3Pill = cover("hp3");
        LinearLayout.LayoutParams a = wide ? new LinearLayout.LayoutParams(dp(142), LinearLayout.LayoutParams.MATCH_PARENT)
                : new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        row.addView(hp1Pill, a);
        LinearLayout.LayoutParams b = wide ? new LinearLayout.LayoutParams(dp(142), LinearLayout.LayoutParams.MATCH_PARENT)
                : new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        b.leftMargin = dp(12);
        row.addView(hp2Pill, b);
        LinearLayout.LayoutParams c3 = wide ? new LinearLayout.LayoutParams(dp(142), LinearLayout.LayoutParams.MATCH_PARENT)
                : new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        c3.leftMargin = dp(12);
        if (hp3Present()) row.addView(hp3Pill, c3);
        LauncherMotion.smooth(row, false); // a cover the tab hides leaves and the others slide over; one coming back grows in (showCover)
        return row;
    }

    /** The text for a game: HP1's, HP2's or HP3's. */
    private static String pick(String game, String hp1, String hp2, String hp3) {
        return "hp3".equals(game) ? hp3 : "hp2".equals(game) ? hp2 : hp1;
    }

    private android.view.View cover(final String game) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setBackground(new LauncherArt.Cover(game, dp(1)));
        f.setOutlineSpotShadowColor(GOLD); // the chosen cover is raised (styleCover): its shadow is a gold glow
        f.setOutlineAmbientShadowColor(GOLD);
        // the year, the series and the title sit inside the cover's gilt frame
        TextView year = new TextView(this);
        year.setTextColor(0xD9E8C15A);
        year.setTextSize(11);
        year.setLetterSpacing(0.12f);
        year.setTypeface(android.graphics.Typeface.SERIF);
        year.setText(pick(game, "2001", "2002", "2004"));
        android.widget.FrameLayout.LayoutParams yl = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        yl.setMargins(dp(19), dp(15), 0, 0);
        f.addView(year, yl);
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setGravity(Gravity.BOTTOM);
        text.setPadding(dp(19), dp(12), dp(14), dp(17));
        TextView series = new TextView(this);
        series.setTextColor(0xCCF1E6CC);
        series.setTextSize(10);
        series.setSingleLine(true);
        series.setEllipsize(android.text.TextUtils.TruncateAt.END);
        series.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.ITALIC));
        series.setText(tr("Harry Potter and the"));
        text.addView(series);
        TextView name = new TextView(this);
        name.setTextColor(PARCHMENT);
        name.setTextSize(14);
        name.setShadowLayer(dp(6), 0, dp(1), 0xCC000000);
        name.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        name.setTypeface(SERIF_BOLD);
        name.setLineSpacing(0f, 0.95f);
        name.setText(pick(game, tr("Philosopher's Stone"), tr("Chamber of Secrets"), tr("Prisoner of Azkaban")));
        text.addView(name);
        f.addView(text, new android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        f.setFocusable(true);
        f.setContentDescription(pick(game, tr("Harry Potter and the Philosopher's Stone"), tr("Harry Potter and the Chamber of Secrets"),
                tr("Harry Potter and the Prisoner of Azkaban")));
        f.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { chooseGame(game); }
        });
        f.setOnFocusChangeListener(new android.view.View.OnFocusChangeListener() {
            public void onFocusChange(android.view.View v, boolean focused) { showGame(); }
        });
        return f;
    }

    /** The chosen game's cover is lit with a gold edge and stands forward, the others dim and step back; a gamepad's focus is a
     *  white edge. A cover that has just been picked has a light pass over it, and the sky takes its colour (showGame). While the
     *  start screen comes in (coversEntering) the covers rise into place one after the other. */
    private void styleCover(android.view.View v, boolean selected) {
        LauncherArt.Cover d = (LauncherArt.Cover) v.getBackground();
        boolean picked = selected && !d.selected;
        d.selected = selected;
        d.focused = v.isFocused();
        d.invalidateSelf();
        if (v.getVisibility() != android.view.View.VISIBLE) {
            return; // hidden by the tab (fading out, smooth): it gets its look when it comes back (showCover)
        }
        float scale = selected ? 1f : 0.94f;
        long delay = 0, duration = 340, sweepDelay = 120;
        android.animation.TimeInterpolator ease = LauncherMotion.GLIDE;
        if (coversEntering) {
            v.setAlpha(0f);
            v.setTranslationY(dp(30));
            v.setScaleX(0.9f);
            v.setScaleY(0.9f);
            delay = 140 + 90L * (v == hp1Pill ? 0 : v == hp2Pill ? 1 : 2);
            duration = 720;
            sweepDelay = delay + 420;
            ease = LauncherMotion.SETTLE;
        }
        v.animate().alpha(selected ? 1f : 0.6f).scaleX(scale).scaleY(scale).translationY(0f).translationZ(selected ? dp(10) : 0)
                .setStartDelay(delay).setDuration(duration).setInterpolator(ease).start();
        if (picked) {
            d.sweep(sweepDelay);
        }
    }

    /** Shows or hides a cover (a tab without that game): one coming back starts small and faded, and styleCover grows it in. */
    private void showCover(android.view.View v, boolean show) {
        if (v == null) return;
        if (show && v.getVisibility() != android.view.View.VISIBLE && LauncherArt.motion(this)) {
            v.animate().cancel();
            v.setAlpha(0f);
            v.setScaleX(0.86f);
            v.setScaleY(0.86f);
        }
        v.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private TextView vulkanPill, glPill;
    private TextView play;      // starts the game (a normal launch waits for it)
    private boolean playPressed;

    /** The heading of a part of a panel, in the covers' book serif. */
    private TextView sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setTextColor(PARCHMENT);
        t.setTextSize(15);
        t.setTypeface(SERIF_BOLD);
        t.setText(text);
        return t;
    }

    /** The details on the right: HP2's saved games, the renderer. The renderer is for this and later runs: the same file the
     *  in-game switch and the automatic fallback write (FlipendoActivity.RENDERER_FILE, read by android_main.cpp). */
    private LinearLayout launchPanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(14), dp(16), dp(14));
        col.setBackground(panel());

        // HP2: the saved games (six slots, each with the picture of its level) or a new game
        slotsBox = new LinearLayout(this);
        slotsBox.setOrientation(LinearLayout.VERTICAL);
        slotsBox.addView(sectionLabel(tr("Saved game")));
        android.widget.HorizontalScrollView slotsScroll = new android.widget.HorizontalScrollView(this);
        slotsScroll.setHorizontalScrollBarEnabled(false);
        slotsScroll.setHorizontalFadingEdgeEnabled(true);
        slotsRow = new LinearLayout(this);
        slotsRow.setOrientation(LinearLayout.HORIZONTAL);
        slotsScroll.addView(slotsRow);
        LinearLayout.LayoutParams ssp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ssp.topMargin = dp(6);
        slotsBox.addView(slotsScroll, ssp);
        deleteSave = new TextView(this);
        deleteSave.setTextColor(0xFFFF9C92);
        deleteSave.setTextSize(13);
        deleteSave.setPadding(dp(12), dp(6), dp(12), dp(6));
        deleteSave.setBackground(roundedFocus(0x10FF5252, 14, 0x40FF5252));
        deleteSave.setFocusable(true);
        deleteSave.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                askDeleteSave();
            }
        });
        LinearLayout.LayoutParams dsp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dsp.topMargin = dp(8);
        dsp.bottomMargin = dp(16);
        slotsBox.addView(deleteSave, dsp);
        col.addView(slotsBox);

        // the renderer is the SurrealEngine games' (HP1, HP2); HP3 has its own engine and the HD textures are HP1's, so both boxes hide for it
        engineOptions = new LinearLayout(this);
        engineOptions.setOrientation(LinearLayout.VERTICAL);
        col.addView(engineOptions);

        // the renderer: its name and a segmented control (OpenGL ES | Vulkan) on one line, what it is for under them
        LinearLayout rendererRow = new LinearLayout(this);
        rendererRow.setOrientation(LinearLayout.HORIZONTAL);
        rendererRow.setGravity(Gravity.CENTER_VERTICAL);
        rendererRow.addView(sectionLabel(tr("Renderer")), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LauncherMotion.Switch segments = new LauncherMotion.Switch(this, dp(1), 12, LauncherArt.INK_ON_GOLD, 0xCCF1E6CC);
        rendererSwitch = segments;
        segments.setPadding(dp(3), dp(3), dp(3), dp(3));
        segments.setBackground(track());
        glPill = segment("OpenGL ES", "opengl");
        vulkanPill = segment("Vulkan", "vulkan");
        segments.addView(glPill, new LinearLayout.LayoutParams(dp(124), dp(38)));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(dp(92), dp(38));
        vp.leftMargin = dp(3);
        segments.addView(vulkanPill, vp);
        rendererRow.addView(segments);
        engineOptions.addView(rendererRow);

        TextView hint = new TextView(this);
        hint.setTextColor(INK_MUTED);
        hint.setTextSize(12);
        hint.setLineSpacing(0f, 1.15f);
        hint.setText(tr("Which one runs better depends on the phone. If the game is slow, looks wrong or does not start, try the other."));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(8);
        engineOptions.addView(hint, hp);

        // tr("Remember my choice"): ticked, the renderer picked here stays for later launches; unticked (the default) it is for
        // this launch only, and the next launch goes back to the one from before (restoreRenderer)
        remember = new android.widget.CheckBox(this);
        remember.setText(tr("Remember my choice"));
        remember.setTextColor(PARCHMENT);
        remember.setTextSize(14);
        remember.setButtonTintList(android.content.res.ColorStateList.valueOf(GOLD));
        remember.setBackground(roundedFocus(0x00000000, 10, 0)); // the ring a gamepad's focus shows
        remember.setChecked(getSharedPreferences("setup", MODE_PRIVATE).getBoolean(PREF_KEEP, false));
        remember.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                android.content.SharedPreferences.Editor e = getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean(PREF_KEEP, on);
                if (on) {
                    e.remove(restoreKey(false)).remove(restoreKey(true)); // the renderers now selected are the ones to keep
                }
                e.apply();
            }
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(10); // clear of the hint above: the box is taller than its text
        remember.setPadding(dp(8), dp(4), dp(8), dp(4));
        engineOptions.addView(remember, rp);

        // Controls (HP1 only, with the movement mod in the APK or imported): the original controls or AdamJD's updated movement. Each has
        // its own saved games (applyMod swaps the Save folder when the set changes), because a save of one set does not load in the other.
        {
            LinearLayout moveRow = new LinearLayout(this);
            moveRow.setOrientation(LinearLayout.VERTICAL);
            TextView moveLabel = sectionLabel(tr("Controls"));
            moveRow.addView(moveLabel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            TextView moveHint = new TextView(this);
            moveHint.setTextColor(INK_MUTED);
            moveHint.setTextSize(12);
            moveHint.setLineSpacing(0f, 1.15f);
            moveHint.setText(tr("Original: the game's own controls. Updated movement: AdamJD's mod (smoother movement and camera, casting while moving). Each keeps its own saved games: a save made with one does not load in the other. Takes effect on Play."));
            LinearLayout.LayoutParams mhp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mhp.topMargin = dp(6);
            moveRow.addView(moveHint, mhp);
            LauncherMotion.Switch moveSwitch = new LauncherMotion.Switch(this, dp(1), 12, LauncherArt.INK_ON_GOLD, 0xCCF1E6CC);
            movementSwitch = moveSwitch;
            moveSwitch.setPadding(dp(3), dp(3), dp(3), dp(3));
            moveSwitch.setBackground(track());
            originalPill = movementPill(tr("Original"), false);
            updatedPill = movementPill(tr("Updated movement"), true);
            moveSwitch.addView(originalPill, new LinearLayout.LayoutParams(dp(92), dp(38)));
            LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(dp(150), dp(38));
            up.leftMargin = dp(3);
            moveSwitch.addView(updatedPill, up);
            LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            swp.topMargin = dp(10);
            moveRow.addView(moveSwitch, swp);
            LinearLayout.LayoutParams mrp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mrp.topMargin = dp(14);
            engineOptions.addView(moveRow, mrp);
            movementOptions = new android.view.View[] { moveRow };
            showMovement();
        }

        // HD textures (HP1 only): the self pack carries the packs; any other APK offers to download them when the box is ticked
        // (once, HdPack / downloadHd), with "Choose a zip instead" under the hint for a pack the player already has
        {
            final android.widget.CheckBox hd = new android.widget.CheckBox(this);
            hd.setText(tr("HD textures"));
            hd.setTextColor(PARCHMENT);
            hd.setTextSize(14);
            hd.setButtonTintList(android.content.res.ColorStateList.valueOf(GOLD));
            hd.setBackground(roundedFocus(0x00000000, 10, 0));
            hd.setChecked(hdTexturesWanted(this));
            hd.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                    getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean(PREF_HD, on).apply();
                    // nothing carried, no zip chosen and nothing downloaded yet: offer the download (once; later ticks find hdReady)
                    if (on && !carriesTexturePacks() && getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_HD_ZIP, null) == null
                            && !hdReady(chosenLanguage(SetupActivity.this))) {
                        downloadHd(b);
                    }
                }
            });
            hd.setPadding(dp(8), dp(4), dp(8), dp(4));
            engineOptions.addView(hd, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            TextView hdHint = new TextView(this);
            hdHint.setTextColor(INK_MUTED);
            hdHint.setTextSize(12);
            hdHint.setLineSpacing(0f, 1.15f);
            hdHint.setText(tr(carriesTexturePacks() ? "Sharper walls, doors, characters, the main menu and the storybooks (ESRGAN upscale pack, about 1.3 GB on the phone). Needs a lot of memory: untick it if the game stutters or closes." : "Sharper walls, doors, characters, the main menu and the storybooks (ESRGAN upscale pack). Ticking this downloads it from GitHub once, about 680 MB, and it takes about 1.3 GB on the phone; the textures are put in on Play. Untick the box to take them out again."));
            LinearLayout.LayoutParams hhp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hhp.leftMargin = dp(8);
            engineOptions.addView(hdHint, hhp);
            if (carriesTexturePacks()) {
                hdOptions = new android.view.View[] { hd, hdHint };
            } else {
                // the pack as a zip the player already has, instead of the download (the way it worked before)
                TextView hdPick = new TextView(this);
                hdPick.setTextColor(INK_MUTED);
                hdPick.setTextSize(12);
                hdPick.setText(tr("Choose a zip instead"));
                hdPick.setPadding(dp(10), dp(6), dp(10), dp(6));
                hdPick.setBackground(roundedFocus(0x14FFFFFF, 14, 0x4DE8C15A));
                hdPick.setFocusable(true);
                hdPick.setOnClickListener(new android.view.View.OnClickListener() {
                    public void onClick(android.view.View v) {
                        pickHdZip(hd);
                    }
                });
                LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                pp.leftMargin = dp(8);
                pp.topMargin = dp(6);
                engineOptions.addView(hdPick, pp);
                hdOptions = new android.view.View[] { hd, hdHint, hdPick };
            }
        }
        // another game: the saved games, the HD textures and the delete button fade in or out while the panel grows or shrinks
        LauncherMotion.smooth(col);
        LauncherMotion.smooth(engineOptions);
        LauncherMotion.smooth(slotsBox);
        return col;
    }

    static final String PREF_HD = "hdTextures"; // tr("HD textures"): on by default where the APK carries the packs

    static final String PREF_HD_ZIP = "hdZip"; // an APK without packs: the zip the player chose (a content:// URI)
    private static final int REQUEST_PICK_HD = 13;

    static boolean hdTexturesWanted(android.content.Context context) {
        // on by default where the APK carries the packs; elsewhere only once a zip is chosen
        boolean carried;
        try {
            String[] names = context.getAssets().list("texpacks");
            carried = names != null && names.length > 0;
        } catch (IOException e) {
            carried = false;
        }
        return context.getSharedPreferences("setup", MODE_PRIVATE).getBoolean(PREF_HD, carried);
    }

    private void pickHdZip(final android.widget.CompoundButton box) {
        hdBoxWas = box.isChecked(); // nothing picked: the box goes back to this, not to off (the link can be used with a pack installed)
        try {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[] { "application/zip", "application/x-zip-compressed", "application/octet-stream" });
            pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(pick, REQUEST_PICK_HD);
        } catch (RuntimeException e) {
            box.setChecked(hdBoxWas);
            android.widget.Toast.makeText(this, tr("No file picker on this phone"), android.widget.Toast.LENGTH_LONG).show();
        }
        hdBox = box;
    }

    private android.widget.CompoundButton hdBox;
    private boolean hdBoxWas; // whether the HD box was ticked when the zip picker was opened

    private boolean carriesTexturePacks() {
        try {
            String[] names = getAssets().list("texpacks");
            return names != null && names.length > 0;
        } catch (IOException e) {
            return false;
        }
    }

    // ---- HD textures from GitHub (an APK without the packs; HP1 only) --------------------------------------------------
    // Ticking the box downloads the packs of the release HdPack.TAG into files/hdpack/ (a <name>.sha256 beside each verified
    // zip), Play unpacks them into the game folder and lists them in the marker, then deletes the zips. The rules of which
    // pack a language needs and what the marker says are HdPack's (desktop tests).

    /** The game folder's list of installed packs: one "<name> <sha256>" line per pack (HdPack). */
    private static final String HD_MARKER = ".flipendo-hd.list";
    /** The downloaded zips, in the app's own files folder (no permission needed, gone with the app). */
    private static final String HD_DIR = "hdpack";
    private volatile boolean hdCancelled; // the Cancel button of the download dialog: written on the UI thread, read in the download

    private File hdDir() {
        return new File(getFilesDir(), HD_DIR);
    }

    /** The marker of HP1's game folder in use, else of the default one (the folder is picked in Settings > Game folders). */
    private File hdMarkerFile() {
        File game = locateGame("hp1");
        return new File(game != null ? game : new File(AppPaths.gameDir("hp1")), HD_MARKER);
    }

    /** Nothing left to ask for: every pack this language needs is installed, or its verified zip is waiting for the next Play. */
    private boolean hdReady(String language) {
        for (String name : HdPack.notInstalled(HdPack.wantedNames(language), GamePacks.readText(hdMarkerFile()))) {
            if (!new File(hdDir(), name).isFile() || !new File(hdDir(), name + ".sha256").isFile()) {
                return false;
            }
        }
        return true;
    }

    /**
     * The box was ticked in an APK without the packs: the release's files are looked up (a few KB of JSON) for their total size,
     * which the confirmation dialog names, and then the zips are downloaded. Anything that goes wrong unticks the box again.
     */
    private void downloadHd(final android.widget.CompoundButton box) {
        final String language = chosenLanguage(this);
        say(tr("Looking for the HD textures") + "...", 0, 1);
        new Thread(new Runnable() {
            public void run() {
                long bytes = 0;
                String problem = null;
                try {
                    List<HdPack.Asset> assets = Updater.hdAssets();
                    for (String name : hdMissing(language)) {
                        HdPack.Asset a = HdPack.find(assets, name);
                        if (a == null) {
                            throw new IOException(tr("GitHub has no ") + name);
                        }
                        bytes += a.size;
                    }
                } catch (IOException | RuntimeException e) {
                    problem = e.getMessage() != null ? e.getMessage() : e.toString();
                }
                final String error = problem;
                final long total = bytes;
                ui.post(new Runnable() {
                    public void run() {
                        boolean alive = hdAlive();
                        if (alive) {
                            say("", 0, 1);
                        }
                        if (error != null) {
                            hdOff(box, tr("The HD textures could not be downloaded: ") + error, alive);
                        } else if (alive) {
                            askHdDownload(box, language, total);
                        } else {
                            hdOff(box, null, false); // the launcher is gone before the player could confirm: nothing was downloaded
                        }
                    }
                });
            }
        }, "hd-assets").start();
    }

    /** The launcher this download started in is still on screen: only then may its dialog, box and toasts be touched (a rotation
     *  during the minutes of a download makes a new activity and destroys this one). */
    private boolean hdAlive() {
        return !isFinishing() && !isDestroyed();
    }

    /**
     * A download that did not deliver a pack: "HD textures" goes off in the preferences first, so a launcher recreated in the
     * meantime builds its box from it and box and preference never disagree, and the box and the message are only touched while
     * this launcher is alive. A null message says nothing (nothing was asked of the player yet).
     */
    private void hdOff(android.widget.CompoundButton box, String message, boolean alive) {
        getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean(PREF_HD, false).apply();
        if (!alive) {
            return;
        }
        box.setChecked(false);
        if (message != null) {
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** Zips (and sidecars) of packs the marker already lists: a process death between the marker write and the delete at the end
     *  of the install left them behind, and they are hundreds of megabytes. */
    private void sweepHdZips(String marker) {
        File[] files = hdDir().listFiles();
        for (int i = 0; files != null && i < files.length; i++) {
            String name = files[i].getName();
            if (name.endsWith(".sha256")) {
                name = name.substring(0, name.length() - ".sha256".length());
            }
            List<String> one = new ArrayList<>();
            one.add(name);
            if (HdPack.notInstalled(one, marker).isEmpty()) { // the marker has a line for it: it is installed
                files[i].delete();
            }
        }
    }

    /** The packs this language needs that are neither installed nor downloaded yet. */
    private List<String> hdMissing(String language) {
        List<String> missing = new ArrayList<>();
        for (String name : HdPack.notInstalled(HdPack.wantedNames(language), GamePacks.readText(hdMarkerFile()))) {
            if (!new File(hdDir(), name).isFile() || !new File(hdDir(), name + ".sha256").isFile()) {
                missing.add(name);
            }
        }
        return missing;
    }

    /** How much is downloaded, and that the textures go in on Play: never a download without this. */
    private void askHdDownload(final android.widget.CompoundButton box, final String language, long bytes) {
        android.content.DialogInterface.OnClickListener no = new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int which) {
                hdOff(box, null, true); // declined: the box goes back off, in the preferences too
            }
        };
        showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("HD textures"))
                .setMessage(tr("Download the HD textures from GitHub?") + "\n\n" + (bytes > 0 ? ((bytes + 524288) / 1048576) + " MB\n" : "")
                        + tr("Wi-Fi is recommended. They are downloaded once and take about 1.3 GB on the phone; they are put into the game the next time you press Play."))
                .setPositiveButton(tr("Download"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        startHdDownload(box, language);
                    }
                })
                .setNegativeButton(tr("Cancel"), no)
                .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                    public void onCancel(android.content.DialogInterface d) {
                        hdOff(box, null, true);
                    }
                })
                .create());
    }

    /** The download itself: a dialog with the megabytes so far and a Cancel button, the work on a worker thread (fetchHdZips). */
    private void startHdDownload(final android.widget.CompoundButton box, final String language) {
        hdCancelled = false;
        final TextView text = new TextView(this);
        text.setPadding(dp(24), dp(16), dp(24), dp(8));
        text.setText(tr("Downloading") + "...");
        final android.app.AlertDialog dialog = showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("HD textures"))
                .setView(text)
                .setCancelable(false)
                .setNegativeButton(tr("Cancel"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        hdCancelled = true;
                    }
                }).create());
        new Thread(new Runnable() {
            public void run() {
                String problem = null;
                boolean ready = false;
                try {
                    fetchHdZips(language, new Updater.Progress() {
                        private long shown;
                        public boolean update(final long done, final long total) {
                            long now = android.os.SystemClock.uptimeMillis();
                            if (now - shown > 250) {
                                shown = now;
                                ui.post(new Runnable() {
                                    public void run() {
                                        text.setText(tr("Downloading") + " " + (done / 1048576) + (total > 0 ? " / " + (total / 1048576) : "") + " MB");
                                    }
                                });
                            }
                            return hdCancelled;
                        }
                    });
                    // the packs are there and verified: a Cancel tapped in the last moment does not throw the download away
                    ready = hdReady(language);
                } catch (IOException | RuntimeException e) {
                    problem = e.getMessage() != null ? e.getMessage() : e.toString();
                }
                final String error = problem;
                final boolean done = ready;
                ui.post(new Runnable() {
                    public void run() {
                        boolean alive = hdAlive(); // a rotation during the download: the dialog and the box belong to a dead activity
                        if (alive) {
                            dialog.dismiss();
                        }
                        if (error != null) {
                            hdOff(box, tr("The HD textures could not be downloaded: ") + error, alive);
                        } else if (!done) {
                            hdOff(box, tr("The HD texture download was cancelled."), alive); // the only way out without an error
                        } else {
                            // the packs are waiting for the next Play: the preference says so even if this launcher is already gone
                            getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean(PREF_HD, true).apply();
                            if (alive) {
                                android.widget.Toast.makeText(SetupActivity.this, tr("The HD textures are downloaded: press Play to put them into the game."),
                                        android.widget.Toast.LENGTH_LONG).show();
                            }
                        }
                    }
                });
            }
        }, "hd-download").start();
    }

    /** Under the details, always in view: what the launcher is doing (unpacking, permissions) and its progress, then Play. */
    private LinearLayout footer() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(0, dp(10), 0, 0);
        status = new TextView(this);
        status.setTextColor(PARCHMENT);
        status.setTextSize(13);
        status.setText("");
        f.addView(status, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(false);
        bar.setProgressDrawable(LauncherArt.progress(dp(1)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6));
        bp.topMargin = dp(6);
        f.addView(bar, bp);

        // Play: gold, and a light passes over it when it appears (the game is ready)
        play = new TextView(this) {
            @Override
            protected void onVisibilityChanged(android.view.View changed, int visibility) {
                super.onVisibilityChanged(changed, visibility);
                if (changed == this && visibility == VISIBLE && getBackground() instanceof LauncherArt.Gold) {
                    ((LauncherArt.Gold) getBackground()).sweep(250);
                }
            }
        };
        play.setTextSize(17);
        play.setGravity(Gravity.CENTER);
        play.setTextColor(LauncherArt.INK_ON_GOLD);
        play.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        play.setLetterSpacing(0.03f);
        play.setFocusable(true);
        pressable(play);
        play.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                if (isPs1()) {
                    startPs1();
                    return;
                }
                if (isPs2()) {
                    startPs2();
                    return;
                }
                if (gameMissing) {
                    if (incompleteDir != null) {
                        showIncomplete();
                    } else if (missingPicked != null) {
                        showWrongFolder(missingPicked);
                    } else {
                        showMissingGame();
                    }
                    return;
                }
                playPressed = true;
                splashUntil = 0;
                tryStart();
            }
        });
        play.setOnFocusChangeListener(new android.view.View.OnFocusChangeListener() {
            public void onFocusChange(android.view.View v, boolean focused) { stylePlay(); }
        });
        stylePlay();
        updatePlayLabel();
        play.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        pl.topMargin = dp(2);
        f.addView(play, pl);
        LauncherMotion.smooth(f); // the progress hands over to Play: it fades out, Play rises in
        return f;
    }

    /** Play says what it will do: HP1 plays, HP2 continues the chosen slot or starts a new game. */
    private void updatePlayLabel() {
        if (play == null) {
            return;
        }
        String text = tr("Play");
        if (isPs1()) {
            // PS1: just Play (the slots and the start choice are the PC game's)
        } else if (isPs2()) {
            if (!ps2Prepared()) text = tr("Prepare the game (first time)");   // translated and compiled on this phone once
        } else if (gameMissing) {
            text = tr("Add game files");
        } else if (isHp2()) {
            String start = getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_START, "new");
            text = tr("Start a new game");
            if (start.startsWith("load:")) {
                try {
                    text = tr("Continue slot ") + (Integer.parseInt(start.substring(5)) + 1);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        play.setText("\u25B6  " + text);
    }

    private android.view.View hp1Pill, hp2Pill, hp3Pill; // the covers
    private LinearLayout engineOptions; // the renderer and the HD textures
    private android.view.View[] movementOptions; // the Controls switch and its hint (HP1 only, and only where there is a movement mod to switch to)
    private LauncherMotion.Switch movementSwitch;
    private TextView originalPill, updatedPill;
    private android.view.View[] hdOptions; // the HD textures box, its hint and the "Choose a zip instead" link (HP1 only)
    private LinearLayout slotsBox, slotsRow;
    private TextView deleteSave; // under the slots: deletes the selected saved game
    static final String PREF_START = "hp2Start"; // "new" or "load:N": what Play does in HP2
    static File startFile() {
        return AppPaths.configFile("hp2_start.txt"); // read by HP2::OpenStartMenu
    }

    /** One half of the game control (a gamepad moves between the halves and A picks one). */
    private TextView gamePill(String text, final String value) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { chooseGame(value); }
        });
        b.setOnFocusChangeListener(new android.view.View.OnFocusChangeListener() {
            public void onFocusChange(android.view.View v, boolean focused) { showGame(); }
        });
        return b;
    }

    private void showGame() {
        String game = isPs2() ? "hp2" : isPs1() ? ps1Game() : chosenGame();
        if (hp1Pill != null) {
            styleCover(hp1Pill, "hp1".equals(game));
            styleCover(hp2Pill, "hp2".equals(game));
            styleCover(hp3Pill, "hp3".equals(game));
        }
        if (sky != null) sky.setGame(game);
        // the HD textures are HP1's: the packs are upscales of HP1's own textures, so the box is hidden for HP2 and for HP3
        if (hdOptions != null) {
            for (android.view.View v : hdOptions) {
                v.setVisibility("hp1".equals(game) ? android.view.View.VISIBLE : android.view.View.GONE);
            }
        }
        // the Controls switch is HP1's, and only there is a mod to switch to
        if (movementOptions != null) {
            boolean show = "hp1".equals(game) && !readMods(this).isEmpty();
            for (android.view.View v : movementOptions) {
                v.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
            }
        }
        showRenderer(); // each game keeps its own renderer choice
        if (isPs1()) {
            refreshPs1();
        }
        if (isPs2()) {
            refreshPs2();
        }
        refreshSlots();
        updatePlayLabel();
    }

    /** Picks the game for this and later launches; the game data is looked for again (its own folder). */
    private void chooseGame(String value) {
        if (isPs2()) {
            return;   // the PS2 tab has one game
        }
        if (isPs1()) {
            // the PS1 tab has its own choice (HP1 or HP2); the PC game's stays as it was
            if ("hp1".equals(value) || "hp2".equals(value)) {
                getSharedPreferences("setup", MODE_PRIVATE).edit().putString(Ps1Setup.PREF_GAME, value).apply();
                showGame();
            }
            return;
        }
        if (value.equals(chosenGame())) {
            return;
        }
        getSharedPreferences("setup", MODE_PRIVATE).edit().putString(PREF_GAME, value).apply();
        gameMissing = false; // that was the other game; begin() looks for this one
        showGame();
        if (started) {
            gameReady = false;
            backToStart();
        }
    }

    // ---- PS1: the PlayStation versions of HP1 and HP2 in the SwanStation emulator (Ps1Activity, docs/ps1.md) ------------
    // A PC / PS1 tab above the covers. The PS1 tab shows the two covers, its own panel (where the disc is: a folder or an
    // image file the player picks, the resolution, the BIOS) and the same Play button. It keeps its own game choice
    // (ps1.game), so the PC game chosen on the other tab does not change.

    private static final int REQUEST_PS1_FOLDER = 31, REQUEST_PS1_DISC = 32, REQUEST_PS1_BIOS = 33;
    private TextView tabPc, tabPs1, tabPs2;
    private LinearLayout pcPanel, ps1Panel, ps2Panel;
    private TextView ps1Title, ps1DiscText, ps1BiosText, ps1Note, ps1Message;
    private final TextView[] ps1ScaleButtons = new TextView[4];
    private TextView ps1GlPill, ps1SoftPill, ps1RendererHint;
    private String ps1PickGame = "hp1"; // the game a running picker is for
    private boolean ps1Starting;

    private boolean isPs1() {
        return "ps1".equals(getSharedPreferences("setup", MODE_PRIVATE).getString(Ps1Setup.PREF_PLATFORM, "pc"));
    }

    private boolean isPs2() {
        return "ps2".equals(getSharedPreferences("setup", MODE_PRIVATE).getString(Ps1Setup.PREF_PLATFORM, "pc"));
    }

    /** The PC game's own files and unpacking matter only on the PC tab. */
    private boolean isPcTab() {
        return !isPs1() && !isPs2();
    }

    /** The asset folder of a game's disc in a self pack (build-apk.sh --ps1-hp1 / --ps1-hp2): assets/ps1data/hp1 with a .stamp. */
    private static String ps1Bundle(String game) {
        return "ps1data/" + game;
    }

    /** True when this APK carries the game's disc and it is not unpacked yet (or an older one is). */
    private boolean ps1BundlePending(String game) {
        String stamp;
        try (InputStream in = getAssets().open(ps1Bundle(game) + "/.stamp")) {
            byte[] data = new byte[64];
            int n = in.read(data);
            stamp = new String(data, 0, Math.max(n, 0)).trim();
        } catch (IOException e) {
            return false; // a plain APK: the player brings the disc
        }
        return !stamp.equals(readSmallFile(new File(Ps1Setup.defaultDir(game), MARKER)));
    }

    private String ps1Game() {
        return "hp2".equals(getSharedPreferences("setup", MODE_PRIVATE).getString(Ps1Setup.PREF_GAME, "hp1")) ? "hp2" : "hp1";
    }

    /** The two tabs and the covers below them (one column on the left of the start screen). */
    private LinearLayout shelfColumn(boolean wide) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        // one switch of three halves: the platform on is gold, and the gold glides to the one picked
        LauncherMotion.Switch tabs = new LauncherMotion.Switch(this, dp(1), 12, LauncherArt.INK_ON_GOLD, 0xCCF1E6CC);
        platformSwitch = tabs;
        tabs.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabs.setBackground(track());
        tabPc = platformTab("PC", "pc");
        tabPs1 = platformTab("PS1", "ps1");
        tabPs2 = platformTab("PS2", "ps2");
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        LinearLayout.LayoutParams t2 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        LinearLayout.LayoutParams t3 = new LinearLayout.LayoutParams(0, dp(34), 1f);
        t2.leftMargin = dp(3);
        t3.leftMargin = dp(3);
        tabs.addView(tabPc, t1);
        tabs.addView(tabPs1, t2);
        tabs.addView(tabPs2, t3);
        col.addView(tabs, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout row = coverShelf(wide);
        LinearLayout.LayoutParams rl = wide ? new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 0, 1f)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(170));
        rl.topMargin = dp(10);
        col.addView(row, rl);
        return col;
    }

    private TextView platformTab(String label, final String platform) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(14);
        b.setLetterSpacing(0.06f);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setBackground(roundedFocus(0x00000000, 12, 0)); // the gold is the switch's (platformSwitch); a gamepad's focus is a white ring
        b.setFocusable(true);
        b.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { setPlatform(platform); }
        });
        return b;
    }

    private void setPlatform(String platform) {
        getSharedPreferences("setup", MODE_PRIVATE).edit().putString(Ps1Setup.PREF_PLATFORM, platform).apply();
        applyPlatform();
        if (started && isPcTab() && !pcBegun) {
            begin(); // the PC game was not looked for yet (the app started on the PS1 or PS2 tab)
        }
    }

    // the PC game's files are missing (shown in place, not as a card that takes the menu away)
    private boolean gameMissing, pcBegun, inProblemCard;
    private String missingPicked;
    // the game is there, but not all of it: its folder and what the engine cannot start without (GameFiles)
    private File incompleteDir;
    private List<String> incompleteFiles;

    /** The PC panel (the saved games, the renderer) and the PS1 panel, one over the other; one is shown. */
    private LinearLayout detailsHolder() {
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        pcPanel = launchPanel();
        ps1Panel = buildPs1Panel();
        ps2Panel = buildPs2Panel();
        holder.addView(pcPanel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        holder.addView(ps1Panel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        holder.addView(ps2Panel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LauncherMotion.smooth(holder); // another tab: its panel fades in as the other one fades out
        return holder;
    }

    private LauncherMotion.Switch platformSwitch, rendererSwitch, ps1RendererSwitch; // PC | PS1 | PS2, OpenGL ES | Vulkan, OpenGL ES | Software

    /** Shows the tab that is on: its panel, its covers and what the footer says. */
    private void applyPlatform() {
        final boolean ps2 = isPs2();
        final boolean ps1 = isPs1();
        if (platformSwitch != null) platformSwitch.choose(ps2 ? 2 : ps1 ? 1 : 0);
        if (pcPanel != null) pcPanel.setVisibility(ps1 || ps2 ? android.view.View.GONE : android.view.View.VISIBLE);
        if (ps1Panel != null) ps1Panel.setVisibility(ps1 ? android.view.View.VISIBLE : android.view.View.GONE);
        if (ps2Panel != null) ps2Panel.setVisibility(ps2 ? android.view.View.VISIBLE : android.view.View.GONE);
        showCover(hp3Pill, !ps1 && !ps2);
        showCover(hp1Pill, !ps2);   // the PS2 tab has HP2 only
        if (play != null) {
            if (ps1 || ps2) {
                // PS1 needs no unpacking: Play is there at once, the PC game's progress is out of the way
                bar.setVisibility(android.view.View.GONE);
                status.setVisibility(android.view.View.GONE);
                play.setVisibility(android.view.View.VISIBLE);
            } else if (gameMissing) {
                bar.setVisibility(android.view.View.GONE);
                status.setVisibility(android.view.View.VISIBLE);
                status.setText(pick(chosenGame(), tr("Harry Potter 1"), tr("Harry Potter 2"), tr("Harry Potter 3"))
                        + tr(" game files not found on this phone. The other games and the PS1 tab work without them."));
                play.setVisibility(android.view.View.VISIBLE);
            } else {
                bar.setVisibility(gameReady ? android.view.View.GONE : android.view.View.VISIBLE);
                status.setVisibility(gameReady ? android.view.View.GONE : android.view.View.VISIBLE);
                play.setVisibility(gameReady ? android.view.View.VISIBLE : android.view.View.GONE);
            }
        }
        showGame();
    }

    private LinearLayout buildPs1Panel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        panel.setBackground(panel());

        ps1Title = new TextView(this);
        ps1Title.setTextColor(GOLD);
        ps1Title.setTextSize(12);
        ps1Title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        ps1Title.setLetterSpacing(0.12f);
        panel.addView(ps1Title);

        ps1DiscText = new TextView(this);
        ps1DiscText.setTextSize(14);
        ps1DiscText.setTextIsSelectable(true);
        ps1DiscText.setFocusable(false); // selecting is for touch; a pad's focus must not stop on text
        ps1DiscText.setLineSpacing(0, 1.1f);
        panel.addView(ps1DiscText, lp(6));

        LinearLayout discButtons = new LinearLayout(this);
        discButtons.setOrientation(LinearLayout.HORIZONTAL);
        discButtons.addView(smallPill(tr("Choose folder"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { pickPs1Folder(); }
        }));
        discButtons.addView(spaced(smallPill(tr("Choose image file"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { pickPs1File(REQUEST_PS1_DISC); }
        })));
        discButtons.addView(spaced(smallPill(tr("Use default place"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { clearPs1Disc(); }
        })));
        panel.addView(discButtons, lp(8));

        // the renderer: its name and a segmented control (OpenGL ES | Software) on one line, as on the PC tab
        LinearLayout rendererRow = new LinearLayout(this);
        rendererRow.setOrientation(LinearLayout.HORIZONTAL);
        rendererRow.setGravity(Gravity.CENTER_VERTICAL);
        rendererRow.addView(sectionLabel(tr("Renderer")), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LauncherMotion.Switch segments = new LauncherMotion.Switch(this, dp(1), 12, LauncherArt.INK_ON_GOLD, 0xCCF1E6CC);
        ps1RendererSwitch = segments;
        segments.setPadding(dp(3), dp(3), dp(3), dp(3));
        segments.setBackground(track());
        ps1GlPill = ps1RendererSegment("OpenGL ES", Ps1Setup.RENDERER_OPENGL);
        ps1SoftPill = ps1RendererSegment(tr("Software"), Ps1Setup.RENDERER_SOFTWARE);
        segments.addView(ps1GlPill, new LinearLayout.LayoutParams(dp(124), dp(38)));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(110), dp(38));
        sp.leftMargin = dp(3);
        segments.addView(ps1SoftPill, sp);
        rendererRow.addView(segments);
        panel.addView(rendererRow, lp(14));
        ps1RendererHint = new TextView(this);
        ps1RendererHint.setTextColor(INK_MUTED);
        ps1RendererHint.setTextSize(12);
        ps1RendererHint.setLineSpacing(0f, 1.15f);
        panel.addView(ps1RendererHint, lp(6));

        TextView scaleLabel = new TextView(this);
        scaleLabel.setTextColor(0xDDFFFFFF);
        scaleLabel.setTextSize(13);
        scaleLabel.setText(tr("Resolution (a higher one needs a faster phone)"));
        panel.addView(scaleLabel, lp(12));
        LinearLayout scales = new LinearLayout(this);
        scales.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int scale = i + 1;
            ps1ScaleButtons[i] = smallPill(scale + "×", new android.view.View.OnClickListener() {
                public void onClick(android.view.View v) {
                    getSharedPreferences("setup", MODE_PRIVATE).edit().putInt(Ps1Setup.PREF_SCALE, scale).apply();
                    refreshPs1();
                }
            });
            scales.addView(i == 0 ? ps1ScaleButtons[i] : spaced(ps1ScaleButtons[i]));
        }
        panel.addView(scales, lp(6));


        ps1BiosText = new TextView(this);
        ps1BiosText.setTextSize(13);
        ps1BiosText.setLineSpacing(0, 1.1f);
        panel.addView(ps1BiosText, lp(12));
        LinearLayout biosButtons = new LinearLayout(this);
        biosButtons.setOrientation(LinearLayout.HORIZONTAL);
        biosButtons.addView(smallPill(tr("Choose BIOS file"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { pickPs1File(REQUEST_PS1_BIOS); }
        }));
        biosButtons.addView(spaced(smallPill(tr("Use OpenBIOS"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                getSharedPreferences("setup", MODE_PRIVATE).edit().remove(Ps1Setup.PREF_BIOS).apply();
                refreshPs1();
            }
        })));
        panel.addView(biosButtons, lp(6));

        ps1Note = new TextView(this);
        ps1Note.setTextColor(MUTED);
        ps1Note.setTextSize(12);
        panel.addView(ps1Note, lp(12));

        ps1Message = new TextView(this);
        ps1Message.setTextColor(PARCHMENT);
        ps1Message.setTextSize(13);
        panel.addView(ps1Message, lp(8));
        return panel;
    }

    private LinearLayout.LayoutParams lp(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topDp);
        return p;
    }

    private android.view.View spaced(android.view.View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(8);
        v.setLayoutParams(p);
        return v;
    }

    private TextView smallPill(String label, android.view.View.OnClickListener onClick) {
        TextView b = pill(label, false, onClick);
        b.setTextSize(14);
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setFocusable(true);
        return b;
    }

    /** One half of the PS1 renderer control (a gamepad moves between the halves and A picks one). */
    private TextView ps1RendererSegment(String text, final String value) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundedFocus(0x00000000, 12, 0)); // the gold is the switch's (ps1RendererSwitch)
        b.setFocusable(true);
        b.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                getSharedPreferences("setup", MODE_PRIVATE).edit().putString(Ps1Setup.PREF_RENDERER, value).apply();
                refreshPs1();
            }
        });
        b.setOnFocusChangeListener(new android.view.View.OnFocusChangeListener() {
            public void onFocusChange(android.view.View v, boolean focused) { refreshPs1(); }
        });
        return b;
    }

    /** The texts of the PS1 panel for the game shown: where its disc is (or why not), the renderer, the resolution, the BIOS. */
    private void refreshPs1() {
        if (ps1Panel == null) return;
        android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
        String game = ps1Game();
        ps1Title.setText("PS1  ·  " + pick(game, tr("HARRY POTTER 1: PHILOSOPHER'S STONE"), tr("HARRY POTTER 2: CHAMBER OF SECRETS"), ""));

        String pickedDisc = p.getString(Ps1Setup.PREF_DISC + game, null), pickedFolder = p.getString(Ps1Setup.PREF_FOLDER + game, null);
        File disc = Ps1Setup.resolveDisc(pickedDisc, pickedFolder, Ps1Setup.defaultDir(game));
        if (disc != null) {
            ps1DiscText.setTextColor(0xFF9BE39B);
            ps1DiscText.setText(disc.getPath() + (Ps1DiscCheck.needsConversion(disc) ? tr("\n(converted for the emulator the first time you play)") : ""));
        } else if (pickedDisc == null && pickedFolder == null && ps1BundlePending(game)) {
            ps1DiscText.setTextColor(0xFF9BE39B);
            ps1DiscText.setText(tr("The game is inside this app. It unpacks into ") + Ps1Setup.defaultDir(game).getPath()
                    + tr(" when you press Play (the first time only)."));
        } else if (pickedDisc != null || pickedFolder != null) {
            ps1DiscText.setTextColor(0xFFFF8A80);
            ps1DiscText.setText(tr("No disc image in ") + (pickedDisc != null ? pickedDisc : pickedFolder));
        } else {
            ps1DiscText.setTextColor(MUTED);
            ps1DiscText.setText(tr("No disc yet. Copy the game's .cue and .bin (or a .chd, or an .mdf with its .mds) into ")
                    + Ps1Setup.defaultDir(game).getPath() + tr(", or choose where it is."));
        }

        // the software renderer draws at the PS1's own resolution: the scale buttons are dimmed and do nothing for it
        boolean software = Ps1Setup.RENDERER_SOFTWARE.equals(Ps1Setup.renderer(p.getString(Ps1Setup.PREF_RENDERER, null)));
        ps1RendererSwitch.choose(software ? 1 : 0);
        stylePill(ps1GlPill, !software);
        stylePill(ps1SoftPill, software);
        ps1RendererHint.setText(software
                ? tr("Software: works on any phone, at the PS1's own resolution.")
                : tr("OpenGL ES: sharper, the resolution below. If the picture is wrong or the game does not start, try Software."));
        int scale = Ps1Setup.clampScale(p.getInt(Ps1Setup.PREF_SCALE, 2));
        for (int i = 0; i < 4; i++) {
            boolean on = i + 1 == scale && !software;
            ps1ScaleButtons[i].setTextColor(on ? 0xFF1A1A1A : 0xFFFFFFFF);
            ps1ScaleButtons[i].setBackground(on ? new LauncherArt.Gold(dp(1), 24) : roundedFocus(0x14FFFFFF, 24, 0x4DE8C15A));
            ps1ScaleButtons[i].setAlpha(software ? 0.4f : 1f);
            ps1ScaleButtons[i].setEnabled(!software);
        }

        String bios = p.getString(Ps1Setup.PREF_BIOS, null);
        if (bios == null) {
            ps1BiosText.setTextColor(0xDDFFFFFF);
            ps1BiosText.setText(tr("BIOS: OpenBIOS, built in (no Sony BIOS needed)"));
        } else if (Ps1Setup.isBios(new File(bios))) {
            ps1BiosText.setTextColor(0xFF9BE39B);
            ps1BiosText.setText(tr("BIOS: ") + bios);
        } else {
            ps1BiosText.setTextColor(0xFFFF8A80);
            ps1BiosText.setText(tr("BIOS file not found or not 512 KB, OpenBIOS is used instead: ") + bios);
        }
        ps1Note.setText(tr("Memory cards and saved states: ") + new File(Ps1Setup.defaultDir(game), "saves").getPath());
        if (!ps1Starting) ps1Message.setText("");
    }

    private void clearPs1Disc() {
        String game = ps1Game();
        getSharedPreferences("setup", MODE_PRIVATE).edit().remove(Ps1Setup.PREF_DISC + game).remove(Ps1Setup.PREF_FOLDER + game).apply();
        refreshPs1();
    }

    private void pickPs1Folder() {
        ps1PickGame = ps1Game();
        if (needAccessFirst()) return;
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_PS1_FOLDER);
        } catch (RuntimeException e) {
            toast(tr("No folder picker on this phone: copy the disc into ") + Ps1Setup.defaultDir(ps1PickGame).getPath() + tr(" instead"));
        }
    }

    /** The system file picker, for a disc image (REQUEST_PS1_DISC) or a BIOS file (REQUEST_PS1_BIOS). */
    private void pickPs1File(int request) {
        ps1PickGame = ps1Game();
        if (needAccessFirst()) return;
        try {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*"); // .cue, .mdf, .chd have no usable type
            startActivityForResult(pick, request);
        } catch (RuntimeException e) {
            toast(tr("No file picker on this phone: copy the file into ") + Ps1Setup.defaultDir(ps1PickGame).getPath() + tr(" instead"));
        }
    }

    private void toast(String text) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show();
    }

    /** The answer of the folder, disc image and BIOS pickers. */
    private void handlePs1Pick(int request, int resultCode, Intent data) {
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            android.content.SharedPreferences.Editor ed = getSharedPreferences("setup", MODE_PRIVATE).edit();
            String game = ps1PickGame;
            if (request == REQUEST_PS1_FOLDER) {
                String path = treeUriToPath(data.getData());
                if (path == null) {
                    toast(tr("That place can't be read as a folder: pick one on the phone or an SD card"));
                } else if (Ps1DiscConverter.findDisc(new File(path), 1) == null) {
                    toast(tr("No disc image (.cue, .chd, .mdf, .iso) in ") + path);
                } else {
                    ed.putString(Ps1Setup.PREF_FOLDER + game, path).remove(Ps1Setup.PREF_DISC + game).apply();
                }
            } else {
                String id = null;
                try {
                    id = android.provider.DocumentsContract.getDocumentId(data.getData());
                } catch (IllegalArgumentException ignored) {
                    // not a document: handled as "no path" below
                }
                String path = "com.android.externalstorage.documents".equals(data.getData().getAuthority())
                        || "com.android.providers.downloads.documents".equals(data.getData().getAuthority())
                        ? Ps1Setup.documentIdToPath(id, Environment.getExternalStorageDirectory().getPath()) : null;
                if (path == null) {
                    toast(tr("That file can't be read from there: pick it in Internal storage or on an SD card"));
                } else if (request == REQUEST_PS1_BIOS) {
                    if (Ps1Setup.isBios(new File(path))) {
                        ed.putString(Ps1Setup.PREF_BIOS, path).apply();
                    } else {
                        toast(tr("A PS1 BIOS file is 512 KB (for example scph5501.bin)"));
                    }
                } else if (!Ps1Setup.isImageName(new File(path).getName())) {
                    toast(tr("That is not a disc image (.cue, .chd, .mdf, .iso)"));
                } else {
                    File image = Ps1Setup.normalizePicked(new File(path));
                    if (image == null || !image.isFile()) {
                        toast(tr("The .mdf that goes with it has to be in the same folder"));
                    } else {
                        ed.putString(Ps1Setup.PREF_DISC + game, image.getPath()).apply();
                    }
                }
            }
        }
        refreshPs1();
    }

    // ---- PS2: Harry Potter 2 recompiled on the phone from the player's own disc (Ps2Activity, docs/ps2.md) -----------------
    // The tab has the HP2 cover and this panel: where the disc is (an image, its CUE sheet, or the folder of an unpacked disc), the
    // resolution, and what Play will do: the first time it translates and compiles the game on the phone (Ps2Activity in prepare mode).

    private static final int REQUEST_PS2_FOLDER = 34, REQUEST_PS2_DISC = 35;
    private TextView ps2Title, ps2DiscText, ps2Note, ps2Message;
    private boolean ps2Starting;

    private boolean ps2Prepared() {
        return Ps2Toolchain.prepared(this, Ps2Setup.GAMES[0][1]);
    }

    private LinearLayout buildPs2Panel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        panel.setBackground(panel());

        ps2Title = new TextView(this);
        ps2Title.setTextColor(GOLD);
        ps2Title.setTextSize(12);
        ps2Title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        ps2Title.setLetterSpacing(0.12f);
        panel.addView(ps2Title);

        ps2DiscText = new TextView(this);
        ps2DiscText.setTextSize(14);
        ps2DiscText.setTextIsSelectable(true);
        ps2DiscText.setFocusable(false); // selecting is for touch; a pad's focus must not stop on text
        ps2DiscText.setLineSpacing(0, 1.1f);
        panel.addView(ps2DiscText, lp(6));

        LinearLayout discButtons = new LinearLayout(this);
        discButtons.setOrientation(LinearLayout.HORIZONTAL);
        discButtons.addView(smallPill(tr("Choose folder"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { pickPs2Folder(); }
        }));
        discButtons.addView(spaced(smallPill(tr("Choose image file"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { pickPs2File(); }
        })));
        discButtons.addView(spaced(smallPill(tr("Use default place"), new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { clearPs2Disc(); }
        })));
        panel.addView(discButtons, lp(8));


        ps2Note = new TextView(this);
        ps2Note.setTextColor(MUTED);
        ps2Note.setTextSize(12);
        panel.addView(ps2Note, lp(12));

        ps2Message = new TextView(this);
        ps2Message.setTextColor(PARCHMENT);
        ps2Message.setTextSize(13);
        panel.addView(ps2Message, lp(8));
        return panel;
    }

    /** The disc of the PS2 tab: the image or folder the player picked, else what is in the default folder. Null when there is none. */
    private File ps2Disc() {
        android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
        return Ps2Setup.resolveDisc(p.getString(Ps2Setup.PREF_DISC + "hp2", null), p.getString(Ps2Setup.PREF_FOLDER + "hp2", null),
                Ps2Setup.defaultDir("hp2"));
    }

    private void refreshPs2() {
        if (ps2Panel == null) return;
        android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
        ps2Title.setText("PS2  ·  " + tr("HARRY POTTER 2: CHAMBER OF SECRETS"));
        File disc = ps2Disc();
        boolean picked = p.getString(Ps2Setup.PREF_DISC + "hp2", null) != null || p.getString(Ps2Setup.PREF_FOLDER + "hp2", null) != null;
        if (disc != null) {
            String serial = Ps2Setup.serialOf(disc);
            String game = Ps2Setup.gameOf(serial);
            if (game != null) {
                ps2DiscText.setTextColor(0xFF9BE39B);
                ps2DiscText.setText(disc.getPath() + "\n" + serial);
            } else {
                ps2DiscText.setTextColor(0xFFFF8A80);
                ps2DiscText.setText(disc.getPath() + "\n" + (serial == null ? tr("This is not a PS2 disc, or it cannot be read.")
                        : tr("This disc is ") + serial + tr(", which this app does not know yet (Harry Potter and the Chamber of Secrets, SLES-51192, only).")));
            }
        } else if (picked) {
            ps2DiscText.setTextColor(0xFFFF8A80);
            ps2DiscText.setText(tr("No disc found in the place you chose."));
        } else {
            ps2DiscText.setTextColor(MUTED);
            ps2DiscText.setText(tr("No disc yet. Copy your own disc of the game (an .iso, or a .bin with its .cue, or the unpacked files) into ")
                    + Ps2Setup.defaultDir("hp2").getPath() + tr(", or choose where it is."));
        }
        ps2Note.setText((ps2Prepared() ? tr("The game is ready on this phone. ") : tr("The first time, the game's code is translated and compiled on this phone (some minutes, once). "))
                + tr("Saves: ") + new File(Ps2Setup.defaultDir("hp2"), "saves").getPath());
        if (!ps2Starting) ps2Message.setText("");
        updatePlayLabel();
    }

    private void clearPs2Disc() {
        getSharedPreferences("setup", MODE_PRIVATE).edit().remove(Ps2Setup.PREF_DISC + "hp2").remove(Ps2Setup.PREF_FOLDER + "hp2").apply();
        refreshPs2();
    }

    private void pickPs2Folder() {
        if (needAccessFirst()) return;
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_PS2_FOLDER);
        } catch (RuntimeException e) {
            toast(tr("No folder picker on this phone: copy the disc into ") + Ps2Setup.defaultDir("hp2").getPath() + tr(" instead"));
        }
    }

    private void pickPs2File() {
        if (needAccessFirst()) return;
        try {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*"); // .cue and .bin have no usable type
            startActivityForResult(pick, REQUEST_PS2_DISC);
        } catch (RuntimeException e) {
            toast(tr("No file picker on this phone: copy the disc into ") + Ps2Setup.defaultDir("hp2").getPath() + tr(" instead"));
        }
    }

    /** The answer of the PS2 folder and disc image pickers. */
    private void handlePs2Pick(int request, int resultCode, Intent data) {
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            android.content.SharedPreferences.Editor ed = getSharedPreferences("setup", MODE_PRIVATE).edit();
            if (request == REQUEST_PS2_FOLDER) {
                String path = treeUriToPath(data.getData());
                File picked = path == null ? null : Ps2Setup.resolveDisc(null, path, new File("/nonexistent"));
                if (path == null) {
                    toast(tr("That place can't be read as a folder: pick one on the phone or an SD card"));
                } else if (picked == null) {
                    toast(tr("No disc image or disc files (SYSTEM.CNF) in ") + path);
                } else {
                    ed.putString(Ps2Setup.PREF_FOLDER + "hp2", path).remove(Ps2Setup.PREF_DISC + "hp2").apply();
                }
            } else {
                String id = null;
                try {
                    id = android.provider.DocumentsContract.getDocumentId(data.getData());
                } catch (IllegalArgumentException ignored) {
                    // not a document: handled as "no path" below
                }
                String path = "com.android.externalstorage.documents".equals(data.getData().getAuthority())
                        || "com.android.providers.downloads.documents".equals(data.getData().getAuthority())
                        ? Ps1Setup.documentIdToPath(id, Environment.getExternalStorageDirectory().getPath()) : null;
                if (path == null) {
                    toast(tr("That file can't be read from there: pick it in Internal storage or on an SD card"));
                } else if (!Ps2Setup.isImageName(new File(path).getName())) {
                    toast(tr("That is not a disc image (.iso, .bin with its .cue)"));
                } else {
                    ed.putString(Ps2Setup.PREF_DISC + "hp2", Ps2Setup.normalizePicked(new File(path)).getPath()).apply();
                }
            }
        }
        refreshPs2();
    }

    /** Play on the PS2 tab: checks the disc, then prepares the game on the phone (the first time) or plays it. */
    private void startPs2() {
        if (ps2Starting) return;
        final File disc = ps2Disc();
        if (disc == null) {
            ps2Message.setTextColor(0xFFFF8A80);
            ps2Message.setText(tr("There is no disc to play: choose a folder or an image file above."));
            return;
        }
        final String serial = Ps2Setup.serialOf(disc);
        if (Ps2Setup.gameOf(serial) == null) {
            ps2Message.setTextColor(0xFFFF8A80);
            ps2Message.setText(serial == null ? tr("This is not a PS2 disc, or it cannot be read.")
                    : tr("This disc is ") + serial + tr(", which this app does not know yet."));
            return;
        }
        if (!Ps2Toolchain.present(this)) {
            ps2Message.setTextColor(0xFFFF8A80);
            ps2Message.setText(tr("This build of the app has no PS2 support (the compiler is missing)."));
            return;
        }
        final boolean prepare = !ps2Prepared();
        ps2Message.setTextColor(PARCHMENT);
        ps2Message.setText(prepare ? tr("Preparing the game: it is translated and compiled on this phone, once...") : tr("Starting..."));
        Intent intent = new Intent(SetupActivity.this, Ps2Activity.class);
        intent.putExtra(Ps2Activity.EXTRA_DISC, disc.getPath()).putExtra(Ps2Activity.EXTRA_GAME, "hp2")
                .putExtra(Ps2Activity.EXTRA_PREPARE, prepare)
                .putExtra(Ps2Activity.EXTRA_SCALE, Ps2Setup.clampScale(getSharedPreferences("setup", MODE_PRIVATE).getInt(Ps2Setup.PREF_SCALE, 50)));
        startActivity(intent); // the launcher stays behind: leaving the game (or the end of the preparation) comes back to it
    }

    /** Play on the PS1 tab: finds the disc, checks it (an image the emulator cannot read is converted once, or refused with the reason), and starts the emulator. */
    private void startPs1() {
        if (ps1Starting) return;
        android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
        final String game = ps1Game();
        final String pickedDisc = p.getString(Ps1Setup.PREF_DISC + game, null), pickedFolder = p.getString(Ps1Setup.PREF_FOLDER + game, null);
        final File disc = Ps1Setup.resolveDisc(pickedDisc, pickedFolder, Ps1Setup.defaultDir(game));
        // a self pack carries the disc: it is unpacked the first time, unless the player picked their own
        final boolean unpack = pickedDisc == null && pickedFolder == null && ps1BundlePending(game);
        if (disc == null && !unpack) {
            ps1Message.setTextColor(0xFFFF8A80);
            ps1Message.setText(tr("There is no disc to play: choose a folder or an image file above."));
            return;
        }
        final int scale = Ps1Setup.clampScale(p.getInt(Ps1Setup.PREF_SCALE, 2));
        final String bios = p.getString(Ps1Setup.PREF_BIOS, null);
        ps1Starting = true;
        ps1Message.setTextColor(PARCHMENT);
        ps1Message.setText(unpack ? tr("Unpacking the game from the app (the first time only)...")
                : Ps1DiscCheck.needsConversion(disc) ? tr("Converting the disc image for the emulator (once)...") : tr("Starting..."));
        if (unpack) {
            status.setVisibility(android.view.View.VISIBLE); // the progress of the unpacking (installBundle) is shown there
            bar.setVisibility(android.view.View.VISIBLE);
        }
        new Thread(new Runnable() {
            public void run() {
                File source = disc;
                String error = null;
                if (unpack) {
                    installBundle(ps1Bundle(game), Ps1Setup.defaultDir(game), tr("Unpacking the PS1 game "), tr("Unpacking the PS1 game failed: "));
                    source = Ps1Setup.resolveDisc(pickedDisc, pickedFolder, Ps1Setup.defaultDir(game));
                    if (source == null) error = tr("the game could not be unpacked");
                }
                File toPlay = source;
                if (error == null) {
                    try {
                        toPlay = Ps1DiscCheck.prepare(source, new File(Ps1Setup.defaultDir(game), "disc"));
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "the PS1 disc " + source + ": " + e);
                        error = tr(String.valueOf(e.getMessage())) + "\n" + source.getPath();
                    }
                }
                final File image = toPlay;
                final String failure = error;
                ui.post(new Runnable() {
                    public void run() {
                        ps1Starting = false;
                        if (unpack) {
                            status.setVisibility(android.view.View.GONE);
                            bar.setVisibility(android.view.View.GONE);
                        }
                        if (failure != null) {
                            ps1Message.setTextColor(0xFFFF8A80);
                            ps1Message.setText(tr("The disc image can't be used: ") + failure);
                            return;
                        }
                        ps1Message.setText("");
                        Intent intent = new Intent(SetupActivity.this, Ps1Activity.class);
                        intent.putExtra(Ps1Activity.EXTRA_DISC, image.getPath()).putExtra(Ps1Activity.EXTRA_GAME, game)
                                .putExtra(Ps1Activity.EXTRA_SCALE, scale)
                                .putExtra(Ps1Activity.EXTRA_RENDERER, Ps1Setup.renderer(getSharedPreferences("setup", MODE_PRIVATE).getString(Ps1Setup.PREF_RENDERER, null)));
                        if (bios != null) intent.putExtra(Ps1Activity.EXTRA_BIOS, bios);
                        startActivity(intent); // the launcher stays behind: leaving the game comes back to it
                    }
                });
            }
        }).start();
    }

    // ---- HP2's saved games: six slots with a picture, or a new game --------------------------------------------------

    /** The HP2 folder, or null (looked for the way the launcher does). */
    private File hp2Folder() {
        return locateGame("hp2");
    }

    /** A game's folder: the one the player picked (Game folders), else the default place (a self pack unpacks there); null if neither has the game. */
    private File locateGame(String game) {
        String picked = getSharedPreferences("setup", MODE_PRIVATE).getString(dirKey(game), null);
        File found = picked != null ? findGameFor(game, new File(picked), 2) : null;
        if (found == null) {
            found = findGameFor(game, new File(defaultDir(game)), 2);
        }
        return found;
    }

    /** The folder the saves are in: Save (the ini's SavePath ../Save) or save (a Windows copy), whichever exists. */
    private static File saveFolder(File game) {
        return SaveSets.saveFolder(game);
    }

    private static final class SlotInfo {
        boolean exists;
        String map = "";
        long time;
    }

    private SlotInfo[] readSlots() {
        SlotInfo[] slots = new SlotInfo[6];
        File game = hp2Folder();
        File folder = game != null ? saveFolder(game) : null;
        File[] files = folder != null ? folder.listFiles() : null;
        for (int i = 0; i < 6; i++) {
            slots[i] = new SlotInfo();
            if (files == null) {
                continue;
            }
            for (File f : files) {
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                if (n.startsWith("save" + i + ".") && f.length() > 0) {
                    slots[i].exists = true;
                }
            }
            if (slots[i].exists) {
                String info = readSmallFile(new File(folder, "Slot" + i + ".txt"));
                if (info != null) {
                    String[] lines = info.split("\n");
                    slots[i].map = lines.length > 0 ? lines[0].trim() : "";
                    try {
                        slots[i].time = lines.length > 1 ? Long.parseLong(lines[1].trim()) : 0;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return slots;
    }

    /** The level picture the original game ships (System/Thumbnails/<map>.bmp), or null. */
    private android.graphics.Bitmap thumbnail(File game, String map) {
        if (game == null || map == null || map.isEmpty()) {
            return null;
        }
        String base = map.endsWith(".unr") ? map.substring(0, map.length() - 4) : map;
        File thumbs = findIgnoringCase(new File(game, "System"), "Thumbnails");
        if (thumbs == null) {
            return null;
        }
        File file = findIgnoringCase(thumbs, base + ".bmp");
        return file != null ? android.graphics.BitmapFactory.decodeFile(file.getPath()) : null;
    }

    /** The slots row: New game, then slots 1..6 (a game's own picture and level, or tr("Empty")). */
    private void refreshSlots() {
        if (slotsBox == null) {
            return;
        }
        boolean two = isHp2();
        slotsBox.setVisibility(two ? android.view.View.VISIBLE : android.view.View.GONE);
        if (!two) {
            slotsShownStart = null;
            updatePlayLabel();
            return;
        }
        SlotInfo[] slots = readSlots();
        File game = hp2Folder();
        android.content.SharedPreferences prefs = getSharedPreferences("setup", MODE_PRIVATE);
        String start = prefs.getString(PREF_START, null);
        // the newest save is the default; without one, a new game
        int newest = -1;
        for (int i = 0; i < 6; i++) {
            if (slots[i].exists && (newest < 0 || slots[i].time > slots[newest].time)) {
                newest = i;
            }
        }
        boolean valid = "new".equals(start);
        if (start != null && start.startsWith("load:")) {
            try {
                int n = Integer.parseInt(start.substring(5));
                valid = n >= 0 && n < 6 && slots[n].exists;
            } catch (NumberFormatException ignored) {
            }
        }
        if (!valid) {
            start = newest >= 0 ? "load:" + newest : "new";
            prefs.edit().putString(PREF_START, start).apply();
        }

        // the button for the selected saved game
        if (start.startsWith("load:")) {
            deleteSave.setText(tr("Delete the saved game in slot ") + (Integer.parseInt(start.substring(5)) + 1));
            deleteSave.setVisibility(android.view.View.VISIBLE);
        } else {
            deleteSave.setVisibility(android.view.View.GONE);
        }

        slotsRow.removeAllViews();
        selectedSlot = null;
        slotsRow.addView(slotCard(tr("New game"), tr("Start from the beginning"), null, "new", start.equals("new")));
        for (int i = 0; i < 6; i++) {
            String title = tr("Slot ") + (i + 1);
            String sub;
            android.graphics.Bitmap pic = null;
            if (slots[i].exists) {
                sub = slots[i].map.isEmpty() ? tr("Saved game") : slots[i].map;
                if (slots[i].time > 0) {
                    sub += "\n" + android.text.format.DateFormat.format("d MMM, HH:mm", slots[i].time * 1000L);
                }
                pic = thumbnail(game, slots[i].map);
            } else {
                sub = tr("Empty");
            }
            slotsRow.addView(slotCard(title, sub, pic, slots[i].exists ? "load:" + i : null, start.equals("load:" + i)));
        }
        // the row coming into view (HP2 picked) has its cards come in one after the other; a slot just picked pops into place
        if (slotsShownStart == null) {
            LauncherMotion.cascade(slotsRow, 18, 45);
        } else if (!start.equals(slotsShownStart) && selectedSlot != null) {
            LauncherMotion.pop(selectedSlot);
        }
        slotsShownStart = start;
        updatePlayLabel();
    }

    private String slotsShownStart;              // the choice the slots row shows (null: the row is not shown)
    private android.view.View selectedSlot;      // its card

    /** Asks, then deletes the selected saved game: its Save<N> file and the slot's info (Slot<N>.txt) in the save folder. */
    private void askDeleteSave() {
        String start = getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_START, "new");
        if (!start.startsWith("load:")) {
            return;
        }
        final int slot;
        try {
            slot = Integer.parseInt(start.substring(5));
        } catch (NumberFormatException e) {
            return;
        }
        showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("Delete the saved game?"))
                .setMessage(tr("Slot ") + (slot + 1) + tr(" of Harry Potter 2 will be deleted for good."))
                .setPositiveButton(tr("Delete"), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        deleteSlot(slot);
                        getSharedPreferences("setup", MODE_PRIVATE).edit().remove(PREF_START).apply(); // the newest save, or a new game
                        refreshSlots();
                    }
                })
                .setNegativeButton(tr("Cancel"), null)
                .create()).getButton(android.app.AlertDialog.BUTTON_NEGATIVE).requestFocus(); // a gamepad's A must not delete
    }

    private void deleteSlot(int slot) {
        File game = hp2Folder();
        File folder = game != null ? saveFolder(game) : null;
        File[] files = folder != null ? folder.listFiles() : null;
        if (files == null) {
            return;
        }
        for (File f : files) {
            String n = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (n.startsWith("save" + slot + ".") || n.equals("slot" + slot + ".txt")) {
                if (!f.delete()) {
                    android.util.Log.e("flipendo", "could not delete " + f);
                }
            }
        }
    }

    /** One card of the row: a picture (or a dark box), the title and a line under it. `value` null: not selectable. */
    private android.view.View slotCard(String title, String sub, android.graphics.Bitmap pic, final String value, boolean selected) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(6), dp(6), dp(6), dp(8));
        if (value == null) {
            // an empty slot: only a dashed outline
            android.graphics.drawable.GradientDrawable empty = rounded(0x00000000, 14, 0);
            empty.setStroke(dp(1), 0x47F1E6CC, dp(4), dp(3));
            c.setBackground(empty);
        } else {
            c.setBackground(roundedFocus(selected ? 0x29E8C15A : 0x66070918, 14, selected ? GOLD : 0x26F1E6CC));
        }
        android.widget.ImageView image = new android.widget.ImageView(this);
        image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        android.graphics.drawable.GradientDrawable well = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0xFF1A1F45, 0xFF0A0C20 });
        well.setCornerRadius(dp(10));
        image.setBackground(well);
        image.setClipToOutline(true);
        if (pic != null) {
            image.setImageBitmap(pic);
        } else if ("new".equals(value)) {
            // a new game: a gold spark in the picture's place
            image.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            image.setImageDrawable(new LauncherArt.Glyph(LauncherArt.Glyph.SPARK, GOLD, dp(22)));
        }
        c.addView(image, new LinearLayout.LayoutParams(dp(112), dp(63)));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(selected ? GOLD : PARCHMENT);
        t.setTextSize(13);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(6);
        c.addView(t, tlp);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(INK_MUTED);
        s.setTextSize(11);
        s.setMaxLines(3);
        c.addView(s, new LinearLayout.LayoutParams(dp(112), LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        c.setLayoutParams(lp);
        c.setAlpha(value == null ? 0.5f : 1f);
        if (selected) selectedSlot = c;
        if (value != null) {
            pressable(c);
            c.setFocusable(true);
            c.setOnClickListener(new android.view.View.OnClickListener() {
                public void onClick(android.view.View v) {
                    getSharedPreferences("setup", MODE_PRIVATE).edit().putString(PREF_START, value).apply();
                    refreshSlots();
                }
            });
        }
        return c;
    }

    /** What Play does in HP2, for HP2::OpenStartMenu: "load N" or "new N" (N: the slot, 0..5). Removed for HP1. */
    private void writeStartFile() {
        File file = startFile();
        if (!isHp2()) {
            file.delete();
            return;
        }
        String start = getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_START, "new");
        String line;
        if (start.startsWith("load:")) {
            line = "load " + start.substring(5);
        } else {
            // a new game goes to the first empty slot (the first one when all six are used)
            SlotInfo[] slots = readSlots();
            int slot = 0;
            for (int i = 0; i < 6; i++) {
                if (!slots[i].exists) {
                    slot = i;
                    break;
                }
            }
            line = "new " + slot;
        }
        try {
            new File(AppPaths.config()).mkdirs();
            writeSmallFile(file, line);
        } catch (IOException e) {
            android.util.Log.e("flipendo", "could not write the start choice: " + e);
        }
    }

    /** One half of the renderer control (a gamepad moves between the halves and A picks one). */
    private TextView segment(String text, final String value) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundedFocus(0x00000000, 12, 0)); // the gold is the switch's (rendererSwitch)
        b.setFocusable(true);
        b.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { chooseRenderer(value); }
        });
        b.setOnFocusChangeListener(new android.view.View.OnFocusChangeListener() {
            public void onFocusChange(android.view.View v, boolean focused) { showRenderer(); }
        });
        return b;
    }

    private void stylePlay() {
        if (!(play.getBackground() instanceof LauncherArt.Gold)) {
            play.setBackground(new LauncherArt.Gold(dp(1), 26)); // draws the gamepad's focus ring itself
        }
    }

    static final String PREF_KEEP = "keepRenderer";       // tr("Remember my choice")
    static final String PREF_RESTORE = "restoreRenderer"; // a one-launch choice is in the file: what to put back ("" = none)
    private android.widget.CheckBox remember;
    private boolean restored;

    /** PREF_RESTORE of a game: HP3 has a renderer choice of its own (FlipendoActivity.RENDERER_FILE_HP3). */
    static String restoreKey(boolean hp3) {
        return hp3 ? PREF_RESTORE + "Hp3" : PREF_RESTORE;
    }

    /** The renderer choice file of the game picked here. */
    private File rendererFile() {
        return AppPaths.configFile(FlipendoActivity.rendererFile(isHp3()));
    }

    /** A normal launch after a one-launch choice puts the renderer from before it back. A restart from inside the game
     *  (language, mod, renderer switch, the OpenGL ES fallback) is the same session and keeps it. */
    private void restoreRenderer() {
        android.content.SharedPreferences prefs = getSharedPreferences("setup", MODE_PRIVATE);
        if (restored || getIntent().getBooleanExtra("restart", false)) {
            return;
        }
        restored = true;
        for (boolean hp3 : new boolean[] { false, true }) {
            String key = restoreKey(hp3);
            if (!prefs.contains(key)) {
                continue;
            }
            String previous = prefs.getString(key, "");
            File file = AppPaths.configFile(FlipendoActivity.rendererFile(hp3));
            try {
                if (previous.isEmpty()) {
                    file.delete();
                } else {
                    writeSmallFile(file, previous);
                }
                prefs.edit().remove(key).apply();
            } catch (IOException e) {
                android.util.Log.e("flipendo", "could not put the renderer back: " + e);
            }
        }
    }

    static final String PREF_MOVEMENT = "movementMod"; // "off": the original controls; anything else: the updated movement (the default)

    /** Whether the updated movement (the first mod this APK carries or has imported) is wanted rather than the original controls. */
    static boolean movementWanted(android.content.Context context) {
        return !"off".equals(context.getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_MOVEMENT, "on"));
    }

    /** A half of the Controls switch. */
    private TextView movementPill(String text, final boolean updated) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundedFocus(0x00000000, 12, 0)); // the gold is the switch's (movementSwitch)
        b.setFocusable(true);
        b.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                getSharedPreferences("setup", MODE_PRIVATE).edit().putString(PREF_MOVEMENT, updated ? "on" : "off").apply();
                showMovement();
            }
        });
        return b;
    }

    private void showMovement() {
        if (movementSwitch == null) {
            return;
        }
        boolean updated = movementWanted(this);
        movementSwitch.choose(updated ? 1 : 0);
        stylePill(updatedPill, updated);
        stylePill(originalPill, !updated);
    }

    private void showRenderer() {
        if (glPill == null) {
            return;
        }
        String r = readSmallFile(rendererFile());
        // SurrealEngine: OpenGL ES unless Vulkan was picked (android_main.cpp); HP3: Vulkan unless OpenGL ES was
        boolean gl = isHp3() ? "opengl".equals(r) : !"vulkan".equals(r);
        glPill.setText("opengl-auto".equals(r) ? "OpenGL ES (auto)" : "OpenGL ES");
        rendererSwitch.choose(gl ? 0 : 1);
        stylePill(vulkanPill, !gl);
        stylePill(glPill, gl);
    }

    /** A half of a renderer switch: bold while chosen. The switch draws the gold under it and tints its text (LauncherMotion.Switch). */
    private void stylePill(TextView b, boolean selected) {
        b.setTypeface(android.graphics.Typeface.DEFAULT, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    }

    private void chooseRenderer(String value) {
        File file = rendererFile();
        String key = restoreKey(isHp3());
        android.content.SharedPreferences prefs = getSharedPreferences("setup", MODE_PRIVATE);
        if (!remember.isChecked() && !prefs.contains(key)) {
            // for this launch only: keep what to put back on the next one
            String previous = readSmallFile(file);
            prefs.edit().putString(key, previous != null ? previous : "").apply();
        }
        try {
            new File(AppPaths.config()).mkdirs();
            writeSmallFile(file, value);
        } catch (IOException e) {
            android.util.Log.e("flipendo", "could not keep the renderer choice: " + e);
        }
        showRenderer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppPaths.refresh(); // an old game folder at the storage root counts while "All files access" is granted
        restoreRenderer();
        showRenderer();
        refreshSlots();
        if (isPs2()) {
            refreshPs2(); // back from the PS2 game or its preparation: Play says what comes next
        }
        if (splashUntil == Long.MAX_VALUE) {
            splashUntil = android.os.SystemClock.uptimeMillis() + 800; // back from the channel
            tryStart();
        }
        // "All files access" was just allowed: the old game folders at the storage root can be read now, so the game is looked
        // for again by itself (no Check again, no picking the folder by hand)
        boolean access = hasStorageAccess(this);
        boolean gained = started && access && !hadAccess;
        hadAccess = access;
        if (gained) {
            if (inFolderSettings) {
                foldersChanged = true;
                showFolderSettings();
            } else if (pcBegun && (gameMissing || inProblemCard)) {
                backToStart();
            }
        }
        if (started) {
            return;
        }
        started = true;
        String problem = previousProblem();
        if (problem != null) {
            showProblem(problem);
        } else {
            begin();
        }
    }

    /**
     * Asks for the access to the phone's storage, for a game folder at its root (an old install, or a folder the player picks): the
     * games' own folder (AppPaths.base) needs none, so this is never asked on a fresh install. The result comes back to onResume.
     */
    void requestStorageAccess() {
        if (hasStorageAccess(this)) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            status.setText(tr("Allow \"All files access\" for Flipendo, then come back."));
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException e) {
                // an Android TV often has no per-app page: the general list, and if even that is missing, the way to grant it by hand
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (RuntimeException e2) {
                    status.setText("This device has no \"All files access\" screen. Allow it from a computer: adb shell appops set "
                            + getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
                }
            }
        } else {
            // Android 10: no "All files access" (isExternalStorageManager is Android 11; calling it crashed the app at
            // once, POCO X3): the storage permission, with the legacy whole-storage view from the manifest
            status.setText(tr("Allow access to the phone's storage for Flipendo: it reads the game from there."));
            requestPermissions(new String[] { android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE }, REQUEST_STORAGE);
        }
    }

    private static final int REQUEST_STORAGE = 8;
    private boolean hadAccess;       // the storage access as of the last onResume: gaining it looks for the games again
    private boolean oldFolderAsked;  // the "there is an older game folder" card was shown by itself once already

    /** Whether the app may read and write the game folder: "All files access" (Android 11+), the storage permission on 10. */
    static boolean hasStorageAccess(android.content.Context context) {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager();
        }
        return context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE) {
            if (hasStorageAccess(this)) {
                onResume(); // go on as if the player had come back from the settings
            } else {
                status.setText(tr("Flipendo needs access to the phone's storage to read a game from there."));
            }
        }
    }

    private int beginRun; // counts the searches for the game: what a search finds counts only while no newer one has started

    /** Unpacks the game data if this APK carries it, then starts the game. */
    private void begin() {
        if (isPs1() || isPs2()) {
            // The PS1 and PS2 games need no PC files: the PC game is looked for when the PC tab is opened.
            pcBegun = false;
            applyPlatform();
            return;
        }
        pcBegun = true;
        incompleteDir = null;
        gameMissing = false;
        final int run = ++beginRun;
        new Thread(new Runnable() {
            public void run() {
                // a folder with only Game.exe picked under the HP1 key (an early build) belongs to HP2
                {
                    android.content.SharedPreferences p = getSharedPreferences("setup", MODE_PRIVATE);
                    String old = p.getString(PREF_GAME_DIR, null);
                    if (old != null && findGameFor(false, new File(old), 2) == null && findGameFor(true, new File(old), 2) != null) {
                        p.edit().putString(PREF_GAME_DIR_HP2, old).remove(PREF_GAME_DIR).apply();
                    }
                }
                // The two games are independent: only the chosen one's files are touched, and the other may be missing altogether.
                // the config folder also holds the port's own files (log, renderer choice) for all games, so it has to exist.
                new File(AppPaths.config()).mkdirs();
                // every game's folder is there to copy into, with its right name
                for (String g : new String[] { "hp1", "hp2", "hp3" }) new File(AppPaths.gameDir(g)).mkdirs();
                final String chosen = chosenGame();
                final boolean hp1 = "hp1".equals(chosen), hp2 = "hp2".equals(chosen);
                boolean text = false;
                if (hp1) {
                    text = languageHasText(SetupActivity.this, chosenLanguage(SetupActivity.this));
                    if (!text) {
                        // before a self pack puts its editions' files in: the originals the translation replaced go back first
                        try {
                            removeTextTranslation(new File(AppPaths.gameDir("hp1")));
                        } catch (IOException e) {
                            android.util.Log.e("flipendo", "removing the text translation failed: " + e);
                        }
                    }
                    installGameData();
                } else if (hp2) {
                    installHp2Data();
                } else {
                    installBundle(HP3_BUNDLE, new File(AppPaths.gameDir("hp3")), tr("Installing Harry Potter 3 "), tr("Installing Harry Potter 3 failed: "));
                }
                // the folder the player picked, else the default place (a self pack unpacks there)
                File found = locateGame(chosen);
                final File half = found;
                final List<String> lacking = found != null && (hp1 || hp2) ? GameFiles.prepare(found, hp2) : new ArrayList<String>();
                if (!lacking.isEmpty()) {
                    android.util.Log.e("flipendo", "the game in " + found + " lacks " + lacking);
                    ui.post(new Runnable() {
                        public void run() {
                            if (run != beginRun) return; // another game was chosen meanwhile
                            incompleteDir = half;
                            incompleteFiles = lacking;
                            gameMissing = true;
                            missingPicked = null;
                            gameReady = false;
                            applyPlatform();
                            showIncomplete();
                        }
                    });
                    return;
                }
                final String picked = getSharedPreferences("setup", MODE_PRIVATE).getString(gameDirKey(), null);
                // HP2: the language chosen in the launcher's game card (Settings > Game folders), then the language's files go in
                if (found != null && hp2) {
                    try {
                        applyHp2Language(found);
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "the HP2 texts failed: " + e);
                    }
                }
                // HP3: the phone ini (HP3's own Default.ini with the Android drivers), made once
                if (found != null && "hp3".equals(chosen)) {
                    try {
                        Hp3Setup.prepareIni(found);
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "the HP3 ini failed: " + e);
                    }
                    try {
                        applyHp3Language(found);
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "the HP3 language failed: " + e);
                    }
                }
                // the translation, dubbing and movement mod are HP1's
                if (found != null && hp1) {
                    try {
                        if (text) {
                            applyTextTranslation(found, chosenLanguage(SetupActivity.this));
                        } else {
                            removeTextTranslation(found);
                        }
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "the text translation failed: " + e);
                    }
                    applyAddonLanguage(found, chosenLanguage(SetupActivity.this));
                    try {
                        applyVoice(found, VOICE_LANG.equals(chosenLanguage(SetupActivity.this)));
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "the dubbing failed: " + e);
                    }
                    // the mod to have: the in-game wish (the Devil's Snare prompt asks for "none" once), else the movement mod, which is on
                    // by default (the first one this APK carries or has imported; none if there is none)
                    File modWish = AppPaths.configFile(MOD_WANT);
                    String modWanted = readSmallFile(modWish);
                    if (modWanted == null || modWanted.isEmpty()) {
                        List<String[]> available = readMods(SetupActivity.this);
                        modWanted = !available.isEmpty() ? (movementWanted(SetupActivity.this) ? available.get(0)[0] : "none")
                                : readSmallFile(new File(found, MOD_MARKER));
                    }
                    String modProblem = null;
                    try {
                        String saveProblem = applyMod(found, modWanted, new byte[1 << 20]);
                        if (saveProblem != null) {
                            modProblem = tr("The controls are switched, but the saved games could not be moved: ") + saveProblem;
                        }
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "switching the mod failed: " + e);
                        modProblem = tr("The controls could not be switched: ") + e.getMessage();
                    }
                    if (modProblem != null) {
                        say(modProblem, 0, 1);
                        try {
                            Thread.sleep(6000);
                        } catch (InterruptedException ignored) {
                        }
                    }
                    modWish.delete();
                    // texture packs go into the folder in use (the Russian menu art with a Russian language)
                    try {
                        applyTexturePacks(found, chosenLanguage(SetupActivity.this).startsWith("ru"), hdTexturesWanted(SetupActivity.this));
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "the texture packs failed: " + e);
                        say(e.getMessage() != null ? e.getMessage() : tr("HD textures"), 0, 1);
                        try {
                            Thread.sleep(6000);
                        } catch (InterruptedException ignored) {
                        }
                    }
                }
                // the text and sound packs the player chose for this game (Settings > Game folders), over whatever the language machinery put in
                if (found != null) {
                    applyChosenPacks(found, chosen);
                }
                // the game's pictures (thumbnails, save snaps, textures) stay out of the phone's gallery
                if (found != null) {
                    try {
                        File nomedia = new File(found, ".nomedia");
                        if (!nomedia.exists()) {
                            nomedia.createNewFile();
                        }
                    } catch (IOException e) {
                        android.util.Log.e("flipendo", "could not make .nomedia: " + e);
                    }
                }
                final File game = found;
                ui.post(new Runnable() {
                    public void run() {
                        if (run != beginRun) return; // another game was chosen meanwhile
                        if (game == null) {
                            // The menu stays usable (other games, the PS1 tab, the folder settings): the missing files are said
                            // in place, and Play turns into "Add game files", which opens the card that explains it.
                            gameMissing = true;
                            missingPicked = picked;
                            gameReady = false;
                            applyPlatform();
                            // an update from a version that played from /sdcard/Flipendo...: the folder is there but cannot be
                            // read yet, so the card that offers "Allow access" comes up by itself, once
                            if (!oldFolderAsked && !inFolderSettings && AppPaths.legacyNeedsAccess(chosen)) {
                                oldFolderAsked = true;
                                showMissingGame();
                            }
                            return;
                        }
                        gameMissing = false;
                        gameDir = game.getPath();
                        gameReady = true;
                        tryStart();
                    }
                });
            }
        }).start();
    }

    private final Runnable launch = new Runnable() {
        public void run() {
            tryStart();
        }
    };

    /** Starts the game once its data is ready: on Play, or by itself after a restart from inside the game (a language, renderer
     *  or mod switch, the fallback to OpenGL ES), once the splash has been up long enough (not while the channel link is open). */
    private void tryStart() {
        ui.removeCallbacks(launch);
        if (!gameReady || isFinishing() || splashUntil == Long.MAX_VALUE) {
            return;
        }
        if (!getIntent().getBooleanExtra("restart", false) && !playPressed) {
            bar.setVisibility(android.view.View.GONE);
            status.setText("");
            status.setVisibility(android.view.View.GONE);
            updatePlayLabel(); // it may still say what the last search, or the last game, left there ("Add game files")
            play.setVisibility(android.view.View.VISIBLE);
            if (getCurrentFocus() == null) play.requestFocus(); // a gamepad's A presses it (but never pull the pad away from what it is on)
            return;
        }
        long left = splashUntil - android.os.SystemClock.uptimeMillis();
        if (left > 0) {
            ui.postDelayed(launch, left);
            return;
        }
        // a restart from inside the game keeps the start choice, except a switch to the other game: HP2 needs its own (load a slot or begin)
        if (!getIntent().getBooleanExtra("restart", false) || getIntent().hasExtra("game")) {
            writeStartFile();
        }
        gameReady = false;
        Intent intent;
        if (isHp3()) {
            // HP3 runs on its own engine (flipendo-droid-2004) in its own process, straight into the game
            intent = new Intent().setClassName(this, HP3_ACTIVITY);
            intent.putExtra(HP3_EXTRA_DATA_ROOT, gameDir).putExtra(HP3_EXTRA_HP3, true);
        } else {
            intent = new Intent(this, FlipendoActivity.class);
            if (gameDir != null) {
                intent.putExtra(EXTRA_GAME_DIR, gameDir);
            }
        }
        startActivity(intent);
        finish();
    }

    /** Which game the launcher starts: "hp1" (default), "hp2" or "hp3". Each has its own game folder (a pref and a default place). */
    static final String PREF_GAME = "game";
    static final String PREF_GAME_DIR_HP2 = "gameDir.hp2";
    static final String PREF_GAME_DIR_HP3 = "gameDir.hp3";
    // HP3's engine (flipendo-droid-2004): its activity and the intent extras it reads
    static final String HP3_ACTIVITY = "com.ut2004.android.GameActivity";
    static final String HP3_EXTRA_DATA_ROOT = "com.ut2004.android.DATA_ROOT";
    static final String HP3_EXTRA_HP3 = "com.ut2004.android.HP3";

    /** Whether this APK carries Harry Potter 3's engine (a build without its libraries has no GameActivity). */
    private static boolean hp3Present() {
        try {
            Class.forName("com.ut2004.android.GameActivity", false, SetupActivity.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The chosen game: "hp1", "hp2" or "hp3" (anything else is HP1; HP3 only when this APK carries its engine). */
    private String chosenGame() {
        String game = getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_GAME, "hp1");
        return "hp2".equals(game) || ("hp3".equals(game) && hp3Present()) ? game : "hp1";
    }

    private boolean isHp2() {
        return "hp2".equals(chosenGame());
    }

    private boolean isHp3() {
        return "hp3".equals(chosenGame());
    }

    /** The pref that holds the folder the player picked for a game. */
    static String dirKey(String game) {
        return pick(game, PREF_GAME_DIR, PREF_GAME_DIR_HP2, PREF_GAME_DIR_HP3);
    }

    /** A game's default folder (a self pack unpacks there). */
    static String defaultDir(String game) {
        return AppPaths.gameDir(game);
    }

    /** The file a game folder is recognised by, in its System folder. */
    static String exeName(String game) {
        return pick(game, "HP.exe", "Game.exe", Hp3Setup.EXE);
    }

    /** A folder with the game: HP3's by Hp3Setup, HP1's and HP2's as findGameFor(boolean) looks. */
    static File findGameFor(String game, File dir, int depth) {
        return "hp3".equals(game) ? Hp3Setup.findGame(dir, depth) : findGameFor("hp2".equals(game), dir, depth);
    }

    /** The pref that holds the folder the player picked for the chosen game. */
    private String gameDirKey() {
        return dirKey(chosenGame());
    }

    /** A folder with the chosen game (HP2 or HP1), by its program or its script packages (GameFiles.isGame). */
    static File findGameFor(boolean hp2, File dir, int depth) {
        return GameFiles.find(hp2, dir, depth);
    }

    /** HP2's own Russian text files, shipped with the Russian edition in a harry2 folder beside System (Core.rus, Engine.rus,
     *  Game.rus, HpDialog.rus, HpMenu.rus, Startup.rus...). The game's ini says Language=rus, so with the files in System it
     *  reads them instead of the .int texts. Put in for a Russian language choice, taken out for any other; HP1's translation,
     *  dubbing and mod (the rest of the language machinery) are not used for HP2. */
    /**
     * The game's text language in its ini files (Engine.Engine Language=): rus for the Russian choice; for English the .usa texts
     * (HpDialog.usa, HpMenu.usa...) when the folder has them, which is the case in the Russian edition whose .int files are
     * Russian; else int. Without it an English choice on that edition read the Russian .int texts and showed no subtitles.
     */
    private void setHp2IniLanguage(File system, boolean russian) {
        String value = russian ? "rus" : (findIgnoringCase(system, "HpDialog.usa").isFile() ? "usa" : "int");
        writeIniLanguage(system, value, "default.ini", "SE-Game.ini");
    }

    private void applyHp2Language(File game) throws IOException {
        File pack = findIgnoringCase(game, "harry2");
        File system = systemDir(game);
        String code = chosenHp2Language(game);
        boolean edition = new File(new File(game, HP2_EDITIONS), code).isDirectory();
        boolean russian = edition || "rutext".equals(code);
        // an edition of the game (its own voices and texts): installed over the base game, the previous one taken out first
        applyHp2Edition(game, edition ? code : null);
        // the Russian texts (the .int files of that edition are UTF-16, the harry2 .rus Windows-1251) need the Cyrillic glyphs
        File textMarker = new File(game, TEXT_MARKER);
        if (russian) {
            writeSmallFile(textMarker, "hp2-rus");
        } else {
            textMarker.delete();
        }
        if (system != null) {
            setHp2IniLanguage(system, russian);
        }
        // our own translation of the game's texts (tools/texts, assets/text/hp2): over the game's English files, the originals kept
        if (code.startsWith(TEXT_PREFIX) && system != null) {
            applyTextTranslation(game, code, "hp2", findIgnoringCase(system, "HpDialog.usa").isFile() ? "usa" : "int");
            return;
        }
        removeTextTranslation(game);
        if (edition || pack == null || !pack.isDirectory() || system == null) {
            return;
        }
        File[] files = pack.listFiles();
        if (files == null) {
            return;
        }
        byte[] buffer = new byte[1 << 16];
        for (File f : files) {
            String name = f.getName();
            // the text packs only: the DLLs and default.ini of that folder are for the Windows game
            if (!f.isFile() || !name.toLowerCase(java.util.Locale.ROOT).endsWith(".rus") || name.equalsIgnoreCase("SAPFont.rus")) {
                continue;
            }
            File target = new File(system, name);
            if (russian) {
                if (!target.isFile() || target.length() != f.length()) {
                    java.io.InputStream in = new java.io.FileInputStream(f);
                    java.io.OutputStream out = new java.io.FileOutputStream(target);
                    try {
                        int n;
                        while ((n = in.read(buffer)) > 0) {
                            out.write(buffer, 0, n);
                        }
                    } finally {
                        in.close();
                        out.close();
                    }
                }
            } else if (target.isFile()) {
                target.delete();
            }
        }
    }

    // ---- HP2 editions: a Russian release's voices and texts, next to the base game ----
    // An edition is a folder <HP2>/editions/<code>/ holding the files that differ from the base game (Sounds/AllDialog.uax,
    // System/*.rus ...) and edition.txt (its name). A self pack carries them (build-apk.sh --hp2-edition), a light install gets
    // them from a cache zip. Choosing one puts its files over the game, keeping what they replace in .hp2-edition-backup;
    // choosing English or the Russian text only gives the originals back.
    static final String HP2_EDITIONS = "editions";
    static final String HP2_EDITION_MARKER = ".hp2-edition";
    static final String HP2_EDITION_BACKUP = ".hp2-edition-backup";

    /** The languages an HP2 folder offers: English, the Russian text (harry2 folder), and each edition. */
    static List<String[]> readHp2Languages(File game) {
        List<String[]> out = new ArrayList<>();
        out.add(new String[] { "en", "English" });
        File pack = findIgnoringCase(game, "harry2");
        File[] packFiles = pack.isDirectory() ? pack.listFiles() : null;
        if (packFiles != null) {
            for (File f : packFiles) {
                if (f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".rus")) {
                    out.add(new String[] { "rutext", "Русский (текст)" });
                    break;
                }
            }
        }
        if (assetContext != null) {
            for (String code : textCodes(assetContext, "hp2")) {
                out.add(new String[] { TEXT_PREFIX + code, textLabel(code) });
            }
        }
        File[] editions = new File(game, HP2_EDITIONS).listFiles();
        if (editions != null) {
            java.util.Arrays.sort(editions);
            for (File e : editions) {
                if (e.isDirectory()) {
                    String label = readSmallFile(new File(e, "edition.txt"));
                    out.add(new String[] { e.getName(), label != null && !label.isEmpty() ? label : e.getName() });
                }
            }
        }
        return out;
    }

    /** The language chosen for an HP2 folder (CHOSEN_LANG in it); the first time the Russian text when HP1 is set to a Russian one. */
    static String chosenHp2Language(File game) {
        String chosen = readSmallFile(new File(game, CHOSEN_LANG));
        List<String[]> languages = readHp2Languages(game);
        for (String[] l : languages) {
            if (l[0].equals(chosen)) {
                return chosen;
            }
        }
        if (assetContext != null) {
            String own = textOfLauncher(assetContext, "hp2"); // no choice yet: the texts follow the launcher's language
            if (own != null) {
                return own;
            }
        }
        String hp1 = readSmallFile(AppPaths.configFile(CHOSEN_LANG));
        if (hp1 != null && hp1.toLowerCase(java.util.Locale.ROOT).startsWith("ru")) {
            for (String[] l : languages) {
                if (l[0].equals("rutext")) {
                    return "rutext";
                }
            }
        }
        return "en";
    }

    /** Puts the edition's files over the game (null: none, the originals back). */
    private void applyHp2Edition(File game, String code) throws IOException {
        File marker = new File(game, HP2_EDITION_MARKER);
        File backup = new File(game, HP2_EDITION_BACKUP);
        String installed = readSmallFile(marker);
        byte[] buffer = new byte[1 << 20];
        List<String> files = new ArrayList<>();
        if (code != null) {
            listFiles(new File(new File(game, HP2_EDITIONS), code), "", files);
            files.remove("edition.txt");
        }
        // what is installed is checked against the edition's files: a changed or missing one means a fresh install
        boolean current = code != null && code.equals(installed);
        if (current) {
            File source = new File(new File(game, HP2_EDITIONS), code);
            for (String relative : files) {
                if (findSound(game, relative).length() != new File(source, relative).length()) {
                    current = false;
                }
            }
        }
        if (current) {
            return;
        }
        if (installed != null && !installed.isEmpty()) {
            // take the installed edition out: its files go, the originals come back
            List<String> mine = new ArrayList<>();
            listFiles(new File(new File(game, HP2_EDITIONS), installed), "", mine);
            mine.remove("edition.txt");
            for (String relative : mine) {
                findSound(game, relative).delete();
            }
            List<String> originals = new ArrayList<>();
            listFiles(backup, "", originals);
            for (String relative : originals) {
                File target = findSound(game, relative);
                target.getParentFile().mkdirs();
                target.delete();
                new File(backup, relative).renameTo(target);
            }
            deleteTree(backup);
            marker.delete();
        }
        if (code == null) {
            return;
        }
        File source = new File(new File(game, HP2_EDITIONS), code);
        int done = 0;
        for (String relative : files) {
            File target = findSound(game, relative);
            File saved = new File(backup, relative);
            say(tr("Installing the edition ") + (done + 1) + " / " + files.size() + "\n" + relative, done, files.size());
            if (target.exists() && !saved.exists()) {
                saved.getParentFile().mkdirs();
                target.renameTo(saved);
            }
            if (relative.toLowerCase(java.util.Locale.ROOT).startsWith("sounds/alldialog.")) {
                // the base game's spoken dialogue (AllDialog.USA_uax, .RUS_uax ...) is put aside: the edition's own is the one to load
                File sounds = soundsDir(game);
                File[] others = sounds.listFiles();
                if (others != null) {
                    for (File other : others) {
                        String n = other.getName().toLowerCase(java.util.Locale.ROOT);
                        if (n.startsWith("alldialog.") && n.endsWith("_uax")) {
                            File moved = new File(backup, "Sounds/" + other.getName());
                            moved.getParentFile().mkdirs();
                            if (!moved.exists()) {
                                other.renameTo(moved);
                            }
                        }
                    }
                }
            }
            copyFile(new File(source, relative), findSound(game, relative), buffer);
            done++;
        }
        writeSmallFile(marker, code);
    }

    /** Whether the folder is HP2's (and not HP1's). */
    static boolean isHp2Folder(String dir) {
        if (dir == null) {
            return false;
        }
        File d = new File(dir);
        return findGameFor(true, d, 0) != null && findGameFor(false, d, 0) == null;
    }

    /** The folder with HP1 or HP2: the game folder itself, or one or two levels inside it (a copy made one folder too deep). */
    static File findGame(File dir, int depth) {
        if (GameFiles.isGame(false, dir) || GameFiles.isGame(true, dir)) {
            return dir;
        }
        File[] children = depth > 0 ? dir.listFiles() : null;
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory() && !child.getName().startsWith(".")) {
                    File found = findGame(child, depth - 1);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    // The problem screens: a card in the settings panel's style (gold accent, dark card, gold main button). The text scrolls, so a
    // long error never pushes the buttons off a small or landscape screen.
    static final int GOLD = 0xFFE8C15A, CARD = 0xF20C0F2A, MUTED = 0x99FFFFFF; // the cards in the night sky's ink

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Like rounded(), and with a white ring while a remote or gamepad has the focus (a TV has no touch to show what is selected). */
    private android.graphics.drawable.Drawable roundedFocus(int color, float radiusDp, int strokeColor) {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable focused = rounded(color, radiusDp, 0xFFFFFFFF);
        focused.setStroke(dp(2), 0xFFFFFFFF);
        states.addState(new int[] { android.R.attr.state_focused }, focused);
        states.addState(new int[0], rounded(color, radiusDp, strokeColor));
        return states;
    }

    private android.graphics.drawable.GradientDrawable rounded(int color, float radiusDp, int strokeColor) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) {
            d.setStroke(dp(1), strokeColor);
        }
        return d;
    }

    private TextView pill(String label, boolean primary, android.view.View.OnClickListener onClick) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(android.graphics.Typeface.DEFAULT, primary ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        b.setPadding(dp(22), dp(11), dp(22), dp(11));
        b.setTextColor(primary ? LauncherArt.INK_ON_GOLD : PARCHMENT);
        b.setBackground(primary ? new LauncherArt.Gold(dp(1), 24) : roundedFocus(0x14FFFFFF, 24, 0x4DE8C15A));
        b.setOnClickListener(onClick);
        pressable(b);
        return b;
    }

    /** The card of the problem and settings screens, with its header (gold accent, title, the app's name) and a divider. */
    private LinearLayout cardWithHeader(android.widget.FrameLayout screen, String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(CARD, 20, 0x4DE8C15A));
        card.setPadding(dp(24), dp(20), dp(24), dp(18));

        // header: a gold accent and the title, the app's name on the right
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        android.view.View accent = new android.view.View(this);
        accent.setBackground(rounded(GOLD, 2, 0));
        header.addView(accent, new LinearLayout.LayoutParams(dp(4), dp(24)));
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(0xFFFFFFFF);
        titleView.setTextSize(22);
        titleView.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        titleView.setPadding(dp(12), 0, dp(12), 0);
        header.addView(titleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView app = new TextView(this);
        app.setText(tr("Flipendo for Android ") + LogReport.version(this));
        app.setTextColor(MUTED);
        app.setTextSize(13);
        header.addView(app);
        card.addView(header);

        android.view.View divider = new android.view.View(this);
        divider.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dl.topMargin = dp(14);
        dl.bottomMargin = dp(12);
        card.addView(divider, dl);
        return card;
    }

    /** Puts a card on the screen: title, message (scrolls), the main action in gold and a second one. */
    private void showCard(String title, String message, String primaryLabel, android.view.View.OnClickListener primary,
                          String secondaryLabel, android.view.View.OnClickListener secondary) {
        showCard(title, message, primaryLabel, primary, secondaryLabel, secondary, null, null);
    }

    /** The same with a third action (left of the other two). */
    private void showCard(String title, String message, String primaryLabel, android.view.View.OnClickListener primary,
                          String secondaryLabel, android.view.View.OnClickListener secondary,
                          String thirdLabel, android.view.View.OnClickListener third) {
        android.widget.FrameLayout screen = skyScreen();

        LinearLayout card = cardWithHeader(screen, title);

        // the message: takes what is left of the screen and scrolls
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        TextView body = new TextView(this);
        body.setText(message);
        body.setTextColor(0xDDFFFFFF);
        body.setTextSize(15);
        body.setLineSpacing(0, 1.15f);
        body.setTextIsSelectable(true);
        body.setFocusable(false);
        scroll.addView(body);
        scroll.setFocusable(true); // a pad scrolls a long message with the d-pad
        scroll.setBackground(roundedFocus(0x00000000, 12, 0));
        card.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // footer: the channel on the left, the actions on the right
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        TextView channel = new TextView(this);
        channel.setText("t.me/flipendodroid");
        channel.setTextColor(0xFF8CC8FF);
        channel.setTextSize(14);
        channel.setPadding(0, dp(8), dp(8), dp(8));
        channel.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL_URL)));
                } catch (RuntimeException ignored) {
                }
            }
        });
        footer.addView(channel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (thirdLabel != null) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tp.rightMargin = dp(12);
            footer.addView(pill(thirdLabel, false, third), tp);
        }
        if (secondaryLabel != null) {
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sp.rightMargin = dp(12);
            footer.addView(pill(secondaryLabel, false, secondary), sp);
        }
        footer.addView(pill(primaryLabel, true, primary));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fl.topMargin = dp(16);
        card.addView(footer, fl);

        // the card is as tall as its text needs, at most the screen; at most 760 dp wide
        int width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(760));
        android.widget.FrameLayout.LayoutParams cl = new android.widget.FrameLayout.LayoutParams(width,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        cl.setMargins(dp(16), dp(16), dp(16), dp(16));
        screen.addView(card, cl);
        stage.show(screen, true, true);
    }

    /** Back from a problem card to the start screen (progress, then the game). */
    private void backToStart() {
        inProblemCard = false;
        stage.show(startScreen, false, true);
        bar.setVisibility(android.view.View.VISIBLE);
        status.setVisibility(android.view.View.VISIBLE);
        play.setVisibility(android.view.View.GONE);
        status.setText("");
        begin();
    }

    private final android.view.View.OnClickListener sendLogs = new android.view.View.OnClickListener() {
        public void onClick(android.view.View v) {
            LogReport.share(SetupActivity.this);
        }
    };

    // The game folder: found in the default place or picked by the player (a folder anywhere on the phone or an SD card)
    static final String EXTRA_GAME_DIR = "gameDir";
    static final String PREF_GAME_DIR = "gameDir";
    private static final int REQUEST_PICK_FOLDER = 7;
    private String gameDir;

    // ---- Game folders: where each game is, picked separately ----
    private static final int REQUEST_PICK_HP1 = 11, REQUEST_PICK_HP2 = 12, REQUEST_PICK_HP3 = 14;
    private boolean foldersChanged; // a folder was picked or reset: the game is looked for again when the screen closes

    /**
     * A folder or file the player picks anywhere on the phone is turned into a path, which the app can only read with "All files access"
     * (the games' own folder needs none). Asks for it first; true when the player has to come back and pick again.
     */
    private boolean needAccessFirst() {
        if (hasStorageAccess(this)) {
            return false;
        }
        toast(tr("To use a folder somewhere else on the phone, allow \"All files access\" first, then pick it again."));
        requestStorageAccess();
        return true;
    }

    private void pickFolderFor(String game) {
        if (needAccessFirst()) return;
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),
                    "hp3".equals(game) ? REQUEST_PICK_HP3 : "hp2".equals(game) ? REQUEST_PICK_HP2 : REQUEST_PICK_HP1);
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(this, tr("No folder picker on this phone: copy the game to ")
                    + defaultDir(game) + tr(" instead"), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** One game's folder in the settings: its name, where it is (or why not), Choose folder and Use default. */
    private android.view.View folderRow(final String game) {
        final String picked = getSharedPreferences("setup", MODE_PRIVATE).getString(dirKey(game), null);
        String fallback = defaultDir(game);
        File found = locateGame(game);
        final boolean oldFolder = found == null && AppPaths.legacyNeedsAccess(game); // an old folder that cannot be read yet

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setBackground(panel());

        TextView name = new TextView(this);
        name.setTextColor(GOLD);
        name.setTextSize(12);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setLetterSpacing(0.12f);
        name.setText(pick(game, tr("HARRY POTTER 1: PHILOSOPHER'S STONE"), tr("HARRY POTTER 2: CHAMBER OF SECRETS"),
                tr("HARRY POTTER 3: PRISONER OF AZKABAN")));
        row.addView(name);

        TextView where = new TextView(this);
        where.setTextSize(14);
        where.setTextIsSelectable(true);
        where.setFocusable(false); // selecting is for touch; a pad's focus must not stop on text
        where.setLineSpacing(0, 1.1f);
        if (found != null) {
            where.setTextColor(0xFF9BE39B);
            where.setText(found.getPath() + (picked == null || !new File(picked).equals(found) ? tr("  (default place)") : ""));
        } else if (picked != null) {
            where.setTextColor(0xFFFF8A80);
            where.setText(tr("No game in ") + picked + tr(" (looked for System/") + exeName(game) + tr(" there and one or two folders deeper)"));
        } else {
            where.setTextColor(MUTED);
            where.setText(tr("Not found yet. Looked in ") + fallback + "."
                    + (oldFolder ? "\n" + tr("There is an older game folder at ") + AppPaths.legacyGameDir(game)
                    + tr(". To use it, tap Allow access (or copy it into the folder above).") : ""));
        }
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wp.topMargin = dp(6);
        row.addView(where, wp);

        if (found != null) {
            row.addView(packRow(game, GamePacks.TEXT, found), packRowParams());
            row.addView(packRow(game, GamePacks.SOUND, found), packRowParams());
            android.view.View language = languageRow(game, found);
            if (language != null) {
                row.addView(language, packRowParams());
            }
        }

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        TextView choose = pill(tr("Choose folder"), false, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                pickFolderFor(game);
            }
        });
        choose.setTextSize(14);
        choose.setPadding(dp(16), dp(8), dp(16), dp(8));
        buttons.addView(choose);
        if (oldFolder) {
            TextView allow = pill(tr("Allow access"), true, allowAccess); // back from the system page, onResume shows the folder found
            allow.setTextSize(14);
            allow.setPadding(dp(16), dp(8), dp(16), dp(8));
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ap.leftMargin = dp(10);
            buttons.addView(allow, ap);
        }
        if (picked != null) {
            TextView reset = pill(tr("Use default"), false, new android.view.View.OnClickListener() {
                public void onClick(android.view.View v) {
                    getSharedPreferences("setup", MODE_PRIVATE).edit().remove(dirKey(game)).apply();
                    foldersChanged = true;
                    showFolderSettings();
                }
            });
            reset.setTextSize(14);
            reset.setPadding(dp(16), dp(8), dp(16), dp(8));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rp.leftMargin = dp(10);
            buttons.addView(reset, rp);
        }
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(10);
        row.addView(buttons, bp);
        return row;
    }

    // ---- Text and Sound of each game (GamePacks): shown in the folder settings, chosen from the games' own files, packs the
    // player added from a folder or a zip, or the original ----
    private static final int REQUEST_PACK_FOLDER = 41, REQUEST_PACK_ZIP = 42;
    private String packGame, packKind; // what the folder or zip being picked is for

    static String packPref(String game, String kind) {
        return "pack." + kind + "." + game;
    }

    private LinearLayout.LayoutParams packRowParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(8);
        return p;
    }

    private String packKindName(String kind) {
        return GamePacks.TEXT.equals(kind) ? tr("Text") : tr("Sound");
    }

    /**
     * What a game folder uses now for its text or sound: an added pack, else what the older language machinery put there (the
     * Russian translation, an imported dubbing, an HP2 edition, an HP3 language), else the game's own files.
     */
    private String currentPackLabel(String game, String kind, File gameDir) {
        String id = GamePacks.installedId(gameDir, kind);
        if (id != null) {
            GamePacks.Pack p = GamePacks.find(getFilesDir(), game, kind, id);
            return p != null ? p.label : id;
        }
        boolean text = GamePacks.TEXT.equals(kind);
        String edition = "hp2".equals(game) ? readSmallFile(new File(gameDir, HP2_EDITION_MARKER)) : null;
        if (edition != null && !edition.isEmpty()) {
            return tr("Edition ") + edition;
        }
        if (text) {
            String own = readSmallFile(new File(gameDir, TEXT_LANG_MARKER));
            if (own != null && own.startsWith(TEXT_PREFIX)) {
                return textLabel(own.substring(TEXT_PREFIX.length()));
            }
            String marker = readSmallFile(new File(gameDir, TEXT_MARKER));
            if (marker != null && !marker.isEmpty()) {
                return tr("Russian translation");
            }
            String lang = "hp3".equals(game) ? readSmallFile(new File(gameDir, CHOSEN_LANG))
                    : readIniLanguage(systemDir(gameDir), "hp2".equals(game) ? "SE-Game.ini" : "SE-HP.ini");
            if (lang != null && !lang.isEmpty() && !"int".equals(lang) && !"usa".equals(lang)) {
                return lang.toUpperCase(java.util.Locale.ROOT);
            }
        } else {
            if (new File(gameDir, VOICE_MARKER).exists()) {
                return tr("Dubbing from a folder");
            }
            String voice = "hp3".equals(game) ? readSmallFile(new File(gameDir, ".flipendo-voice-language")) : null;
            if (voice != null && !voice.isEmpty()) {
                return voice.toUpperCase(java.util.Locale.ROOT);
            }
        }
        return tr("Original (game files)");
    }

    /** One line of a game's card: "Text: Original" and a button that opens the list. */
    private android.view.View packRow(final String game, final String kind, final File gameDir) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = new TextView(this);
        label.setTextColor(0xDDFFFFFF);
        label.setTextSize(14);
        label.setText(packKindName(kind) + ": " + currentPackLabel(game, kind, gameDir));
        line.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView change = pill(tr("Change"), false, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                showPackChooser(game, kind, gameDir);
            }
        });
        change.setTextSize(14);
        change.setPadding(dp(16), dp(6), dp(16), dp(6));
        line.addView(change);
        return line;
    }

    /** The languages a game's own files and this APK offer (HP1: the self pack's editions, the Russian text, add-ons; HP2: editions), as {code, label}. */
    private List<String[]> gameLanguages(String game, File gameDir) {
        return "hp2".equals(game) ? readHp2Languages(gameDir) : "hp1".equals(game) ? readLanguages(this) : new ArrayList<String[]>();
    }

    private String chosenGameLanguage(String game, File gameDir) {
        return "hp2".equals(game) ? chosenHp2Language(gameDir) : chosenLanguage(this);
    }

    /** "Language: English" with a Change button, for the games that carry several (texts and voices together); null when there is only one. */
    private android.view.View languageRow(final String game, final File gameDir) {
        final List<String[]> languages = gameLanguages(game, gameDir);
        if (languages.size() < 2) {
            return null;
        }
        String current = chosenGameLanguage(game, gameDir), name = current;
        for (String[] l : languages) {
            if (l[0].equals(current)) {
                name = l[1];
            }
        }
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = new TextView(this);
        label.setTextColor(0xDDFFFFFF);
        label.setTextSize(14);
        label.setText(tr("Language") + ": " + name);
        line.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView change = pill(tr("Change"), false, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                showLanguageChooser(game, gameDir, languages);
            }
        });
        change.setTextSize(14);
        change.setPadding(dp(16), dp(6), dp(16), dp(6));
        line.addView(change);
        return line;
    }

    /** The choice is kept as before (CHOSEN_LANG: HP1's in FlipendoHP, HP2's in its own folder) and goes into the game files at Play. */
    private void showLanguageChooser(final String game, final File gameDir, final List<String[]> languages) {
        String current = chosenGameLanguage(game, gameDir);
        String[] items = new String[languages.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = (languages.get(i)[0].equals(current) ? "✓ " : "") + languages.get(i)[1];
        }
        showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("Language") + " · " + tr("Texts and voices"))
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        try {
                            File choice = "hp2".equals(game) ? new File(gameDir, CHOSEN_LANG) : AppPaths.configFile(CHOSEN_LANG);
                            writeSmallFile(choice, languages.get(which)[0]);
                            android.widget.Toast.makeText(SetupActivity.this, tr("The language goes into the game when you press Play"), android.widget.Toast.LENGTH_LONG).show();
                        } catch (IOException e) {
                            android.util.Log.e("flipendo", "could not keep the language choice: " + e);
                        }
                        showFolderSettings();
                    }
                })
                .setNegativeButton(tr("Cancel"), null)
                .create());
    }

    private void showPackChooser(final String game, final String kind, final File gameDir) {
        final List<GamePacks.Pack> packs = GamePacks.list(getFilesDir(), game, kind);
        String chosen = getSharedPreferences("setup", MODE_PRIVATE).getString(packPref(game, kind), "");
        final List<String> items = new ArrayList<>();
        items.add((chosen.isEmpty() ? "✓ " : "") + tr("Original (game files)"));
        for (GamePacks.Pack p : packs) {
            items.add((p.id.equals(chosen) ? "✓ " : "") + p.label);
        }
        final int addFolder = items.size();
        items.add(tr("Add from a folder…"));
        items.add(tr("Add from a zip file…"));
        final int remove = items.size();
        if (!packs.isEmpty()) {
            items.add(tr("Remove an added pack…"));
        }
        showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(packKindName(kind) + " · " + pick(game, "Harry Potter 1", "Harry Potter 2", "Harry Potter 3"))
                .setItems(items.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            choosePack(game, kind, gameDir, "");
                        } else if (which < addFolder) {
                            choosePack(game, kind, gameDir, packs.get(which - 1).id);
                        } else if (which == addFolder) {
                            pickPackSource(game, kind, false);
                        } else if (which == addFolder + 1) {
                            pickPackSource(game, kind, true);
                        } else if (which == remove) {
                            showPackRemover(game, kind, gameDir, packs);
                        }
                    }
                })
                .setNegativeButton(tr("Cancel"), null)
                .create());
    }

    private void showPackRemover(final String game, final String kind, final File gameDir, final List<GamePacks.Pack> packs) {
        String[] names = new String[packs.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = packs.get(i).label;
        }
        showDlg(new android.app.AlertDialog.Builder(this)
                .setTitle(tr("Remove an added pack…"))
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        GamePacks.Pack p = packs.get(which);
                        boolean inUse = p.id.equals(getSharedPreferences("setup", MODE_PRIVATE).getString(packPref(game, kind), ""));
                        if (inUse) {
                            getSharedPreferences("setup", MODE_PRIVATE).edit().putString(packPref(game, kind), "").apply();
                            applyPackNow(game, kind, gameDir, p.id); // its files out of the game first
                        } else {
                            GamePacks.delete(getFilesDir(), game, kind, p.id);
                            showFolderSettings();
                        }
                    }
                })
                .setNegativeButton(tr("Cancel"), null)
                .create());
    }

    private void choosePack(String game, String kind, File gameDir, String id) {
        getSharedPreferences("setup", MODE_PRIVATE).edit().putString(packPref(game, kind), id).apply();
        applyPackNow(game, kind, gameDir, null);
    }

    private void pickPackSource(String game, String kind, boolean zip) {
        packGame = game;
        packKind = kind;
        try {
            if (zip) {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("*/*");
                pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[] { "application/zip", "application/x-zip-compressed", "application/octet-stream" });
                startActivityForResult(pick, REQUEST_PACK_ZIP);
            } else {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_PACK_FOLDER);
            }
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(this, tr("No file picker on this phone"), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** Reads what the player picked into a pack (off the UI thread), makes it the choice and puts it in the game. */
    private void importPackFrom(final String game, final String kind, final String folder, final Uri zip) {
        final File found = locateGame(game);
        if (found == null) {
            android.widget.Toast.makeText(this, tr("The game folder was not found"), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        final android.app.AlertDialog busy = busyDialog(tr("Reading the pack…"));
        new Thread(new Runnable() {
            public void run() {
                GamePacks.Imported result;
                if (folder != null) {
                    File dir = new File(folder);
                    result = GamePacks.importFolder(getFilesDir(), game, kind, dir, found, dir.getName());
                } else {
                    try (InputStream in = getContentResolver().openInputStream(zip)) {
                        String name = displayName(SetupActivity.this, zip);
                        result = GamePacks.importZip(getFilesDir(), game, kind, in, found, name.replaceAll("(?i)\\.zip$", ""));
                    } catch (IOException | RuntimeException e) {
                        result = new GamePacks.Imported(null, "Could not read the zip: " + e.getMessage());
                    }
                }
                final GamePacks.Imported done = result;
                ui.post(new Runnable() {
                    public void run() {
                        busy.dismiss();
                        if (done.pack == null) {
                            android.widget.Toast.makeText(SetupActivity.this, tr(done.error), android.widget.Toast.LENGTH_LONG).show();
                            return;
                        }
                        getSharedPreferences("setup", MODE_PRIVATE).edit().putString(packPref(game, kind), done.pack.id).apply();
                        applyPackNow(game, kind, found, null);
                    }
                });
            }
        }).start();
    }

    private android.app.AlertDialog busyDialog(String message) {
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this).setMessage(message).setCancelable(false).create();
        d.show();
        return d;
    }

    /** Puts the chosen pack of a kind in the game folder now (so the label says what is in use); a pack to delete afterwards may be named. */
    private void applyPackNow(final String game, final String kind, final File gameDir, final String deleteAfter) {
        final android.app.AlertDialog busy = busyDialog(tr("Changing the files…"));
        new Thread(new Runnable() {
            public void run() {
                String problem = null;
                try {
                    applyChosenPack(gameDir, game, kind, new GamePacks.Progress() {
                        public void step(final String relative, final int done, final int total) {
                            ui.post(new Runnable() {
                                public void run() {
                                    busy.setMessage(tr("Changing the files…") + " " + (done + 1) + " / " + total + "\n" + relative);
                                }
                            });
                        }
                    });
                    if (deleteAfter != null) {
                        GamePacks.delete(getFilesDir(), game, kind, deleteAfter);
                    }
                } catch (IOException e) {
                    android.util.Log.e("flipendo", "changing the " + kind + " pack failed: " + e);
                    problem = e.getMessage();
                }
                final String error = problem;
                ui.post(new Runnable() {
                    public void run() {
                        busy.dismiss();
                        if (error != null) {
                            android.widget.Toast.makeText(SetupActivity.this, tr("Could not change the files: ") + error, android.widget.Toast.LENGTH_LONG).show();
                        }
                        showFolderSettings();
                    }
                });
            }
        }).start();
    }

    /** Both kinds, at Play: a game folder copied over again, or a pack the player chose in the game's list, gets its choice back. */
    private void applyChosenPacks(File gameDir, String game) {
        for (String kind : new String[] { GamePacks.TEXT, GamePacks.SOUND }) {
            try {
                applyChosenPack(gameDir, game, kind, new GamePacks.Progress() {
                    public void step(String relative, int done, int total) {
                        say(tr("Installing ") + (done + 1) + " / " + total + "\n" + relative, done, total);
                    }
                });
            } catch (IOException e) {
                android.util.Log.e("flipendo", "the " + kind + " pack failed: " + e);
            }
        }
    }

    /** Puts the pack the player chose for a game's text or sound in the game folder (none chosen and none there: nothing to do). */
    private void applyChosenPack(File gameDir, String game, String kind, GamePacks.Progress progress) throws IOException {
        String want = getSharedPreferences("setup", MODE_PRIVATE).getString(packPref(game, kind), "");
        GamePacks.Pack pack = GamePacks.find(getFilesDir(), game, kind, want);
        if (pack == null && GamePacks.installedId(gameDir, kind) == null) {
            return;
        }
        GamePacks.apply(gameDir, getFilesDir(), game, kind, pack, progress);
        applyPackLanguage(gameDir, game, kind, pack);
    }

    /**
     * What the engine needs to know about a pack's language: the ini's Language= (HP1, HP2) or the file next to the game (HP3),
     * the voices' own file for HP3 (hp3-engine, chosen_voice_language). A pack taken out gives back what it replaced.
     */
    private static void applyPackLanguage(File gameDir, String game, String kind, GamePacks.Pack pack) throws IOException {
        if (GamePacks.SOUND.equals(kind)) {
            if ("hp3".equals(game)) {
                File voice = new File(gameDir, ".flipendo-voice-language");
                if (pack != null && !pack.lang.isEmpty()) {
                    writeSmallFile(voice, pack.lang);
                } else {
                    voice.delete();
                }
            }
            return; // HP1 and HP2 read their dialogue from the files themselves
        }
        File system = systemDir(gameDir);
        boolean hp3 = "hp3".equals(game), hp2 = "hp2".equals(game);
        String[] inis = hp2 ? new String[] { "default.ini", "SE-Game.ini" } : new String[] { "Default.ini", "SE-HP.ini" };
        File prev = new File(gameDir, ".pack-text-prev");
        if (pack != null && !pack.lang.isEmpty()) {
            boolean cyrillic = "rus".equals(pack.lang) && !hp3;
            File marker = new File(gameDir, TEXT_MARKER);
            if (!prev.exists()) {
                String old = hp3 ? readSmallFile(new File(gameDir, CHOSEN_LANG)) : readIniLanguage(system, inis[1]);
                if (old == null || old.isEmpty()) {
                    old = hp3 ? "" : readIniLanguage(system, inis[0]);
                }
                boolean wrote = cyrillic && !marker.exists();
                writeSmallFile(prev, "lang=" + (old == null ? "" : old) + "\nmarker=" + (wrote ? "1" : "0") + "\n");
            }
            if (hp3) {
                writeSmallFile(new File(gameDir, CHOSEN_LANG), pack.lang);
            } else {
                writeIniLanguage(system, pack.lang, inis);
                if (cyrillic && !marker.exists()) {
                    writeSmallFile(marker, hp2 ? "hp2-rus" : TEXT_LANG); // the Cyrillic glyphs
                }
            }
        } else if (prev.exists()) {
            String old = "";
            boolean marker = false;
            for (String line : GamePacks.readText(prev).split("\r?\n")) {
                if (line.startsWith("lang=")) {
                    old = line.substring(5).trim();
                } else if (line.equals("marker=1")) {
                    marker = true;
                }
            }
            if (hp3) {
                File chosen = new File(gameDir, CHOSEN_LANG);
                if (old.isEmpty()) {
                    chosen.delete();
                } else {
                    writeSmallFile(chosen, old);
                }
            } else {
                writeIniLanguage(system, old.isEmpty() ? "int" : old, inis);
                if (marker) {
                    new File(gameDir, TEXT_MARKER).delete();
                }
            }
            prev.delete();
        }
    }

    private boolean inFolderSettings;

    /** The launcher's settings page: the folder of each game (the two are independent; either may be missing). */
    private void showFolderSettings() {
        boolean again = inFolderSettings; // back from the folder picker: the same page with the folder picked, without coming in again
        inFolderSettings = true;
        android.widget.FrameLayout screen = skyScreen();
        LinearLayout card = cardWithHeader(screen, tr("Game folders"));

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView intro = new TextView(this);
        intro.setTextColor(0xDDFFFFFF);
        intro.setTextSize(14);
        intro.setLineSpacing(0, 1.15f);
        intro.setText(tr("Where each game is on this phone. Pick the folder you copied from the PC (the one with System, Maps, ")
                + tr("Textures and Sounds); a folder one or two levels above it works too. The games are independent: ")
                + tr("either one starts without the other's files."));
        body.addView(intro);
        for (String game : hp3Present() ? new String[] { "hp1", "hp2", "hp3" } : new String[] { "hp1", "hp2" }) {
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rp.topMargin = dp(12);
            body.addView(folderRow(game), rp);
        }
        scroll.addView(body);
        card.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        footer.addView(pill(tr("Done"), true, new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                closeFolderSettings();
            }
        }));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fl.topMargin = dp(16);
        card.addView(footer, fl);

        int width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(760));
        android.widget.FrameLayout.LayoutParams cl = new android.widget.FrameLayout.LayoutParams(width, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        cl.setMargins(dp(16), dp(16), dp(16), dp(16));
        screen.addView(card, cl);
        stage.show(screen, true, !again);
    }

    private void closeFolderSettings() {
        inFolderSettings = false;
        inProblemCard = false;
        if (foldersChanged && started) {
            foldersChanged = false;
            backToStart(); // the game is looked for again in its folder
        } else {
            stage.show(startScreen, false, true);
        }
        refreshSlots();
    }

    /** Shows a dialog that a gamepad's B closes too (a dialog takes only the Back key by itself); one that cannot be cancelled presses its Cancel. */
    private android.app.AlertDialog showDlg(final android.app.AlertDialog d) {
        d.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            public boolean onKey(android.content.DialogInterface di, int keyCode, android.view.KeyEvent event) {
                if (keyCode != android.view.KeyEvent.KEYCODE_BUTTON_B) return false;
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                    android.widget.Button no = d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
                    if (no != null && no.isEnabled()) no.performClick();
                    else d.cancel();
                }
                return true;
            }
        });
        d.show();
        return d;
    }

    /** A gamepad's B is Back: it leaves a card; on the start screen it does nothing (it must not close the launcher). */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BUTTON_B) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && (inFolderSettings || inProblemCard)) onBackPressed();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (inFolderSettings) {
            closeFolderSettings();
            return;
        }
        if (inProblemCard) {
            leaveProblemCard();
            return;
        }
        super.onBackPressed();
    }

    private final android.view.View.OnClickListener checkAgain = new android.view.View.OnClickListener() {
        public void onClick(android.view.View v) {
            backToStart();
        }
    };

    private final android.view.View.OnClickListener pickFolder = new android.view.View.OnClickListener() {
        public void onClick(android.view.View v) {
            if (needAccessFirst()) return;
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_PICK_FOLDER);
            } catch (RuntimeException e) {
                android.widget.Toast.makeText(SetupActivity.this, tr("No folder picker on this phone: copy the game to ")
                        + AppPaths.freshGameDir("hp1") + tr(" instead"), android.widget.Toast.LENGTH_LONG).show();
            }
        }
    };

    /** A folder from the system picker as a file path (the app has all files access): internal storage or an SD card. */
    static String treeUriToPath(Uri uri) {
        if (uri == null || !"com.android.externalstorage.documents".equals(uri.getAuthority())) {
            return null;
        }
        String id;
        try {
            id = android.provider.DocumentsContract.getTreeDocumentId(uri); // "primary:Games/HP", "1A2B-3C4D:HP"
        } catch (IllegalArgumentException e) {
            return null;
        }
        int colon = id.indexOf(':');
        if (colon < 0) {
            return null;
        }
        String volume = id.substring(0, colon), relative = id.substring(colon + 1);
        String base = "primary".equalsIgnoreCase(volume) ? Environment.getExternalStorageDirectory().getPath() : "/storage/" + volume;
        return relative.isEmpty() ? base : base + "/" + relative;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PS1_FOLDER || requestCode == REQUEST_PS1_DISC || requestCode == REQUEST_PS1_BIOS) {
            handlePs1Pick(requestCode, resultCode, data);
            return;
        }
        if (requestCode == REQUEST_PS2_FOLDER || requestCode == REQUEST_PS2_DISC) {
            handlePs2Pick(requestCode, resultCode, data);
            return;
        }
        if (requestCode == REQUEST_PICK_HD) {
            Uri zip = resultCode == RESULT_OK && data != null ? data.getData() : null;
            if (zip == null) {
                if (hdBox != null) {
                    hdBox.setChecked(hdBoxWas); // nothing chosen: the box goes back to what it was before the picker
                }
                return;
            }
            try {
                getContentResolver().takePersistableUriPermission(zip, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (RuntimeException ignored) {
                // all files access still lets the read work for this launch
            }
            getSharedPreferences("setup", MODE_PRIVATE).edit().putString(PREF_HD_ZIP, zip.toString()).putBoolean(PREF_HD, true).apply();
            if (hdBox != null) {
                hdBox.setChecked(true); // the zip was chosen with the "Choose a zip instead" link, the box still off
            }
            android.widget.Toast.makeText(this, displayName(this, zip) + tr(" will be unpacked when you press Play"), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        if (requestCode == REQUEST_PACK_FOLDER || requestCode == REQUEST_PACK_ZIP) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null && packGame != null) {
                if (requestCode == REQUEST_PACK_ZIP) {
                    importPackFrom(packGame, packKind, null, data.getData());
                } else {
                    String path = treeUriToPath(data.getData());
                    if (path == null) {
                        android.widget.Toast.makeText(this, tr("That place can't be read as a folder: pick one on the phone or an SD card"), android.widget.Toast.LENGTH_LONG).show();
                    } else {
                        importPackFrom(packGame, packKind, path, null);
                    }
                }
            }
            return;
        }
        if (requestCode == REQUEST_PICK_HP1 || requestCode == REQUEST_PICK_HP2 || requestCode == REQUEST_PICK_HP3) {
            String game = requestCode == REQUEST_PICK_HP3 ? "hp3" : requestCode == REQUEST_PICK_HP2 ? "hp2" : "hp1";
            if (resultCode == RESULT_OK && data != null) {
                String picked = treeUriToPath(data.getData());
                if (picked == null) {
                    android.widget.Toast.makeText(this, tr("That place can't be read as a folder: pick one on the phone or an SD card"), android.widget.Toast.LENGTH_LONG).show();
                } else if (findGameFor(game, new File(picked), 2) == null) {
                    android.widget.Toast.makeText(this, "No " + pick(game, tr("Harry Potter 1"), tr("Harry Potter 2"), tr("Harry Potter 3")) + " in " + picked
                            + " (System/" + exeName(game) + tr(" not found)"), android.widget.Toast.LENGTH_LONG).show();
                } else {
                    getSharedPreferences("setup", MODE_PRIVATE).edit().putString(dirKey(game), picked).apply();
                    foldersChanged = true;
                }
            }
            showFolderSettings();
            return;
        }
        if (requestCode != REQUEST_PICK_FOLDER || resultCode != RESULT_OK || data == null) {
            return;
        }
        String path = treeUriToPath(data.getData());
        if (path == null) {
            showWrongFolder(tr("(a place the app can't read as a folder)"));
            return;
        }
        // remembered even when it's the wrong one: the next start says so instead of asking from scratch
        getSharedPreferences("setup", MODE_PRIVATE).edit().putString(gameDirKey(), path).apply();
        if (findGameFor(chosenGame(), new File(path), 2) == null) {
            showWrongFolder(path);
        } else {
            backToStart();
        }
    }

    /** There is no game on the phone yet: say where to put it, or let the player pick the folder it is in. */
    private void showMissingGame() {
        String game = chosenGame();
        String name = pick(game, tr("Harry Potter 1"), tr("Harry Potter 2"), tr("Harry Potter 3"));
        inProblemCard = true;
        boolean oldFolder = AppPaths.legacyNeedsAccess(game);
        showCard(name + tr(": game data not found"),
                tr("Copy the game folder from your PC (the one that contains System, Maps, Textures, Sounds and Music) to this folder on the phone, ")
                        + tr("over a USB cable, then tap Check again:\n") + AppPaths.freshGameDir(game) + "\n\n"
                        + (oldFolder ? tr("There is an older game folder at ") + AppPaths.legacyGameDir(game)
                        + tr(". To use it, tap Allow access (or copy it into the folder above).") + "\n\n" : "")
                        + tr("Already copied it somewhere else? Tap Choose folder and pick it (or the folder it is in).") + "\n\n"
                        + tr("Only this game needs these files. The other games and the PS1 tab work without them."),
                oldFolder ? tr("Allow access") : tr("Choose folder"), oldFolder ? allowAccess : pickFolder, tr("Check again"), checkAgain, tr("Back"), backFromProblem);
    }

    private final android.view.View.OnClickListener allowAccess = new android.view.View.OnClickListener() {
        public void onClick(android.view.View v) {
            requestStorageAccess();
        }
    };

    private final android.view.View.OnClickListener backFromProblem = new android.view.View.OnClickListener() {
        public void onClick(android.view.View v) {
            leaveProblemCard();
        }
    };

    /** Back from the missing-files card to the menu, without looking for the game again. */
    private void leaveProblemCard() {
        inProblemCard = false;
        stage.show(startScreen, false, true);
        applyPlatform();
    }

    /** The folder the player picked has no game in it. */
    private void showWrongFolder(String path) {
        inProblemCard = true;
        showCard(tr("This isn't the game folder"),
                tr("There is no game in ") + path + tr(" (looked for System/") + exeName(chosenGame()) + tr(" there and one or two folders deeper)") + ".\n\n"
                        + tr("Pick the folder you copied from the PC: it contains System, Maps, Textures, Sounds and Music. ")
                        + tr("Or copy the game into ") + AppPaths.freshGameDir(chosenGame()) + tr(" and tap Check again."),
                tr("Choose another folder"), pickFolder, tr("Check again"), checkAgain, tr("Back"), backFromProblem);
    }

    private void showIncomplete() {
        inProblemCard = true;
        StringBuilder list = new StringBuilder();
        for (String name : incompleteFiles) list.append("\n\u2022 ").append(name);
        showCard(tr("Some game files are missing"),
                tr("The game can't start: this copy of it is incomplete. Missing:") + list + "\n\n" + incompleteDir + "\n\n"
                        + tr("Copy the whole game folder from the PC again (System, Maps, Textures, Sounds and Music), then tap Check again."),
                tr("Choose another folder"), pickFolder, tr("Check again"), checkAgain, tr("Back"), backFromProblem);
    }

    /** Set when the game stopped on its own (FlipendoActivity.onGameStopped) or the last run of the app crashed. */
    private String previousProblem() {
        if (getIntent().getBooleanExtra("restart", false)) {
            return null; // the game was closed on purpose (the language switch)
        }
        String stopped = getIntent().getStringExtra("stopped");
        if (stopped != null) {
            String fatal = LogReport.lastFatal();
            return tr("The game stopped (") + stopped + ")." + (fatal != null ? "\n\n" + fatal : "");
        }
        if (Build.VERSION.SDK_INT >= 30) {
            long acknowledged = getSharedPreferences("setup", MODE_PRIVATE).getLong("ack", 0);
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            for (ApplicationExitInfo info : am.getHistoricalProcessExitReasons(getPackageName(), 0, 3)) {
                int reason = info.getReason();
                if (info.getTimestamp() > acknowledged
                        && (reason == ApplicationExitInfo.REASON_CRASH_NATIVE || reason == ApplicationExitInfo.REASON_CRASH
                        || reason == ApplicationExitInfo.REASON_ANR || reason == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)) {
                    return tr("The game crashed last time (") + LogReport.exitReason(reason) + ").";
                }
            }
        }
        return null;
    }

    /** The game crashed or stopped: say so, and offer to send the logs right away (the share sheet opens by itself, once). */
    private void showProblem(String text) {
        inProblemCard = true;
        showCard(tr("Something went wrong"),
                text + tr("\n\nPlease send the logs: they help fix it. Pick an app to send them with (Telegram, mail, ...), ")
                        + tr("or share them in t.me/flipendodroid. A copy is also saved in Download."),
                tr("Send logs"), sendLogs,
                tr("Play anyway"), new android.view.View.OnClickListener() {
                    public void onClick(android.view.View v) {
                        getSharedPreferences("setup", MODE_PRIVATE).edit().putLong("ack", System.currentTimeMillis()).apply();
                        backToStart();
                    }
                });
        ui.postDelayed(new Runnable() {
            public void run() {
                if (!isFinishing()) {
                    LogReport.share(SetupActivity.this);
                }
            }
        }, 700);
    }

    private void say(final String text, final int done, final int total) {
        ui.post(new Runnable() {
            public void run() {
                status.setText(text);
                bar.setMax(Math.max(total, 1));
                bar.setProgress(done, true); // glides to the new value rather than stepping
            }
        });
    }

    private void collect(String dir, List<String> out) throws IOException {
        String[] names = getAssets().list(dir);
        if (names == null) {
            return;
        }
        for (String name : names) {
            String path = dir + "/" + name;
            String[] children = getAssets().list(path);
            if (children != null && children.length > 0) {
                collect(path, out);
            } else {
                out.add(path);
            }
        }
    }

    private String readStamp() {
        try (InputStream in = getAssets().open(BUNDLE + "/.stamp")) {
            byte[] data = new byte[64];
            int n = in.read(data);
            return new String(data, 0, Math.max(n, 0)).trim();
        } catch (IOException e) {
            return null;
        }
    }

    static final String LANG_DIR = "langs";
    static final String LANG_MARKER = ".selfpack-lang"; // the language whose files are in the game folder
    static final String MOD_DIR = "mods";
    static final String SAVE_SET_MARKER = ".flipendo-save-set"; // the set the Save folder belongs to (applyMod swaps it when the set changes)
    static final String MOD_MARKER = ".selfpack-mod";       // the mod whose packages are in the System folder ("none": the originals)
    static final String MOD_WANT = ".selfpack-mod-want";    // written by the in-game switch: the mod to have next
    static final String MOD_BACKUP = ".mod-backup";         // the original packages a mod replaced, per mod

    /** The editions a self pack carries as {code, label} (the first is the base install); empty for other builds. */
    static List<String[]> readPackLanguages(android.content.Context context) {
        // "code|label" or "code|label|rutext": an edition the Russian text translation goes with (a dubbing such as SoftClub's)
        List<String[]> out = new ArrayList<>();
        for (String[] pair : readPairs(context, LANG_DIR + "/langs.txt")) {
            String[] parts = pair[1].split("[|]", 2);
            out.add(new String[] { pair[0], parts[0], parts.length > 1 ? parts[1] : "" });
        }
        return out;
    }

    /** Whether the text translation is put in for this language: the text one itself, or an edition marked with it. */
    static boolean languageHasText(android.content.Context context, String code) {
        if (isTextLang(code) || VOICE_LANG.equals(code)) {
            return true;
        }
        for (String[] l : readPackLanguages(context)) {
            if (l[0].equals(code)) {
                return TEXT_LANG.equals(l[2]) && hasTextTranslation(context);
            }
        }
        return false;
    }

    // The Russian text translation, in every APK (assets/rutext: the game's .int files in Windows-1251)
    static final String TEXT_LANG = "rutext";
    static final String TEXT_DIR = "rutext";
    // The texts of the game translated into the launcher's languages (tools/texts, android/lang/hp1/<code>): in every APK as
    // assets/text/hp1/<code>/<Name>.txt, single-byte text in the code's encoding; a language id is "text-<code>"
    static final String TEXT_PREFIX = "text-";
    private static android.content.Context assetContext; // for the static readers of HP2's languages (readHp2Languages)
    static final String TEXT_ASSETS = "text/hp1";
    static final String TEXT_LANG_MARKER = ".flipendo-text-lang"; // in the game folder: the id of the translation in its System folder
    private static final String[][] TEXT_NAMES = {
        { "rsl", "Слобожанський (текст)" }, { "ukr", "Українська (текст)" }, { "bel", "Беларуская (текст)" }, { "ger", "Deutsch (Text)" },
        { "est", "Español (texto)" }, { "ptb", "Português (Brasil) (texto)" }, { "ptp", "Português (Portugal) (texto)" },
        { "lav", "Latviešu (teksts)" }, { "geo", "ქართული (ტექსტი)" }, { "slv", "Slovenščina (besedilo)" },
        { "fre", "Français (texte)" },
    };
    // the launcher's language (Tr.CODES) -> the code of the translation of the games' texts
    private static final String[][] TEXT_OF_LAUNCHER = {
        { "ru", "rsl" }, { "uk", "ukr" }, { "be", "bel" }, { "de", "ger" }, { "es", "est" }, { "pt-BR", "ptb" }, { "pt-PT", "ptp" },
        { "lv", "lav" }, { "ka", "geo" }, { "sl", "slv" }, { "fr", "fre" },
    };

    /** Whether a language id is one of the text translations (the old Russian one, or one made for the launcher's languages). */
    static boolean isTextLang(String code) {
        return TEXT_LANG.equals(code) || (code != null && code.startsWith(TEXT_PREFIX));
    }

    /**
     * The single-byte encoding of a translation whose letters the games' fonts lack (the game then draws those bytes with the glyphs
     * of Noto Sans, HP1Cyrillic.cpp, --text-encoding=): "cp1251" (Cyrillic), "cp1257" (Latvian), "cp1250" (Slovenian), "geo" (Georgian); null for the
     * Latin-1 languages, whose letters the fonts have.
     */
    static String textEncoding(String code) {
        if (TEXT_LANG.equals(code) || "text-rsl".equals(code) || "text-ukr".equals(code) || "text-bel".equals(code)) {
            return "cp1251";
        }
        if ("text-lav".equals(code)) {
            return "cp1257";
        }
        if ("text-slv".equals(code)) {
            return "cp1250";
        }
        return "text-geo".equals(code) ? "geo" : null;
    }

    /** The codes of the translations this APK carries for HP1 (assets/text/hp1/<code>/). */
    static List<String> textCodes(android.content.Context context) {
        return textCodes(context, "hp1");
    }

    /** The codes of the translations this APK carries for a game ("hp1", "hp2": assets/text/<game>/<code>/). */
    static List<String> textCodes(android.content.Context context, String game) {
        List<String> out = new ArrayList<>();
        try {
            String root = "text/" + game;
            String[] dirs = context.getAssets().list(root);
            if (dirs != null) {
                for (String d : dirs) {
                    String[] files = context.getAssets().list(root + "/" + d);
                    if (files != null && files.length > 0) {
                        out.add(d);
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    static String textLabel(String code) {
        for (String[] n : TEXT_NAMES) {
            if (n[0].equals(code)) {
                return n[1];
            }
        }
        return code;
    }

    /** The id of the translation in the launcher's own language, when this APK has one; else null (the game stays as it is). */
    static String textOfLauncher(android.content.Context context) {
        return textOfLauncher(context, "hp1");
    }

    static String textOfLauncher(android.content.Context context, String game) {
        String own = Tr.CODES[Tr.index()];
        for (String[] m : TEXT_OF_LAUNCHER) {
            if (m[0].equals(own) && textCodes(context, game).contains(m[1])) {
                return TEXT_PREFIX + m[1];
            }
        }
        return null;
    }
    static final String TEXT_MARKER = ".flipendo-text";     // in the game folder: the translation is in its System folder
    static final String TEXT_BACKUP = ".text-backup";       // in the game folder: the .int files the translation replaced
    static final String CHOSEN_LANG = ".flipendo-language"; // in FlipendoHP: the language the player chose

    static boolean hasTextTranslation(android.content.Context context) {
        try {
            String[] files = context.getAssets().list(TEXT_DIR);
            return files != null && files.length > 0;
        } catch (IOException e) {
            return false;
        }
    }

    /** Every language the player can choose: the self pack's editions (or the installed game's own), then the text translation. */
    static List<String[]> readLanguages(android.content.Context context) {
        List<String[]> out = new ArrayList<>(readPackLanguages(context));
        if (out.isEmpty()) {
            out.add(new String[] { "en", "English" });
        }
        if (hasTextTranslation(context)) {
            out.add(new String[] { TEXT_LANG, "Русский (текст)" }); // Русский (текст)
        }
        for (String code : textCodes(context)) {
            out.add(new String[] { TEXT_PREFIX + code, textLabel(code) });
        }
        if (hasImportedVoice(context)) {
            out.add(new String[] { VOICE_LANG, "Русский (своя озвучка)", TEXT_LANG }); // its voices and the Russian text
        }
        out.addAll(findAddonLanguages(hp1Folder(context)));
        return out;
    }

    // Another release's language files (the German edition's HPMenu.ger, Sounds/AllDialog.ger_uax, ...) copied into the HP1 folder
    // are a language of their own: the game takes its texts and voices from them when its ini says Language=<ext>.
    static final String ADDON_PREFIX = "addon-";
    private static final String[][] ADDON_NAMES = {
        { "ger", "Deutsch" }, { "fra", "Français" }, { "est", "Español" }, { "ita", "Italiano" }, { "dut", "Nederlands" },
        { "swe", "Svenska" }, { "dan", "Dansk" }, { "nor", "Norsk" }, { "fin", "Suomi" }, { "por", "Português" },
        { "pol", "Polski" }, { "cze", "Čeština" }, { "hun", "Magyar" },
    };

    /** The HP1 folder in use (the one the player picked, else the default place); null when there is none. */
    static File hp1Folder(android.content.Context context) {
        String picked = context.getSharedPreferences("setup", android.content.Context.MODE_PRIVATE).getString(dirKey("hp1"), null);
        File found = picked != null ? findGameFor("hp1", new File(picked), 2) : null;
        return found != null ? found : findGameFor("hp1", new File(defaultDir("hp1")), 2);
    }

    /** The language add-ons a game folder holds as {"addon-<ext>", name}: its System folder has an HpMenu.<ext> besides the English .int. */
    static List<String[]> findAddonLanguages(File game) {
        List<String[]> out = new ArrayList<>();
        File[] files = game != null ? systemDir(game).listFiles() : null;
        if (files == null) {
            return out;
        }
        for (String[] known : ADDON_NAMES) {
            for (File f : files) {
                if (f.isFile() && f.getName().equalsIgnoreCase("HPMenu." + known[0])) {
                    out.add(new String[] { ADDON_PREFIX + known[0], known[1] });
                    break;
                }
            }
        }
        return out;
    }

    /**
     * Puts the chosen language in the engine's ini files ([Engine.Engine] Language=): an add-on's extension, or int when the
     * choice is any other language (the translations that replace the .int files). The engine reads SE-HP.ini before Default.ini.
     */
    private static void applyAddonLanguage(File game, String chosen) {
        File system = systemDir(game);
        String value = chosen.startsWith(ADDON_PREFIX) ? chosen.substring(ADDON_PREFIX.length()) : "int";
        if (!chosen.startsWith(ADDON_PREFIX)) {
            // only an add-on's own setting is taken back; whatever else the ini says stays
            String current = readIniLanguage(system, "SE-HP.ini");
            boolean addon = false;
            for (String[] a : findAddonLanguages(game)) {
                addon |= a[0].equals(ADDON_PREFIX + current);
            }
            if (!addon) {
                return;
            }
        }
        writeIniLanguage(system, value, "Default.ini", "SE-HP.ini");
    }

    private static String readIniLanguage(File system, String name) {
        File ini = findIgnoringCase(system, name);
        try {
            if (ini.isFile()) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^Language=(.*?)\r?$")
                        .matcher(new String(readAll(new java.io.FileInputStream(ini)), java.nio.charset.StandardCharsets.ISO_8859_1));
                if (m.find()) {
                    return m.group(1).trim().toLowerCase(java.util.Locale.ROOT);
                }
            }
        } catch (IOException e) {
            android.util.Log.e("flipendo", "could not read the language in " + name + ": " + e);
        }
        return "";
    }

    /** Sets Language= in the given ini files of a System folder (the ones that exist, and only when it changes). */
    private static void writeIniLanguage(File system, String value, String... names) {
        for (String name : names) {
            File ini = findIgnoringCase(system, name);
            if (!ini.isFile()) {
                continue;
            }
            try {
                String text = new String(readAll(new java.io.FileInputStream(ini)), java.nio.charset.StandardCharsets.ISO_8859_1);
                String changed = text.replaceFirst("(?m)^Language=.*?(\r?)$", "Language=" + value + "$1");
                if (!changed.equals(text)) {
                    java.io.FileOutputStream out = new java.io.FileOutputStream(ini);
                    try {
                        out.write(changed.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
                    } finally {
                        out.close();
                    }
                }
            } catch (IOException e) {
                android.util.Log.e("flipendo", "could not set the language in " + name + ": " + e);
            }
        }
    }

    // A dubbing imported from a folder the player picked (Settings > Language > "Add a dubbing from a folder"): the sound
    // files that differ from the game's are kept in the app's private files (<files>/voices/custom/, paths relative to
    // Sounds), and put over the game folder's Sounds with the originals kept in .voice-backup, like the movement mod.
    static final String VOICE_LANG = "voice";
    static final String VOICE_DIR = "voices/custom";
    static final String VOICE_MARKER = ".flipendo-voice"; // in the game folder: the imported dubbing is in its Sounds
    static final String VOICE_BACKUP = ".voice-backup";   // in the game folder: the sound files it replaced

    static boolean hasImportedVoice(android.content.Context context) {
        String[] files = new File(context.getFilesDir(), VOICE_DIR).list();
        return files != null && files.length > 0;
    }

    /** The Sounds folder of a game folder (its case differs between installs). */
    private static File soundsDir(File gameDir) {
        return findIgnoringCase(gameDir, "Sounds");
    }

    private static void listFiles(File dir, String prefix, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                listFiles(child, prefix + child.getName() + "/", out);
            } else {
                out.add(prefix + child.getName());
            }
        }
    }

    /** The game's file for a path relative to Sounds, with each part's case as the game folder has it. */
    private static File findSound(File sounds, String relative) {
        File f = sounds;
        for (String part : relative.split("/")) {
            f = findIgnoringCase(f, part);
        }
        return f;
    }

    /**
     * Puts the imported dubbing into a game folder's Sounds (on) or takes it out (off): the originals it replaces go to
     * .voice-backup first and come back when it is switched off. A game folder copied over again gets it once more.
     */
    private void applyVoice(File gameDir, boolean on) throws IOException {
        File marker = new File(gameDir, VOICE_MARKER);
        File backups = new File(gameDir, VOICE_BACKUP);
        File sounds = soundsDir(gameDir);
        boolean installed = marker.exists();
        List<String> files = new ArrayList<>();
        File voices = new File(getFilesDir(), VOICE_DIR);
        listFiles(voices, "", files);
        byte[] buffer = new byte[1 << 20];
        if (on && !files.isEmpty()) {
            int done = 0;
            for (String relative : files) {
                File source = new File(voices, relative);
                File target = findSound(sounds, relative);
                if (installed && target.length() == source.length()) {
                    done++;
                    continue; // already there
                }
                say(tr("Installing the dubbing ") + (done + 1) + " / " + files.size() + "\n" + relative, done, files.size());
                File backup = new File(backups, relative);
                if (target.exists() && !backup.exists()) {
                    copyFile(target, backup, buffer);
                }
                File temp = new File(target.getPath() + ".part");
                copyFile(source, temp, buffer);
                target.delete();
                temp.renameTo(target);
                done++;
            }
            writeSmallFile(marker, VOICE_LANG);
        } else if (installed) {
            List<String> originals = new ArrayList<>();
            listFiles(backups, "", originals);
            for (String relative : originals) {
                say(tr("Restoring ") + relative, 0, 1);
                copyFile(new File(backups, relative), findSound(sounds, relative), buffer);
            }
            deleteTree(backups);
            marker.delete();
        }
    }

    /** The language the player chose; before any choice the self pack's installed edition, else the base one. */
    static String chosenLanguage(android.content.Context context) {
        String chosen = readSmallFile(AppPaths.configFile(CHOSEN_LANG));
        if (chosen == null || chosen.isEmpty()) {
            chosen = textOfLauncher(context); // no choice yet: the game's texts follow the launcher's language, where there is a translation
        }
        if (chosen == null || chosen.isEmpty()) {
            chosen = readSmallFile(new File(AppPaths.gameDir("hp1"), LANG_MARKER));
        }
        List<String[]> languages = readLanguages(context);
        for (String[] l : languages) {
            if (l[0].equals(chosen)) {
                return chosen;
            }
        }
        return languages.get(0)[0];
    }

    private static File findIgnoringCase(File dir, String name) {
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.getName().equalsIgnoreCase(name)) {
                    return child;
                }
            }
        }
        return new File(dir, name);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[1 << 16];
        int n;
        while ((n = in.read(buffer)) > 0) {
            bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
    }

    /**
     * The translated .int file with the original's lines it lacks added at its end (under their sections), so a key the
     * translation doesn't have shows the English text instead of an error. Both are single-byte text.
     */
    static byte[] mergeIni(byte[] translated, byte[] original) throws IOException {
        if (original == null) {
            return translated;
        }
        java.nio.charset.Charset latin = java.nio.charset.StandardCharsets.ISO_8859_1;
        java.util.Set<String> have = new java.util.HashSet<>();
        String section = "";
        for (String line : new String(translated, latin).split("\r?\n")) {
            String t = line.trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                section = t.toLowerCase();
            } else if (t.indexOf('=') > 0) {
                have.add(section + "|" + t.substring(0, t.indexOf('=')).trim().toLowerCase());
            }
        }
        java.util.LinkedHashMap<String, StringBuilder> missing = new java.util.LinkedHashMap<>();
        section = "";
        String header = "";
        for (String line : new String(original, latin).split("\r?\n")) {
            String t = line.trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                section = t.toLowerCase();
                header = t;
            } else if (t.indexOf('=') > 0 && !have.contains(section + "|" + t.substring(0, t.indexOf('=')).trim().toLowerCase())) {
                StringBuilder lines = missing.get(header);
                if (lines == null) {
                    lines = new StringBuilder();
                    missing.put(header, lines);
                }
                lines.append(line).append("\r\n");
            }
        }
        if (missing.isEmpty()) {
            return translated;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(translated);
        for (java.util.Map.Entry<String, StringBuilder> e : missing.entrySet()) {
            out.write(("\r\n" + e.getKey() + "\r\n" + e.getValue()).getBytes(latin));
        }
        return out.toByteArray();
    }

    /** Puts the text translation into the game folder's System folder, keeping the originals it replaces. */
    private void applyTextTranslation(File gameDir, String code) throws IOException {
        applyTextTranslation(gameDir, code, "hp1", "int");
    }

    /** The same for a game: its translation files (assets/text/<game>/<code>/<Name>.txt) become <Name>.<ext>, the extension of the game's English texts. */
    private void applyTextTranslation(File gameDir, String code, String game, String ext) throws IOException {
        File system = systemDir(gameDir);
        File backups = new File(gameDir, TEXT_BACKUP);
        List<String> files = new ArrayList<>();
        boolean legacy = !code.startsWith(TEXT_PREFIX); // the Russian translation (assets/rutext: .int files)
        collect(legacy ? TEXT_DIR : "text/" + game + "/" + code.substring(TEXT_PREFIX.length()), files);
        byte[] buffer = new byte[1 << 16];
        int done = 0;
        for (String path : files) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            if (!legacy) {
                name = name.replaceAll("[.][^.]*$", "") + "." + ext; // Name.txt -> the game's Name.int (or .usa)
            }
            say((legacy ? tr("Installing the Russian translation ") : tr("Installing the translation ")) + (done + 1) + " / " + files.size() + "\n" + name, done, files.size());
            File target = findIgnoringCase(system, name);
            File backup = new File(backups, target.getName());
            if (target.exists() && !backup.exists()) {
                copyFile(target, backup, buffer);
            }
            byte[] translated;
            try (InputStream in = getAssets().open(path)) {
                translated = readAll(in);
            }
            byte[] original = null;
            if (backup.exists()) {
                try (InputStream in = new java.io.FileInputStream(backup)) {
                    original = readAll(in);
                }
            }
            File temp = new File(target.getPath() + ".part");
            try (OutputStream os = new FileOutputStream(temp)) {
                os.write(mergeIni(translated, original));
            }
            if (target.exists()) {
                target.delete();
            }
            temp.renameTo(target);
            done++;
        }
        writeSmallFile(new File(gameDir, TEXT_LANG_MARKER), legacy ? TEXT_LANG : code);
        String encoding = textEncoding(legacy ? TEXT_LANG : code);
        if (encoding != null) {
            writeSmallFile(new File(gameDir, TEXT_MARKER), encoding); // the engine draws those letters (--text-encoding=<encoding>)
        } else {
            new File(gameDir, TEXT_MARKER).delete(); // Latin-1 letters: bytes 0xC0 and up must not be drawn as other letters
        }
    }

    /** Takes the text translation out of a game folder: its originals back, the marker gone. */
    private void removeTextTranslation(File gameDir) throws IOException {
        File backups = new File(gameDir, TEXT_BACKUP);
        File marker = new File(gameDir, TEXT_MARKER);
        File[] originals = backups.listFiles();
        if (originals != null && originals.length > 0) {
            File system = systemDir(gameDir);
            byte[] buffer = new byte[1 << 16];
            for (File original : originals) {
                say(tr("Restoring ") + original.getName(), 0, 1);
                copyFile(original, findIgnoringCase(system, original.getName()), buffer);
                original.delete();
            }
        }
        backups.delete();
        if (marker.exists()) {
            marker.delete();
        }
        new File(gameDir, TEXT_LANG_MARKER).delete();
    }

    /** The mods the player can switch on as {id, label}: the ones this APK carries, then the ones imported from a file. */
    static List<String[]> readMods(android.content.Context context) {
        List<String[]> out = readPairs(context, MOD_DIR + "/mods.txt");
        File[] imported = new File(context.getFilesDir(), MOD_DIR).listFiles();
        if (imported != null) {
            for (File dir : imported) {
                String[] packages = dir.list();
                if (!dir.isDirectory() || dir.getName().endsWith(".part") || packages == null || packages.length < 2) {
                    continue; // label.txt and at least one package
                }
                boolean carried = false;
                for (String[] m : out) {
                    carried |= m[0].equals(dir.getName());
                }
                if (!carried) {
                    String label = readSmallFile(new File(dir, MOD_LABEL));
                    out.add(new String[] { dir.getName(), label != null && !label.isEmpty() ? label : dir.getName() });
                }
            }
        }
        return out;
    }

    // A mod imported from a file the player picked (the light APK can't carry one: a mod is the game's own scripts, changed):
    // its packages are kept in the app's private files, <files>/mods/<id>/*.u, with label.txt
    static final String MOD_LABEL = "label.txt";
    static final String IMPORTED_MOD = "movement";

    /** The packages of a mod: the APK's assets, else the imported copy. Each entry is {file name, asset path or file path}. */
    private List<String[]> modPackages(String id) throws IOException {
        List<String[]> out = new ArrayList<>();
        List<String> assets = new ArrayList<>();
        collect(MOD_DIR + "/" + id, assets);
        for (String path : assets) {
            out.add(new String[] { path.substring(path.lastIndexOf('/') + 1), path, "asset" });
        }
        if (out.isEmpty()) {
            File[] files = new File(new File(getFilesDir(), MOD_DIR), id).listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.getName().toLowerCase().endsWith(".u")) {
                        out.add(new String[] { f.getName(), f.getPath(), "file" });
                    }
                }
            }
        }
        return out;
    }

    /**
     * Imports a mod from what the player picked: zip archives (their .u files, at any depth) or .u files themselves. The
     * packages must replace ones the game has (HarryPotter.u, HPBase.u, ...), so a wrong file is turned down. Returns
     * null when it worked, else what is wrong, for the player.
     */
    static String importMod(android.content.Context context, List<Uri> picked, File gameDir) {
        File mods = new File(context.getFilesDir(), MOD_DIR);
        File temp = new File(mods, IMPORTED_MOD + ".part");
        deleteTree(temp);
        temp.mkdirs();
        File system = gameDir != null ? systemDir(gameDir) : null;
        int packages = 0;
        List<String> unknown = new ArrayList<>();
        byte[] buffer = new byte[1 << 16];
        try {
            for (Uri uri : picked) {
                String name = displayName(context, uri);
                try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        return tr("Could not open ") + name;
                    }
                    if (name.toLowerCase().endsWith(".u")) {
                        packages += keepPackage(name, in, temp, system, unknown, buffer);
                        continue;
                    }
                    java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(in);
                    java.util.zip.ZipEntry entry;
                    boolean anyEntry = false;
                    while ((entry = zip.getNextEntry()) != null) {
                        anyEntry = true;
                        String entryName = entry.getName().replace('\\', '/');
                        entryName = entryName.substring(entryName.lastIndexOf('/') + 1);
                        if (!entry.isDirectory() && entryName.toLowerCase().endsWith(".u")) {
                            packages += keepPackage(entryName, zip, temp, system, unknown, buffer);
                        }
                    }
                    if (!anyEntry) {
                        return name + tr(" is not a zip archive or a .u package");
                    }
                }
            }
            if (packages == 0) {
                return unknown.isEmpty() ? tr("No .u packages in what you picked: choose the mod's zip (or its .u files)")
                        : tr("These packages are not the game's own: ") + android.text.TextUtils.join(", ", unknown)
                        + tr(". Choose a mod that replaces the game's scripts (HarryPotter.u, HPBase.u, ...).");
            }
            writeSmallFile(new File(temp, MOD_LABEL), "Movement mod (your file)");
            File target = new File(mods, IMPORTED_MOD);
            deleteTree(target);
            if (!temp.renameTo(target)) {
                return tr("Could not keep the mod in the app's files");
            }
            return null;
        } catch (IOException e) {
            return tr("Could not read the file: ") + e.getMessage();
        } finally {
            deleteTree(temp);
        }
    }

    /** Copies one package into the import folder when the game has a package by that name (1), else notes it (0). */
    private static int keepPackage(String name, InputStream in, File dir, File system, List<String> unknown, byte[] buffer) throws IOException {
        if (system != null && !findIgnoringCase(system, name).exists()) {
            unknown.add(name);
            return 0;
        }
        File out = new File(dir, system != null ? findIgnoringCase(system, name).getName() : name);
        try (OutputStream os = new FileOutputStream(out)) {
            int n;
            while ((n = in.read(buffer)) > 0) {
                os.write(buffer, 0, n);
            }
        }
        return 1;
    }

    private static String displayName(android.content.Context context, Uri uri) {
        try (android.database.Cursor c = context.getContentResolver().query(uri,
                new String[] { android.provider.OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) {
                return c.getString(0);
            }
        } catch (RuntimeException ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "the file";
    }

    private static void deleteTree(File f) {
        File[] children = f.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        f.delete();
    }

    /** Reads an asset made of "id|label" lines. */
    static List<String[]> readPairs(android.content.Context context, String asset) {
        List<String[]> out = new ArrayList<>();
        try (InputStream in = context.getAssets().open(asset)) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                bytes.write(buffer, 0, n);
            }
            for (String line : bytes.toString("UTF-8").split("\n")) {
                String[] parts = line.trim().split("[|]", 2);
                if (parts.length == 2 && !parts[0].isEmpty()) {
                    out.add(parts);
                }
            }
        } catch (IOException e) {
            // the asset isn't there: nothing to offer
        }
        return out;
    }

    static String readSmallFile(File file) {
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] data = new byte[64];
            int n = in.read(data);
            return new String(data, 0, Math.max(n, 0)).trim();
        } catch (IOException e) {
            return null;
        }
    }

    static void writeSmallFile(File file, String text) throws IOException {
        try (OutputStream os = new FileOutputStream(file)) {
            os.write(text.getBytes());
        }
    }

    /**
     * HP3's interface texts follow the launcher's language: the translations (assets/hp3lang: HpMenu and SaveTips per
     * language) go into the game's System folder, and the language is written next to it for the engine. The edition's own
     * language (Russian) leaves no file.
     */
    private void applyHp3Language(File game) throws IOException {
        String[] files = getAssets().list("hp3lang");
        if (files != null) {
            byte[] buffer = new byte[64 * 1024];
            File system = Hp3Setup.systemDir(game);
            // An install that carries the retail English texts (HpDialog.int is the biggest of them) has the full English
            // HpMenu.int and SaveTips.int: the launcher's own English, made for an edition without it, would replace them.
            boolean retailEnglish = new File(system, "HpDialog.int").isFile();
            for (String name : files) {
                if (retailEnglish && name.toLowerCase(java.util.Locale.ROOT).endsWith(".int")) {
                    continue;
                }
                copyAsset("hp3lang/" + name, new File(system, name), buffer);
            }
        }
        File choice = new File(game, Hp3Setup.LANGUAGE_FILE);
        String code = Hp3Setup.gameLanguage(Tr.CODES[Tr.index()]);
        if (code == null) {
            choice.delete();
            return;
        }
        try (OutputStream os = new FileOutputStream(choice)) {
            os.write(code.getBytes("UTF-8"));
        }
    }

    /** Copies one asset into the game folder, replacing what is there (through a .part file, so a stop leaves no half file). */
    private void copyAsset(String path, File out, byte[] buffer) throws IOException {
        out.getParentFile().mkdirs();
        File temp = new File(out.getPath() + ".part");
        try (InputStream in = getAssets().open(path); OutputStream os = new FileOutputStream(temp)) {
            int n;
            while ((n = in.read(buffer)) > 0) {
                os.write(buffer, 0, n);
            }
        }
        if (out.exists()) {
            out.delete();
        }
        temp.renameTo(out);
    }

    /** Puts one language's files (voices, fonts, texts) into the game folder. */
    private void installLanguage(File gameDir, String code, String label, byte[] buffer) throws IOException {
        List<String> files = new ArrayList<>();
        collect(LANG_DIR + "/" + code, files);
        int done = 0;
        for (String path : files) {
            String relative = path.substring(LANG_DIR.length() + 1 + code.length() + 1);
            say(tr("Switching to ") + label + " " + (done + 1) + " / " + files.size() + "\n" + relative, done, files.size());
            copyAsset(path, new File(gameDir, relative), buffer);
            done++;
        }
        writeSmallFile(new File(gameDir, LANG_MARKER), code);
    }

    /**
     * An APK without packs: unpacks the zip the player chose (PREF_HD_ZIP) into the game folder, straight from the picker's stream
     * (no copy of the zip on the phone). Every .dds below a Textures folder in the zip goes to Textures/<the rest of its path>;
     * the files are listed in the manifest, so unticking the box takes them out again. Done once per zip (the marker).
     */
    private void importTextureZip(File gameDir, File marker, File manifest) throws IOException {
        String uriText = getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_HD_ZIP, null);
        // the whole marker: a content:// URI is longer than the 64 bytes readSmallFile reads, so the zip would be unpacked again
        // on every Play and the manifest would grow with it
        if (uriText == null || ("zip:" + uriText).equals(GamePacks.readSmall(marker))) {
            return;
        }
        Uri uri = Uri.parse(uriText);
        File textures = findIgnoringCase(gameDir, "Textures");
        StringBuilder installed = new StringBuilder();
        appendManifest(manifest, installed);
        int count;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException(tr("Could not open ") + displayName(this, uri));
            }
            count = unpackTextureZip(in, textures, installed);
        } catch (IOException | RuntimeException e) {
            saveManifest(manifest, installed); // half unpacked: what is already in the game folder stays removable
            throw e;
        }
        if (count == 0) {
            throw new IOException(displayName(this, uri) + tr(" has no Textures folder with .dds files in it"));
        }
        writeSmallFile(manifest, installed.toString());
        writeSmallFile(marker, "zip:" + uriText);
    }

    /**
     * The files one texture zip brings, into the game folder: every .dds at least a package folder below a Textures folder in it
     * (Textures/&lt;package&gt;/.../&lt;name&gt;.dds) goes to &lt;textures&gt;/&lt;the rest of its path&gt;, and its path is added to
     * {@code installed} (the manifest, so unticking the box takes the files out again). Returns how many files were written.
     * Shared by the chosen-zip import and the downloaded packs; {@code in} stays the caller's to close.
     */
    private int unpackTextureZip(InputStream in, File textures, StringBuilder installed) throws IOException {
        byte[] buffer = new byte[1 << 20];
        int count = 0;
        java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(new java.io.BufferedInputStream(in, 1 << 16));
        java.util.zip.ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
            String[] parts = entry.getName().replace('\\', '/').split("/");
            int at = -1;
            for (int i = 0; i < parts.length - 1 && at < 0; i++) {
                if (parts[i].equalsIgnoreCase("Textures")) {
                    at = i;
                }
            }
            // a .dds at least a package folder deep (Textures/<package>/.../<name>.dds)
            if (entry.isDirectory() || at < 0 || parts.length - at < 3 || !parts[parts.length - 1].toLowerCase(java.util.Locale.ROOT).endsWith(".dds")) {
                continue;
            }
            StringBuilder relative = new StringBuilder();
            for (int i = at + 1; i < parts.length; i++) {
                if (parts[i].isEmpty() || parts[i].equals("..")) {
                    relative = null;
                    break;
                }
                relative.append(i > at + 1 ? "/" : "").append(parts[i]);
            }
            if (relative == null) {
                continue;
            }
            say(tr("Installing textures ") + (count + 1) + "\n" + parts[parts.length - 1], count, count + 1);
            File target = new File(textures, relative.toString());
            target.getParentFile().mkdirs();
            try (OutputStream os = new FileOutputStream(target)) {
                int n;
                while ((n = zip.read(buffer)) > 0) {
                    os.write(buffer, 0, n);
                }
            }
            installed.append(textures.getName()).append('/').append(relative).append('\n');
            count++;
        }
        return count;
    }

    /**
     * Downloads the packs this language needs and does not have yet into hdDir(): the free space is checked against their total
     * first (the zip plus about twice that unpacked), then each zip is fetched and verified against the checksum GitHub lists for
     * it, and only then is that checksum written beside it as &lt;name&gt;.sha256 (so a zip without a sidecar is never installed).
     * A pack GitHub lists without a checksum is refused. Returns early when {@code p} cancelled the download; blocks, so call it
     * off the UI thread. Synchronized: the box's download and a Play pressed right after it must not write the same zip at once
     * (whoever comes second finds the zip already there).
     */
    private synchronized void fetchHdZips(String language, Updater.Progress p) throws IOException {
        List<String> missing = hdMissing(language);
        if (missing.isEmpty()) {
            return;
        }
        List<HdPack.Asset> assets = Updater.hdAssets();
        File dir = hdDir();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot make " + dir);
        }
        long bytes = 0;
        for (String name : missing) {
            HdPack.Asset a = HdPack.find(assets, name);
            if (a == null) {
                throw new IOException(tr("GitHub has no ") + name);
            }
            bytes += a.size;
        }
        if (!HdPack.enoughSpace(dir.getUsableSpace(), bytes)) {
            throw new IOException(tr("Not enough free space on the phone: the HD textures need ") + ((bytes + 524288) / 1048576)
                    + tr(" MB to download and about twice that unpacked."));
        }
        for (String name : missing) {
            HdPack.Asset a = HdPack.find(assets, name);
            if (a.sha256.isEmpty()) {
                throw new IOException(tr("GitHub lists no checksum for ") + name);
            }
            File zip = new File(dir, name);
            File sidecar = new File(dir, name + ".sha256");
            sidecar.delete();
            zip.delete(); // Updater.fetch moves the download into place: whatever is there has to go first
            if (Updater.fetch(a.url, zip, a.size, a.sha256, p) == null) {
                return; // cancelled; the partial file is already gone
            }
            writeSmallFile(sidecar, a.sha256);
        }
    }

    /**
     * Play: unpacks the downloaded zips the game folder's marker does not list yet, with the same unpacker the chosen zip goes
     * through, writes each one's name and checksum into the marker and deletes the zip and its sidecar. A zip whose unpacking
     * fails is kept and the marker keeps the packs that did go in, so the next Play tries that one again.
     */
    private void installHdZips(File gameDir, File manifest, String language) throws IOException {
        File markerFile = new File(gameDir, HD_MARKER);
        String marker = GamePacks.readText(markerFile);
        sweepHdZips(marker);
        File textures = findIgnoringCase(gameDir, "Textures");
        for (String name : HdPack.notInstalled(HdPack.wantedNames(language), marker)) {
            File zip = new File(hdDir(), name);
            File sidecar = new File(hdDir(), name + ".sha256");
            String sha = GamePacks.readSmall(sidecar);
            if (!zip.isFile() || sha == null || sha.isEmpty()) {
                continue; // not downloaded (or not verified): the box offers the download again
            }
            // the unpacked files land in the game folder, which is on another volume than files/hdpack: its own space is checked
            // here, before a single file is written (the .dds files come out to about twice the zip)
            long needed = 2 * zip.length();
            if (gameDir.getUsableSpace() < needed) {
                throw new IOException(((needed + 524288) / 1048576) + " MB "
                        + tr("of free space is needed in the game folder for the HD textures."));
            }
            StringBuilder installed = new StringBuilder();
            appendManifest(manifest, installed);
            int count;
            try (InputStream in = new java.io.FileInputStream(zip)) {
                count = unpackTextureZip(in, textures, installed);
            } catch (IOException | RuntimeException e) {
                saveManifest(manifest, installed); // half unpacked: what is already in the game folder stays removable
                throw e;
            }
            if (count == 0) {
                throw new IOException(name + tr(" has no Textures folder with .dds files in it"));
            }
            writeSmallFile(manifest, installed.toString());
            marker = HdPack.withInstalled(marker, name, sha);
            writeSmallFile(markerFile, marker);
            zip.delete();
            sidecar.delete();
        }
    }

    /** The manifest after a failed unpack: the files that did get written must stay listed, or unticking the box cannot remove
     *  them. A manifest that cannot be written is not worth a second error on top of the first one. */
    private static void saveManifest(File manifest, StringBuilder installed) {
        try {
            writeSmallFile(manifest, installed.toString());
        } catch (IOException e) {
            android.util.Log.e("flipendo", "could not write " + manifest + ": " + e);
        }
    }

    /** The manifest as it is, so the files a new pack brings are added to it and not instead of it (whole file: it has a line per file). */
    private static void appendManifest(File manifest, StringBuilder installed) {
        String old = GamePacks.readText(manifest);
        if (!old.isEmpty()) {
            installed.append(old);
            if (!old.endsWith("\n")) {
                installed.append('\n');
            }
        }
    }

    /**
     * Texture packs (the texture-overrides mod draws Textures/<package>/<group>/<name>.dds from the game folder): assets/texpacks/common
     * goes into the game folder as it is, and the main menu art of the game's language (menuart/ru for the Russian editions, else en)
     * replaces the previous language's, so one language's extra files (the Russian moontitle*.dds) never show in another. A self pack
     * carries them; for the game folder in use, whichever the player picked.
     */
    private void applyTexturePacks(File gameDir, boolean russian, boolean enabled) throws IOException {
        List<String> common = new ArrayList<>();
        collect("texpacks/common", common);
        String set = russian ? "ru" : "en";
        List<String> art = new ArrayList<>();
        collect("texpacks/menuart/" + set, art);
        File marker = new File(gameDir, ".flipendo-texpacks");
        File manifest = new File(gameDir, ".flipendo-texpacks.list"); // the files put in, relative to the game folder
        boolean carried = !common.isEmpty() || !art.isEmpty();
        if (!carried && enabled) {
            if (getSharedPreferences("setup", MODE_PRIVATE).getString(PREF_HD_ZIP, null) != null) {
                importTextureZip(gameDir, marker, manifest); // a zip the player chose himself
                return;
            }
            // the packs from GitHub: whatever is still missing is fetched (a switched language, zips cleared with the app's data),
            // then unpacked. A failure goes to the caller, which shows it on the splash.
            // The main pack is never fetched on its own here: a download that was interrupted (the process died) would otherwise
            // turn into 680 MB nobody asked for. Only the small menu art is fetched silently; the big one needs the box's
            // confirmation dialog, so the box goes off again and says so.
            if (hdMissing(set).contains(HdPack.MAIN)) {
                getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean(PREF_HD, false).apply();
                throw new IOException(tr("The HD textures were not downloaded. Tick \"HD textures\" again to download them."));
            }
            fetchHdZips(set, new Updater.Progress() {
                private long shown;
                public boolean update(long done, long total) {
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - shown > 250) {
                        shown = now;
                        int mb = (int) (done / 1048576), all = (int) (total / 1048576);
                        say(tr("Downloading the HD textures ") + mb + (all > 0 ? " / " + all : "") + " MB", mb, Math.max(all, 1));
                    }
                    return false;
                }
            });
            installHdZips(gameDir, manifest, set);
            return;
        }
        if (!enabled) {
            // switched off: what was put in comes out again, and the downloaded packs go with it. Under the lock fetchHdZips
            // holds, so a download the player cancelled but which is still finishing its file cannot write a zip into the
            // folder being emptied (cancel, untick, Play).
            synchronized (this) {
                new File(gameDir, HD_MARKER).delete();
                deleteTree(hdDir());
                String list = GamePacks.readSmall(manifest);
                if (list != null) {
                    String[] lines = list.split("\n");
                    int n = 0;
                    for (String relative : lines) {
                        say(tr("Removing the HD textures ") + (n + 1) + " / " + lines.length, n, lines.length);
                        if (!relative.isEmpty()) {
                            new File(gameDir, relative).delete();
                        }
                        n++;
                    }
                }
                manifest.delete();
                marker.delete();
            }
            return;
        }
        // done already for this APK's data and this language (the assets are compressed: no cheap size check per file)
        String state = readStamp() + "|" + set;
        if (state.equals(readSmallFile(marker)) && !art.isEmpty() && new File(findIgnoringCase(findIgnoringCase(gameDir, "Textures"), "MenuArt"),
                art.get(0).substring(art.get(0).lastIndexOf('/') + 1)).isFile()) {
            return;
        }
        byte[] buffer = new byte[1 << 20];
        File textures = findIgnoringCase(gameDir, "Textures");
        int total = common.size() + art.size();
        int done = 0;
        java.util.Set<String> commonArt = new java.util.HashSet<>(); // the common packs' own main menu art (lower case names)
        StringBuilder installed = new StringBuilder();
        for (String path : common) {
            String relative = path.substring("texpacks/common/Textures/".length());
            if (relative.toLowerCase(java.util.Locale.ROOT).startsWith("menuart/")) {
                commonArt.add(relative.substring("menuart/".length()).toLowerCase(java.util.Locale.ROOT));
            }
            File target = new File(textures, relative);
            installed.append(textures.getName()).append('/').append(relative).append('\n');
            say(tr("Installing textures ") + (done + 1) + " / " + total + "\n" + target.getName(), done, total);
            copyAsset(path, target, buffer);
            done++;
        }
        File menuArt = findIgnoringCase(textures, "MenuArt");
        File[] old = menuArt.listFiles();
        if (old != null) {
            for (File f : old) {
                // a leftover of the other language: not in this set, and not one the common packs (rewritten above) bring
                if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".dds") && !art.contains("texpacks/menuart/" + set + "/" + f.getName())
                        && !commonArt.contains(f.getName().toLowerCase(java.util.Locale.ROOT))) {
                    f.delete();
                }
            }
        }
        for (String path : art) {
            File target = new File(menuArt, path.substring(path.lastIndexOf('/') + 1));
            installed.append(textures.getName()).append('/').append(menuArt.getName()).append('/').append(target.getName()).append('\n');
            say(tr("Installing textures ") + (done + 1) + " / " + total + "\n" + target.getName(), done, total);
            copyAsset(path, target, buffer);
            done++;
        }
        writeSmallFile(manifest, installed.toString());
        writeSmallFile(marker, state);
    }

    private static String normalizeMod(String id) {
        return id == null || id.isEmpty() ? "none" : id;
    }

    /** The System folder inside the game folder (its case differs between installs). */
    private static File systemDir(File gameDir) {
        File[] children = gameDir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory() && child.getName().equalsIgnoreCase("system")) {
                    return child;
                }
            }
        }
        return new File(gameDir, "System");
    }

    private static void copyFile(File from, File to, byte[] buffer) throws IOException {
        to.getParentFile().mkdirs();
        try (InputStream in = new java.io.FileInputStream(from); OutputStream os = new FileOutputStream(to)) {
            int n;
            while ((n = in.read(buffer)) > 0) {
                os.write(buffer, 0, n);
            }
        }
    }

    /**
     * Puts a mod's packages into the System folder, or takes the mod out: the originals it replaced are kept in .mod-backup
     * and copied back. MOD_MARKER records what is installed. Called with the game data in place and the mod to have.
     */
    private String applyMod(File gameDir, String wanted, byte[] buffer) throws IOException {
        String before = normalizeMod(readSmallFile(new File(gameDir, MOD_MARKER)));
        installMod(gameDir, wanted, buffer); // an exception here: the mod itself could not be switched
        String now = normalizeMod(readSmallFile(new File(gameDir, MOD_MARKER)));
        // The saved games follow the set that is in the System folder, as a step of their own: when it fails the mod is in place all
        // the same (the message says which of the two went wrong), and the next start tries the saved games again.
        File saveMarker = new File(gameDir, SAVE_SET_MARKER);
        String saves = readSmallFile(saveMarker);
        saves = saves == null || saves.trim().isEmpty() ? before : normalizeMod(saves);
        if (saves.equals(now)) {
            return null;
        }
        try {
            android.util.Log.i("flipendo", "saved games: " + saves + " -> " + now);
            SaveSets.swap(gameDir, saves, now, AppPaths.configFile(".selfpack-autoload"));
            writeSmallFile(saveMarker, now);
            return null;
        } catch (IOException e) {
            android.util.Log.e("flipendo", "the saved games could not be swapped: " + e);
            return e.getMessage() != null ? e.getMessage() : e.toString();
        }
    }

    /** Puts the packages of the wanted mod into the System folder (the originals kept in MOD_BACKUP) and records it in MOD_MARKER. */
    private void installMod(File gameDir, String wanted, byte[] buffer) throws IOException {
        List<String[]> mods = readMods(this);
        File marker = new File(gameDir, MOD_MARKER);
        String current = normalizeMod(readSmallFile(marker));
        wanted = normalizeMod(wanted);
        boolean known = false;
        for (String[] m : mods) {
            known |= m[0].equals(wanted);
        }
        if (!known) {
            if (wanted.equals(current)) {
                return; // installed by a self pack and not carried by this APK (a plain update): it stays as it is
            }
            wanted = "none"; // a mod this APK doesn't carry
        }
        File system = systemDir(gameDir);
        File backups = new File(gameDir, MOD_BACKUP);
        if (current.equals(wanted) && !wanted.equals("none")) {
            // still in place? A game copied over again brings the originals back: then the mod goes in again
            for (String[] p : modPackages(wanted)) {
                File target = findIgnoringCase(system, p[0]);
                long size = p[2].equals("file") ? new File(p[1]).length() : -1;
                if (!target.exists() || (size >= 0 && target.length() != size)) {
                    android.util.Log.i("flipendo", "mod " + wanted + ": " + p[0] + " was replaced, installing the mod again");
                    deleteTree(new File(backups, wanted));
                    current = "none";
                    break;
                }
            }
        }
        if (current.equals(wanted)) {
            return;
        }
        if (!current.equals("none")) {
            File[] originals = new File(backups, current).listFiles();
            if (originals != null) {
                for (File original : originals) {
                    say(tr("Restoring ") + original.getName(), 0, 1);
                    copyFile(original, findIgnoringCase(system, original.getName()), buffer);
                }
            }
        }
        if (!wanted.equals("none")) {
            List<String[]> files = modPackages(wanted);
            int done = 0;
            for (String[] p : files) {
                String name = p[0];
                say(tr("Installing the mod ") + (done + 1) + " / " + files.size() + "\n" + name, done, files.size());
                File target = findIgnoringCase(system, name);
                File backup = new File(new File(backups, wanted), target.getName());
                if (target.exists() && !backup.exists()) {
                    copyFile(target, backup, buffer);
                }
                if (p[2].equals("asset")) {
                    copyAsset(p[1], target, buffer);
                } else {
                    File temp = new File(target.getPath() + ".part");
                    copyFile(new File(p[1]), temp, buffer);
                    target.delete();
                    temp.renameTo(target);
                }
                done++;
            }
        }
        writeSmallFile(marker, wanted);
    }

    /**
     * Self pack: puts the game data in place. The files that all languages share are unpacked when the APK's data changes
     * (they replace what is there, but never the saves); the language files are copied when the wanted language is not the
     * installed one (the launcher's game card writes the choice, CHOSEN_LANG).
     */
    /** A self pack that carries Harry Potter 2 (assets/hp2data) unpacks it into FlipendoHP2 once, when the data changes (its stamp);
     *  the player's saves are never replaced. */
    private void installHp2Data() {
        installBundle(HP2_BUNDLE, new File(AppPaths.gameDir("hp2")), tr("Installing Harry Potter 2 "), tr("Installing Harry Potter 2 failed: "));
    }

    /** Unpacks a game the self pack carries (assets/<bundle>, with a .stamp) into gameDir, once per stamp; the player's saves stay. */
    private void installBundle(String bundle, File gameDir, String installing, String failed) {
        String stamp;
        try (InputStream in = getAssets().open(bundle + "/.stamp")) {
            byte[] data = new byte[64];
            int n = in.read(data);
            stamp = new String(data, 0, Math.max(n, 0)).trim();
        } catch (IOException e) {
            return; // this APK does not carry the game
        }
        File marker = new File(gameDir, MARKER);
        if (marker.exists() && stamp.equals(readSmallFile(marker))) {
            return;
        }
        try {
            List<String> files = new ArrayList<>();
            collect(bundle, files);
            byte[] buffer = new byte[1 << 20];
            int done = 0;
            for (String path : files) {
                String relative = path.substring(bundle.length() + 1);
                done++;
                if (relative.equals(".stamp")) {
                    continue;
                }
                File out = new File(gameDir, relative);
                say(installing + done + " / " + files.size() + "\n" + relative, done, files.size());
                if (out.exists() && relative.toLowerCase().startsWith("save/")) {
                    continue; // the player's saves stay
                }
                copyAsset(path, out, buffer);
            }
            writeSmallFile(marker, stamp);
        } catch (IOException e) {
            android.util.Log.e("flipendo", "installing " + bundle + " failed: " + e);
            say(failed + e.getMessage(), 0, 1);
            try {
                Thread.sleep(8000);
            } catch (InterruptedException ignored) {
            }
        }
    }

    private void installGameData() {
        String stamp = readStamp();
        if (stamp == null) {
            return; // not a self pack
        }
        File gameDir = new File(AppPaths.gameDir("hp1"));
        File marker = new File(gameDir, MARKER);
        try {
            List<String[]> languages = readPackLanguages(this);
            String installed = readSmallFile(new File(gameDir, LANG_MARKER));
            // the edition to have: the chosen one; the text translation goes over the base edition
            String wanted = chosenLanguage(this);
            if ((isTextLang(wanted) || VOICE_LANG.equals(wanted)) && !languages.isEmpty()) {
                wanted = languages.get(0)[0];
            }
            String label = wanted;
            boolean known = false;
            for (String[] l : languages) {
                if (l[0].equals(wanted)) {
                    known = true;
                    label = l[1];
                }
            }
            if (!known && !languages.isEmpty()) {
                wanted = languages.get(0)[0]; // never installed, or a language this APK doesn't have: the base one
                label = languages.get(0)[1];
            }
            boolean dataCurrent = marker.exists() && stamp.equals(readSmallFile(marker));
            byte[] buffer = new byte[1 << 20];

            if (!dataCurrent) {
                List<String> files = new ArrayList<>();
                collect(BUNDLE, files);
                int done = 0;
                for (String path : files) {
                    String relative = path.substring(BUNDLE.length() + 1);
                    if (relative.equals(".stamp")) {
                        done++;
                        continue;
                    }
                    File out = new File(gameDir, relative);
                    say(tr("Installing game data ") + (done + 1) + " / " + files.size() + "\n" + relative, done, files.size());
                    // saves of the player are never replaced; everything else is the APK's version
                    boolean keep = out.exists() && relative.toLowerCase().startsWith("save/");
                    if (!keep) {
                        copyAsset(path, out, buffer);
                    }
                    done++;
                }
                if (!languages.isEmpty()) {
                    installLanguage(gameDir, wanted, label, buffer);
                }
                // the .int files were just replaced by the originals: the text translation is put in again after this
                File[] stale = new File(gameDir, TEXT_BACKUP).listFiles();
                if (stale != null) {
                    for (File f : stale) {
                        f.delete();
                    }
                }
                new File(gameDir, TEXT_MARKER).delete();
                new File(gameDir, TEXT_LANG_MARKER).delete();
                // the mod's packages were just replaced by the originals: begin() puts the mod in again
                new File(gameDir, MOD_MARKER).delete();
                deleteTree(new File(gameDir, MOD_BACKUP));
                writeSmallFile(marker, stamp);
            } else {
                if (!languages.isEmpty() && !wanted.equals(installed)) {
                    installLanguage(gameDir, wanted, label, buffer);
                }
            }
        } catch (IOException e) {
            android.util.Log.e("flipendo", "installing game data failed: " + e);
            say(tr("Installing the game data failed: ") + e.getMessage(), 0, 1);
            try {
                Thread.sleep(8000);
            } catch (InterruptedException ignored) {
            }
        }
    }
}
