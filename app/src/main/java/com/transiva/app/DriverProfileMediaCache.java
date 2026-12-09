package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Keeps last known valid profile/document URLs so transient empty API fields do not blank the UI. */
public final class DriverProfileMediaCache {
    private static final String PREF = "driver_profile_media_cache_v1";
    private DriverProfileMediaCache() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static String userKey(SessionManager session) {
        if (session == null) return "driver";
        String id = clean(session.getId());
        if (id.isEmpty()) id = clean(session.getUsername());
        return id.isEmpty() ? "driver" : id.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    public static String resolve(Context c, SessionManager session, String field, String incoming) {
        String key = userKey(session) + ":" + field;
        String value = clean(incoming);
        if (!value.isEmpty()) {
            prefs(c).edit().putString(key, value).apply();
            return value;
        }
        return clean(prefs(c).getString(key, ""));
    }

    static String absoluteUrl(String value) {
        String path=clean(value);
        if (path.isEmpty() || "null".equalsIgnoreCase(path)) return "";
        if (path.startsWith("https://") || path.startsWith("http://")) return path;
        while (path.startsWith("/")) path=path.substring(1);
        return "https://transiva.my.id/" + (path.startsWith("uploads/")?"server/":"") + path;
    }

    static boolean fetchAvatar(Context context,SessionManager session,DriverUiScope scope,
                               java.util.function.Consumer<String> show) {
        return scope.execute(()->{
            com.transiva.app.driver.data.DriverApiClient api=new com.transiva.app.driver.data.DriverApiClient(session);
            try {
                org.json.JSONObject profile=api.get(DriverProfileActivityLayer1.PROFILE_ENDPOINT+System.currentTimeMillis())
                        .body.optJSONObject("profile");
                if (profile!=null) {
                    String photo=CallPeerIdentity.first(profile.optString("driver_photo"),profile.optString("profile_photo"));
                    scope.post(()->show.accept(resolve(context,session,"driver_photo",photo)));
                }
            } catch (Exception ignored) {
                // Keep the existing placeholder if the profile request fails.
            } finally { api.shutdown(); }
        });
    }

    public static void clearFor(Context c, SessionManager session) {
        String prefix = userKey(session) + ":";
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = p.edit();
        for (String key : p.getAll().keySet()) if (key.startsWith(prefix)) e.remove(key);
        e.apply();
    }

    private static String clean(String s) { return s == null || "null".equalsIgnoreCase(s.trim()) ? "" : s.trim(); }
}
