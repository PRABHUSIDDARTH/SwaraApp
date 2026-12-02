package com.psthetech.swara.ui.sharing;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import android.os.Build;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.psthetech.swara.lan.LanLibrary;
import com.psthetech.swara.ui.MainActivity;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PhoneSharingServiceTest {
    @Test public void pairedLibraryStaysReachableWhenActivityStops() throws Exception {
        List<String> addresses = LanLibrary.localAddresses();
        assumeFalse("Connect the phone to Wi-Fi to test background sharing.", addresses.isEmpty());
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        var context = instrumentation.getTargetContext();
        String permission = Build.VERSION.SDK_INT >= 33
                ? android.Manifest.permission.READ_MEDIA_AUDIO : android.Manifest.permission.READ_EXTERNAL_STORAGE;
        instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(), permission);
        var state = new AtomicReference<PhoneSharingService.State>();
        var started = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        androidx.lifecycle.Observer<PhoneSharingService.State> observer = update -> {
            if (update.phase == PhoneSharingService.Phase.SHARING) {
                state.set(update);
                started.countDown();
            } else if (update.phase == PhoneSharingService.Phase.IDLE && state.get() != null) {
                stopped.countDown();
            }
        };
        instrumentation.runOnMainSync(() -> PhoneSharingService.state().observeForever(observer));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> PhoneSharingService.start(activity, addresses.get(0)));
            assertTrue("Sharing service did not start", started.await(20, TimeUnit.SECONDS));
            var session = state.get();
            LanLibrary.Peer peer = LanLibrary.Peer.pair(session.address, session.code);
            int initial = peer.list().size();
            scenario.moveToState(Lifecycle.State.CREATED);
            org.junit.Assert.assertEquals(initial, peer.list().size());
        } finally {
            instrumentation.runOnMainSync(() -> PhoneSharingService.stop(context));
            try {
                if (state.get() != null) assertTrue("Sharing listener did not stop", stopped.await(10, TimeUnit.SECONDS));
            } finally {
                instrumentation.runOnMainSync(() -> PhoneSharingService.state().removeObserver(observer));
            }
        }
    }
}
