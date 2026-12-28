package com.transiva.app;

import org.json.JSONObject;

/** Separates device enrollment and send preconditions from the chat screen. */
final class E2eeDeviceReadiness {
    private E2eeDeviceReadiness() {}

    static boolean requiresTransfer(String local, String remote) {
        return remote != null && !remote.isEmpty() && !remote.equals(local);
    }

    static boolean prepare(E2eeLocalStore local, JSONObject state, String enrollment) throws Exception {
        String own = E2eeProtocol.fingerprint(local.identity);
        boolean enrolled = own.equals(enrollment) && !requiresTransfer(own,state.optString("own_fingerprint"));
        // Clear any previously cached enrollment before evaluating a new probe.
        state.put("registered_device",enrolled ? own : "");
        JSONObject key=state.optJSONObject("peer_key");
        String peer=state.optString("peer");
        if (!enrolled || key==null || !peer.matches("[1-9][0-9]*")) return false;
        local.confirm(peer,key);
        return true;
    }

    static void requireWritable(boolean active, boolean blocked, JSONObject state) {
        if (!active || state==null || !state.optBoolean("enabled"))
            throw new SecurityException("Chat aman sedang disiapkan. Coba lagi.");
        if (!state.optBoolean("writable"))
            throw new SecurityException("Percakapan ini hanya dapat dibaca.");
        if (blocked)
            throw new SecurityException("Periksa identitas perangkat melalui banner keamanan chat.");
        if (state.optString("registered_device").isEmpty())
            throw new SecurityException("Perangkat ini sedang didaftarkan. Coba lagi.");
        if (state.optJSONObject("peer_key")==null)
            throw new SecurityException("Perangkat kontak belum terdaftar. Minta kontak membuka aplikasi.");
    }
}
