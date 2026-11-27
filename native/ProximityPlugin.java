package sa.salah.counter;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Streams the phone's proximity sensor to the web layer.
 *
 * Sends raw readings as "change" events ({distance, maxRange}, in cm) and
 * leaves the near/far decision to the page, so the distance slider in
 * Settings can set the threshold. Most phones have binary sensors that only
 * ever report 0 or maxRange; on those the threshold makes no difference and
 * the page says so.
 *
 * Copied into the generated Android project by patch-android.py, which also
 * registers it in MainActivity. The package line is rewritten there to match.
 */
@CapacitorPlugin(name = "Proximity")
public class ProximityPlugin extends Plugin implements SensorEventListener {

    private SensorManager manager;
    private Sensor sensor;
    private boolean running = false;          // the page asked for readings
    private boolean registered = false;       // the hardware listener is on

    @Override
    public void load() {
        manager = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
        sensor = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
    }

    @PluginMethod
    public void info(PluginCall call) {
        JSObject out = new JSObject();
        out.put("available", sensor != null);
        if (sensor != null) {
            out.put("maxRange", sensor.getMaximumRange());
            out.put("name", sensor.getName());
        }
        call.resolve(out);
    }

    @PluginMethod
    public void start(PluginCall call) {
        if (sensor == null) {
            call.reject("This phone has no proximity sensor", "UNAVAILABLE");
            return;
        }
        running = true;
        if (!attach()) {
            running = false;
            call.reject("The proximity sensor could not be started", "START_FAILED");
            return;
        }
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        running = false;
        detach();
        call.resolve();
    }

    // The hardware follows the activity: off while the app is in the
    // background, back on when it returns, if the page still wants it.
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

    private boolean attach() {
        if (!registered && manager != null && sensor != null) {
            registered = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
        }
        return registered;
    }

    private void detach() {
        if (registered && manager != null) manager.unregisterListener(this);
        registered = false;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        JSObject out = new JSObject();
        out.put("distance", event.values[0]);
        out.put("maxRange", sensor.getMaximumRange());
        notifyListeners("change", out);
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {}
}
