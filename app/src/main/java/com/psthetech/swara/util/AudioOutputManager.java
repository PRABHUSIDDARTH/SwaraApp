package com.psthetech.swara.util;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.psthetech.swara.domain.model.AudioOutputDevice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lists connected audio outputs. Android’s system picker owns media route selection.
 */
public class AudioOutputManager {

    private static final String TAG = "AudioOutputManager";
    private static volatile AudioOutputManager instance;

    private final Context appContext;
    private final AudioManager audioManager;
    private final Handler mainHandler;

    private final MutableLiveData<List<AudioOutputDevice>> availableOutputs = new MutableLiveData<>(new ArrayList<>());

    private AudioDeviceCallback deviceCallback;
    private BroadcastReceiver hardwareReceiver;
    private boolean isRegistered = false;

    public static AudioOutputManager getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (AudioOutputManager.class) {
                if (instance == null) {
                    instance = new AudioOutputManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public AudioOutputManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        this.mainHandler = new Handler(Looper.getMainLooper());

        registerCallbacks();
        refreshAudioDevices();
    }

    /**
     * Registers AudioDeviceCallback and BroadcastReceiver for hardware plug/unplug events.
     */
    public synchronized void registerCallbacks() {
        if (isRegistered) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioManager != null) {
            deviceCallback = new AudioDeviceCallback() {
                @Override
                public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                    Log.d(TAG, "Audio devices added, refreshing output list");
                    mainHandler.post(AudioOutputManager.this::refreshAudioDevices);
                }

                @Override
                public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                    Log.d(TAG, "Audio devices removed, refreshing output list");
                    mainHandler.post(AudioOutputManager.this::refreshAudioDevices);
                }
            };
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler);
        }

        // Hardware intent receiver for older/additional broadcast triggers
        hardwareReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent != null ? intent.getAction() : null;
                Log.d(TAG, "Received audio hardware broadcast: " + action);
                refreshAudioDevices();
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        filter.addAction(Intent.ACTION_HEADSET_PLUG);
        appContext.registerReceiver(hardwareReceiver, filter);

        isRegistered = true;
    }

    /**
     * Unregisters callbacks to avoid memory leaks.
     */
    public synchronized void unregisterCallbacks() {
        if (!isRegistered) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioManager != null && deviceCallback != null) {
            audioManager.unregisterAudioDeviceCallback(deviceCallback);
            deviceCallback = null;
        }

        if (hardwareReceiver != null) {
            try {
                appContext.unregisterReceiver(hardwareReceiver);
            } catch (Exception ignored) {}
            hardwareReceiver = null;
        }

        isRegistered = false;
    }

    /** Lists available audio sinks without inferring which one carries the media session. */
    public synchronized void refreshAudioDevices() {
        if (audioManager == null) return;
        Map<String, AudioOutputDevice> deduplicated = new LinkedHashMap<>();
        for (AudioDeviceInfo info : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (!info.isSink() || info.getType() == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) continue;
            AudioOutputDevice.OutputType type = AudioOutputDevice.mapDeviceInfoType(info.getType());
            if (type == AudioOutputDevice.OutputType.UNKNOWN) continue;

            String name = AudioOutputDevice.resolveDeviceName(info, type);
            String key = type.name() + ":" + name.toLowerCase(Locale.ROOT);
            if (!deduplicated.containsKey(key)) {
                deduplicated.put(key, new AudioOutputDevice(String.valueOf(info.getId()), name,
                        type, false, true, info.getType(), info));
            }
        }
        List<AudioOutputDevice> devices = new ArrayList<>(deduplicated.values());
        if (Looper.myLooper() == Looper.getMainLooper()) availableOutputs.setValue(devices);
        else availableOutputs.postValue(devices);
    }

    public LiveData<List<AudioOutputDevice>> getAvailableOutputs() {
        return availableOutputs;
    }
}
