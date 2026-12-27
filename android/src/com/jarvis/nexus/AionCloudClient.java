package com.jarvis.nexus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Loopback bridge to Termux. API credentials remain in the Termux .env file. */
public final class AionCloudClient {
    private static final String BASE = "http://127.0.0.1:8000";

    private AionCloudClient() {}

    private static JSONObject request(String path, String method, String token,
                                      JSONObject payload) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)new URL(BASE + path).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(120000);
        connection.setRequestProperty("Accept", "application/json");
        if (token != null) {
            connection.setRequestProperty("X-Jarvis-Client", "jarvis-web-v2");
            connection.setRequestProperty("X-Jarvis-Token", token);
        }
        if (payload != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] bytes = payload.toString().getBytes("UTF-8");
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }
        }
        int code = connection.getResponseCode();
        InputStream stream = code >= 200 && code < 400
            ? connection.getInputStream() : connection.getErrorStream();
        StringBuilder body = new StringBuilder();
        if (stream != null) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
            }
        }
        connection.disconnect();
        JSONObject result = new JSONObject(body.toString());
        if (code < 200 || code >= 300) {
            throw new java.io.IOException(result.optString("answer", "Servidor Termux HTTP " + code));
        }
        return result;
    }

    private static String sessionToken() throws Exception {
        return request("/session", "GET", null, null).getString("token");
    }

    public static JSONObject ask(String prompt, JSONArray history) throws Exception {
        if (prompt == null || prompt.trim().isEmpty() || prompt.length() > 4000) {
            throw new IllegalArgumentException("Mensaje vacío o demasiado largo.");
        }
        JSONObject payload = new JSONObject();
        payload.put("message", prompt);
        payload.put("history", history == null ? new JSONArray() : history);
        return request("/chat", "POST", sessionToken(), payload);
    }

    public static JSONObject status() throws Exception {
        return request("/status", "GET", null, null);
    }
}
