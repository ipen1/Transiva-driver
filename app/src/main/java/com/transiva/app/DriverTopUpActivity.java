package com.transiva.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import com.transiva.app.driver.data.DriverConnectionRepository;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;

public class DriverTopUpActivity extends DepositTopUpScreen {
    private static final int TIMEOUT = 25000;
    private static final String SERVER = "https://transiva.my.id/server/";
    private DriverUiScope uiScope;

    @Override protected void onCreate(Bundle state) {
        uiScope = new DriverUiScope(this);
        super.onCreate(state);
    }

    @Override protected boolean darkMode() { return DriverThemeTokens.isDark(this); }
    @Override protected void applyAppearance() { DriverAppSettings.apply(this); }
    @Override protected String balanceLabel() { return "Saldo Driver"; }
    @Override protected Class<DriverManualDepositActivity> manualActivity() { return DriverManualDepositActivity.class; }

    @Override protected void checkout(Uri uri, String method) {
        Intent intent = new Intent(this, DriverDuitkuPaymentActivity.class);
        intent.putExtra("payment_url", uri.toString());
        intent.putExtra("deposit_method", method);
        startActivity(intent);
    }

    @Override protected void startRequest(String action, JSONObject body, String key, Result result, Runnable failed) {
        String path = action.startsWith("history?") ? "manual_deposit_history.php" + action.substring("history".length())
                : "driver_duitku_deposit.php?action=" + action;
        if (!uiScope.execute(() -> {
            try {
                JSONObject data = request(path, body, key);
                uiScope.post(() -> result.accept(data));
            } catch (Exception error) {
                uiScope.post(failed);
            }
        })) failed.run();
    }

    private JSONObject request(String path, JSONObject body, String key) throws Exception {
        HttpURLConnection connection = DriverConnectionRepository.open(SERVER + path);
        try {
            connection.setRequestMethod(body == null ? "GET" : "POST");
            connection.setConnectTimeout(TIMEOUT);
            connection.setReadTimeout(TIMEOUT);
            connection.setRequestProperty("Accept", "application/json");
            uiScope.owner.pin(connection);
            if (key != null) connection.setRequestProperty("Idempotency-Key", key);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) throw new java.io.IOException("Respons deposit kosong");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                StringBuilder data = new StringBuilder();
                for (String line; (line = reader.readLine()) != null; ) data.append(line);
                uiScope.owner.check();
                return new JSONObject(data.toString());
            }
        } finally {
            uiScope.owner.release(connection);
            connection.disconnect();
        }
    }

    @Override protected void onDestroy() {
        uiScope.close();
        super.onDestroy();
    }
}
