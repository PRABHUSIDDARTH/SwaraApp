package com.psthetech.swara.desktop;

import com.psthetech.swara.lan.LanLibrary;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;

/** Finds a remembered phone whose address changed. Only the device with the saved certificate is accepted. */
final class Discovery {
    private Discovery() {}

    static LanLibrary.Peer find(String saved) throws IOException, InterruptedException {
        List<Callable<LanLibrary.Peer>> probes = new ArrayList<>();
        for (String own : LanLibrary.localAddresses()) {
            String prefix = own.substring(0, own.lastIndexOf('.') + 1);
            for (int host = 1; host < 255; host++) {
                String address = prefix + host;
                probes.add(() -> {
                    LanLibrary.Peer peer = LanLibrary.Peer.restore(saved, address).connectWithin(5000);
                    if (peer.list().isEmpty()) throw new IOException("Not this one.");
                    return LanLibrary.Peer.restore(saved, address);
                });
            }
        }
        if (probes.isEmpty()) throw new IOException("Join a local network first.");
        var pool = Executors.newFixedThreadPool(64);
        try {
            return pool.invokeAny(probes);
        } catch (ExecutionException e) {
            throw new IOException("Phone not found on this network.");
        } finally {
            pool.shutdownNow();
        }
    }
}
