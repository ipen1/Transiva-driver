package com.transiva.app.driver.data;

import android.content.Context;
import android.util.Log;

import com.transiva.app.DeviceIdentityManager;
import com.transiva.app.DriverNetworkExecutor;
import com.transiva.app.DriverHttpTransport;
import com.transiva.app.DriverCircuitBreaker;
import com.transiva.app.DriverRetryPolicy;
import com.transiva.app.DriverTlsPinning;
import com.transiva.app.SessionManager;
import com.transiva.app.TransivaDriverCrashReporter;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;

public final class DriverApiClient {
    public static final class Result {
        public final int status;
        public final JSONObject body;
        Result(int status, JSONObject body) { this.status = status; this.body = body; }
    }

    public static final class ApiException extends Exception {
        public final int status;
        public final String code;
        ApiException(int status, String code, String message, Throwable cause) {
            super(message, cause); this.status = status; this.code = code;
        }
    }

    private static final String TAG = "DriverApiClient";
    private static final String BASE_URL = com.transiva.app.DriverApiConfig.BASE_URL;
    private static final int MAX_ATTEMPTS = 4;
    private final SessionManager session;
    private final com.transiva.app.DriverSessionOwner owner;
    private final Context appContext;

    private final boolean fastOrderRequest;

    public DriverApiClient(SessionManager session) {
        this(session, false);
    }

    public DriverApiClient(SessionManager session, boolean fastOrderRequest) {
        this.fastOrderRequest = fastOrderRequest;
        this.session = session;
        this.owner = com.transiva.app.DriverSessionOwner.capture(session.getContext());
        this.appContext = session.getContext().getApplicationContext();
    }

    public ExecutorService executor() { return DriverNetworkExecutor.executor(); }
    public Result getOnce(String endpoint) throws ApiException {
        return requestWithRetry("GET", endpoint, null, false);
    }

    public Result get(String endpoint) throws ApiException { return requestWithRetry("GET", endpoint, null, true); }
    public Result post(String endpoint, JSONObject payload) throws ApiException { return requestWithRetry("POST", endpoint, payload, false); }

    /**
     * POST yang aman diulang karena endpoint menyetel state final, bukan melakukan toggle.
     * Dipakai khusus aksi idempotent seperti ONLINE/OFFLINE agar satu tap tetap andal
     * ketika koneksi putus sesaat atau server membalas 5xx.
     */
    public Result postIdempotent(String endpoint, JSONObject payload) throws ApiException {
        return requestWithRetry("POST", endpoint, payload, true);
    }

    private Result requestWithRetry(String method, String endpoint, JSONObject payload, boolean retrySafe) throws ApiException {
        requireOwner();
        final boolean read="GET".equals(method);
        final boolean live="driver_trip_realtime.php".equals(endpoint)||"driver_navigation_state.php".equals(endpoint);
        if((read||live)&&com.transiva.app.SmartTrafficV103.poll(endpoint)&&com.transiva.app.SmartTrafficV103.endpointRemaining(endpoint)>0)
            throw new ApiException(503,"TRAFFIC_COOLDOWN","Server meminta jeda.",null);
        if (read && !fastOrderRequest && !DriverCircuitBreaker.allowRequest(endpoint)) {
            throw new ApiException(503, "CIRCUIT_OPEN",
                    "Server sedang dalam masa pemulihan. Coba lagi beberapa detik.", null);
        }

        ApiException last = null;
        final int attempts=read?2:MAX_ATTEMPTS;
        for (int attempt = 0; attempt < attempts; attempt++) {
            try {
                requireOwner();
                Result result = requestOnce(method, endpoint, payload);
                requireOwner();
                if (read) DriverCircuitBreaker.onSuccess(endpoint);
                if (read||live) com.transiva.app.SmartTrafficV103.recovered(endpoint);
                return result;
            } catch (ApiException error) {
                last = error;
                if(!owner.current()||"SESSION_CHANGED".equals(error.code))throw error;
                

                int retryAfter = (error.status == 429||error.status==503) ? parseRetryAfter(error.getMessage()) : 0;
                if(read&&!fastOrderRequest&&retryAfter==0)DriverCircuitBreaker.onFailure(endpoint,error.status);
                if(error.status==429||(error.status==503&&retryAfter>0))throw error;
                long delay = read?DriverRetryPolicy.readDelayFor(error.status,attempt):DriverRetryPolicy.delayFor(error.status, retryAfter, attempt);
                boolean retryable = retrySafe && (error.status == 429
                        || (retrySafe && (error.status >= 500 || error.status == 0)));

                // POST transaksi biasa tidak pernah diulang otomatis. Hanya endpoint
                // yang secara eksplisit ditandai retrySafe (mis. set status final)
                // yang boleh dicoba ulang.
                if (!retryable || attempt + 1 >= attempts) throw error;

                try {
                    Thread.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw error;
                }
            }
        }
        throw last == null ? new ApiException(0, "NETWORK_ERROR", "Permintaan gagal.", null) : last;
    }

    private Result requestOnce(String method, String endpoint, JSONObject payload) throws ApiException {
        HttpURLConnection connection = null;
        try {
            connection = DriverHttpTransport.open(BASE_URL + endpoint);
            connection.setRequestMethod(method);
            connection.setConnectTimeout(fastOrderRequest ? 3500 : "GET".equals(method)?6000:15000);
            connection.setReadTimeout(fastOrderRequest ? 5000 : "GET".equals(method)?9000:20000);
            connection.setUseCaches(false);
            connection.setDoInput(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("X-Transiva-Client", "Android-Native");
            owner.pin(connection);

            if ("POST".equals(method)) {
                connection.setDoOutput(true);
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(connection.getOutputStream(), StandardCharsets.UTF_8))) {
                    owner.check();
                    writer.write(payload == null ? "{}" : payload.toString());
                }
            }

            int status = connection.getResponseCode();
            if (connection instanceof HttpsURLConnection) {
                DriverTlsPinning.verify(appContext, (HttpsURLConnection) connection);
            }
            com.transiva.app.SmartTrafficV103.observe(connection,status,0,"",endpoint);
            TransivaDriverCrashReporter.http(endpoint, status);
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String raw = read(stream);
            owner.check();
            JSONObject body;
            try {
                body = new JSONObject(raw == null || raw.trim().isEmpty() ? "{}" : raw);
            } catch (Exception parse) {
                int wait=com.transiva.app.SmartTrafficV103.retrySeconds(connection,0);
                throw new ApiException(status, "INVALID_JSON", "Respons server tidak valid."+(wait>0?" retry_after="+wait:""), parse);
            }
            if (status < 200 || status >= 300 || !body.optBoolean("success", false)) {
                String message = body.optString("message", status == 429
                        ? "Terlalu banyak permintaan." : "Permintaan gagal.");
                int retryAfter = com.transiva.app.SmartTrafficV103.retrySeconds(connection,body.optInt("retry_after", 0));
                com.transiva.app.SmartTrafficV103.observe(connection,status,retryAfter,body.optString("code",""),endpoint);
                if (retryAfter > 0) message = message + " retry_after=" + retryAfter;
                String code = body.optString("code", status == 401 ? "UNAUTHORIZED" : "API_ERROR");

                // Single-active-session hardening: once the server has conclusively
                // replaced/expired this device session, stop all driver services and
                // clear secure auth state immediately. Never retry an invalid session.
                if (status == 401 && isTerminalSessionCode(code)) {
                    owner.runIfCurrent(()->session.forceLogout(code));
                }
                throw new ApiException(status, code, message, null);
            }
            return new Result(status, body);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            Log.e(TAG, method + " " + endpoint + " gagal", e);
            TransivaDriverCrashReporter.nonFatal("driver_api_" + endpoint, e);

            String code = "NETWORK_ERROR";
            String message = "Tidak dapat terhubung ke server.";
            if (e instanceof UnknownHostException) {
                code = "DNS_ERROR";
                message = "Alamat server tidak dapat ditemukan. Periksa internet atau DNS.";
            } else if (e instanceof SocketTimeoutException) {
                code = "NETWORK_TIMEOUT";
                message = "Server terlalu lama merespons. Silakan coba lagi.";
            } else if (e instanceof SSLException) {
                code = "TLS_ERROR";
                message = "Koneksi HTTPS ke server gagal.";
            }
            throw new ApiException(0, code, message, e);
        } finally {
            owner.release(connection);
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean isTerminalSessionCode(String code) {
        String c = clean(code).toUpperCase(java.util.Locale.US);
        return "SESSION_REPLACED".equals(c)
                || "SESSION_EXPIRED".equals(c)
                || "TOKEN_REVOKED".equals(c)
                || "DEVICE_REVOKED".equals(c)
                || "AUTH_REVOKED".equals(c);
    }

    public void shutdown() { owner.close(); }
    public boolean applyIfCurrent(Runnable task){return owner.runIfCurrent(task);}
    private void requireOwner() throws ApiException {
        if(!owner.current()||Thread.currentThread().isInterrupted())throw new ApiException(0,"SESSION_CHANGED","Sesi permintaan berubah.",null);
    }

    private static int parseRetryAfter(String message) {
        if (message == null) return 0;
        int i = message.indexOf("retry_after=");
        if (i < 0) return 0;
        try { return Integer.parseInt(message.substring(i + 12).replaceAll("[^0-9].*$", "")); }
        catch (Exception ignored) { return 0; }
    }

    private static String read(InputStream stream) throws Exception {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder result = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {if(result.length()+line.length()>2097152)throw new java.io.IOException("Respons server terlalu besar");result.append(line);}
            return result.toString();
        }
    }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
