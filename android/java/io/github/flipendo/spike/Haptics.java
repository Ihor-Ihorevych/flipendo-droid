package io.github.flipendo.spike;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.InputDevice;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Vibration for what the player should feel (a hit, a hard landing; KW::Haptic for HP1 and HP2, hp3_world::haptics for HP3). It goes to a
 * gamepad's motors when a gamepad is in use and has some, else to the phone. Our own addition: the original games have none.
 */
final class Haptics {
    private Haptics() {}

    /** The kinds the engines send (KW::HapticKind, hp3_world::haptics): a hit that cost health, a hard landing after a fall. */
    static final int DAMAGE = 1, LANDED = 2;

    private static long lastAt;
    private static long pulseUntil; // when the running pulse ends: a button's tick would cut it short

    /**
     * Makes one pulse: strength 0 to 1000. A gamepad in use with a vibrator gets it, otherwise the phone does.
     * Safe from any thread; a phone or a pad without a vibrator is simply silent.
     */
    static void pulse(Context context, int kind, int strengthThousandths, boolean padInUse) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastAt < 60) {
            return; // two events in one blink are one buzz
        }
        lastAt = now;
        float s = Math.max(0, Math.min(1000, strengthThousandths)) / 1000f;
        // a hit is longer and heavier than a landing of the same strength
        int ms = kind == DAMAGE ? 40 + Math.round(170 * s) : 25 + Math.round(120 * s);
        int amplitude = kind == DAMAGE ? 70 + Math.round(185 * s) : 50 + Math.round(170 * s);
        pulseUntil = now + ms;
        try {
            if (padInUse) {
                List<Vibrator> pads = gamepadVibrators();
                if (!pads.isEmpty()) {
                    for (Vibrator v : pads) {
                        vibrate(v, ms, amplitude);
                    }
                    return;
                }
            }
            vibrate(phone(context), ms, amplitude);
        } catch (RuntimeException e) {
            android.util.Log.w("flipendo", "vibration: " + e);
        }
    }

    /** Settings > Vibration as saved, for the pads of the PS1 and PS2 tabs (the PC games' overlay keeps it in FlipendoActivity.vibration). */
    static boolean enabled(Context context) {
        return context.getSharedPreferences("flipendo", Context.MODE_PRIVATE).getBoolean("vibration", true);
    }

    /**
     * The tick of an on-screen button, on the phone's vibrator. It drives the motor itself (the VIBRATE permission) and not
     * View.performHapticFeedback, which stays silent while the phone's own touch vibration is off; Settings > Vibration switches it.
     */
    static void touch(View view) {
        if (android.os.SystemClock.uptimeMillis() < pulseUntil) {
            return;
        }
        try {
            vibrate(phone(view.getContext()), 30, 150);
        } catch (RuntimeException e) {
            android.util.Log.w("flipendo", "vibration: " + e);
        }
    }

    /** The short buzz of Settings > Vibration when it is switched on. */
    static void test(Context context, boolean padInUse) {
        lastAt = 0;
        pulse(context, DAMAGE, 500, padInUse);
    }

    private static void vibrate(Vibrator v, int ms, int amplitude) {
        if (v == null || !v.hasVibrator()) {
            return;
        }
        v.vibrate(VibrationEffect.createOneShot(ms, v.hasAmplitudeControl() ? amplitude : VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private static Vibrator phone(Context context) {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager manager = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return manager != null ? manager.getDefaultVibrator() : null;
        }
        return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }

    /** The vibrators (rumble motors) of the connected gamepads. */
    @SuppressWarnings("deprecation")
    private static List<Vibrator> gamepadVibrators() {
        List<Vibrator> out = new ArrayList<>();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null) {
                continue;
            }
            int sources = device.getSources();
            if ((sources & InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD && (sources & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) {
                continue;
            }
            Vibrator v = Build.VERSION.SDK_INT >= 31 ? device.getVibratorManager().getDefaultVibrator() : device.getVibrator();
            if (v != null && v.hasVibrator()) {
                out.add(v);
            }
        }
        return out;
    }
}
