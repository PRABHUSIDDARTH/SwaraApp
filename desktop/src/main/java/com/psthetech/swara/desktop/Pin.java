package com.psthetech.swara.desktop;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Keeps a window on every workspace. Java has no API for this, so the window manager is asked. */
final class Pin {
    private Pin() {}

    /** Call off the UI thread. Returns false when this desktop could not apply the change. */
    static boolean set(String title, boolean pinned) {
        try {
            if (System.getenv("HYPRLAND_INSTANCE_SIGNATURE") != null) return hyprland(title, pinned);
            run("wmctrl", "-F", "-r", title, "-b", (pinned ? "add" : "remove") + ",sticky");
            return true;
        } catch (IOException | org.json.JSONException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static JSONObject find(String title) throws IOException, InterruptedException {
        JSONArray clients = new JSONArray(run("hyprctl", "clients", "-j"));
        for (int i = 0; i < clients.length(); i++) {
            JSONObject client = clients.getJSONObject(i);
            if (title.equals(client.optString("title")) && client.optLong("pid") == ProcessHandle.current().pid()) {
                return client;
            }
        }
        throw new IOException("Window not found.");
    }

    private static boolean hyprland(String title, boolean pinned) throws IOException, InterruptedException {
        JSONObject window = find(title);
        String target = "address:" + window.getString("address");
        if (window.optBoolean("pinned") == pinned) return true;
        // Lua configurations and classic configurations take different dispatcher syntax; try both.
        if (!window.optBoolean("floating")) {
            attempt("hl.dsp.window.float({ action = \"enable\", window = \"" + target + "\" })");
            if (!find(title).optBoolean("floating")) attempt("setfloating", target);
        }
        attempt("hl.dsp.window.pin({ window = \"" + target + "\" })");
        if (find(title).optBoolean("pinned") != pinned) attempt("pin", target);
        return find(title).optBoolean("pinned") == pinned;
    }

    private static void attempt(String... dispatcher) throws InterruptedException {
        String[] command = new String[dispatcher.length + 2];
        command[0] = "hyprctl";
        command[1] = "dispatch";
        System.arraycopy(dispatcher, 0, command, 2, dispatcher.length);
        try { run(command); } catch (IOException ignored) { }
    }

    private static String run(String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (!process.waitFor(3, TimeUnit.SECONDS) || process.exitValue() != 0) {
            process.destroy();
            throw new IOException(output);
        }
        return output;
    }
}
