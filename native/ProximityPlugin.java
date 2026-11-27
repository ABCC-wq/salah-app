package sa.salah.counter;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Display;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.ArrayList;
import java.util.List;

/**
 * Streams the phone's proximity sensor to the web layer as "change" events:
 * {distance, maxRange, src}, in cm. The page decides what counts as near, so
 * the distance slider in Settings can move the line.
 *
 * Three things make it work on phones that hand ordinary apps a single cached
 * reading and never switch the sensor on (seen on a Galaxy Note 20 Ultra,
 * whose under-display sensor shows a green dot only while it is active):
 *
 *  1. It holds a PROXIMITY_SCREEN_OFF_WAKE_LOCK, the route phone calls use, so
 *     the system powers the sensor exactly as it does in a call. As in a call,
 *     the screen goes dark while something is over the sensor.
 *  2. It listens on every proximity sensor the phone lists, wake-up and
 *     non-wake-up, not only the default one.
 *  3. With that wake lock held, the display going dark while the phone stays
 *     interactive can only mean the sensor saw something near. That is sent as
 *     a reading too (src "display"), so a count still happens even if no
 *     sensor ever reports to apps. The power button makes the phone
 *     non-interactive first, so locking the phone is never counted.
 *
 * Copied into the generated Android project by patch-android.py, which also
 * registers it in MainActivity. The package line is rewritten there to match.
 */
@CapacitorPlugin(name = "Proximity")
public class ProximityPlugin extends Plugin implements SensorEventListener, DisplayManager.DisplayListener {

    private SensorManager manager;
    private PowerManager power;
    private DisplayManager displays;
    private Sensor primary;
    private final List<Sensor> sensors = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock screenOffLock;

    private boolean running = false;     // the page asked for readings
    private boolean wantScreenOff = true;
    private boolean attached = false;    // listeners are registered
    private int listening = 0;           // sensors that accepted a listener
    private int lastDisplayState = Display.STATE_UNKNOWN;

    @Override
    public void load() {
        Context ctx = getContext();
        manager = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        power = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        displays = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
        if (manager != null) {
            primary = manager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
            List<Sensor> list = manager.getSensorList(Sensor.TYPE_PROXIMITY);
            if (primary != null) sensors.add(primary);
            if (list != null) {
                for (Sensor s : list) if (!sensors.contains(s)) sensors.add(s);
            }
        }
    }

    private boolean screenOffSupported() {
        return power != null && power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK);
    }

    private float maxRange() {
        if (primary != null) return primary.getMaximumRange();
        return sensors.isEmpty() ? 5f : sensors.get(0).getMaximumRange();
    }

    @PluginMethod
    public void info(PluginCall call) {
        JSObject out = new JSObject();
        out.put("available", !sensors.isEmpty() || screenOffSupported());
        out.put("screenOff", screenOffSupported());
        out.put("maxRange", maxRange());
        out.put("name", primary != null ? primary.getName() : (sensors.isEmpty() ? "" : sensors.get(0).getName()));
        JSArray list = new JSArray();
        for (Sensor s : sensors) {
            JSObject o = new JSObject();
            o.put("name", s.getName());
            o.put("vendor", s.getVendor());
            o.put("wake", s.isWakeUpSensor());
            o.put("maxRange", s.getMaximumRange());
            list.put(o);
        }
        out.put("sensors", list);
        call.resolve(out);
    }

    @PluginMethod
    public void start(PluginCall call) {
        if (sensors.isEmpty() && !screenOffSupported()) {
            call.reject("This phone has no proximity sensor", "UNAVAILABLE");
            return;
        }
        running = true;
        wantScreenOff = call.getBoolean("screenOff", true);
        attach();
        JSObject out = new JSObject();
        out.put("listening", listening);
        out.put("screenOff", screenOffLock != null && screenOffLock.isHeld());
        call.resolve(out);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        running = false;
        detach();
        call.resolve();
    }

    // Nothing stays on in the background: off when the app pauses, back on
    // when it returns, if the page still wants readings.
    @Override
    protected void handleOnPause() {
        detach();
    }

    @Override
    protected void handleOnResume() {
        if (running) attach();
    }

    @Override
    protected void handleOnDestroy() {
        running = false;
        detach();
    }

    private synchronized void attach() {
        if (!attached) {
            listening = 0;
            if (manager != null) {
                for (Sensor s : sensors) {
                    if (manager.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)) listening++;
                }
            }
            if (displays != null) {
                lastDisplayState = displayState();
                displays.registerDisplayListener(this, main);
            }
            attached = true;
        }
        if (wantScreenOff && screenOffSupported()) {
            if (screenOffLock == null) {
                screenOffLock = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "salah:proximity");
                screenOffLock.setReferenceCounted(false);
            }
            if (!screenOffLock.isHeld()) screenOffLock.acquire();
        }
    }

    private synchronized void detach() {
        if (attached) {
            if (manager != null) manager.unregisterListener(this);
            if (displays != null) displays.unregisterDisplayListener(this);
            attached = false;
        }
        // if something is still over the sensor, keep the screen dark until it moves away
        if (screenOffLock != null && screenOffLock.isHeld()) {
            screenOffLock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY);
        }
    }

    private int displayState() {
        Display d = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        return d == null ? Display.STATE_UNKNOWN : d.getState();
    }

    private void send(float distance, float max, String src) {
        JSObject out = new JSObject();
        out.put("distance", distance);
        out.put("maxRange", max);
        out.put("src", src);
        notifyListeners("change", out);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        send(event.values[0], event.sensor.getMaximumRange(), event.sensor.getName());
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {}

    @Override
    public void onDisplayAdded(int displayId) {}

    @Override
    public void onDisplayRemoved(int displayId) {}

    @Override
    public void onDisplayChanged(int displayId) {
        if (displayId != Display.DEFAULT_DISPLAY || screenOffLock == null || !screenOffLock.isHeld()) return;
        int state = displayState();
        if (state == lastDisplayState) return;
        lastDisplayState = state;
        if (state == Display.STATE_OFF) {
            if (power != null && power.isInteractive()) send(0f, maxRange(), "display");
        } else if (state == Display.STATE_ON) {
            send(maxRange(), maxRange(), "display");
        }
    }
}
