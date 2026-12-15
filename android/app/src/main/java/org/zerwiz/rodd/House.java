package org.zerwiz.rodd;

import android.net.Uri;
import android.webkit.CookieManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * The one road from the phone powers to Rödd's own doors (plan 420, phases 3 and 4): the same address the
 * window opens, through the same hall login, carrying the sign-in the window already holds. Nothing goes
 * anywhere else.
 */
final class House {

    private House() {}

    /** The page's origin: https://host[:port], with no path. */
    static String origin() {
        Uri u = Uri.parse(BuildConfig.RODD_URL);
        return u.getScheme() + "://" + u.getEncodedAuthority();
    }

    /** The hall's sign-in, as the window keeps it. Call on the main thread. */
    static String cookie() {
        String c = CookieManager.getInstance().getCookie(BuildConfig.RODD_URL);
        return c == null ? "" : c;
    }

    static final class Refused extends IOException {
        final int status;
        Refused(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** POST a body to one of Rödd's doors and return the answer. Off the main thread only. */
    static byte[] post(String path, byte[] body, String type, String cookie, int timeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(origin() + path).openConnection();
        try {
            c.setRequestMethod("POST");
            // A redirect here is the hall asking for a sign-in; following it would post his words to a login page.
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(timeoutMs);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", type);
            c.setRequestProperty("User-Agent", "Rodd-Android/" + BuildConfig.VERSION_NAME);
            if (!cookie.isEmpty()) {
                c.setRequestProperty("Cookie", cookie);
            }
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 || code == 401 || code == 403) {
                throw new Refused(code, "Rödd asks you to sign in again: open the Rödd app once.");
            }
            InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            byte[] answer = read(in);
            if (code >= 400) {
                String detail = new String(answer, StandardCharsets.UTF_8);
                try {
                    detail = new JSONObject(detail).optString("detail", detail);
                } catch (JSONException ignored) {
                    // not JSON: the words as they came
                }
                throw new Refused(code, detail.length() > 200 ? detail.substring(0, 200) : detail);
            }
            return answer;
        } finally {
            c.disconnect();
        }
    }

    /** GET one of Rödd's doors and return the body. Off the main thread only. */
    static String get(String path, String cookie, int timeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(origin() + path).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("User-Agent", "Rodd-Android/" + BuildConfig.VERSION_NAME);
            if (!cookie.isEmpty()) {
                c.setRequestProperty("Cookie", cookie);
            }
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 || code == 401 || code == 403) {
                throw new Refused(code, "Rödd asks you to sign in again: open the Rödd app once.");
            }
            byte[] answer = read(code < 400 ? c.getInputStream() : c.getErrorStream());
            if (code >= 400) {
                throw new Refused(code, "the house answered " + code);
            }
            return new String(answer, StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    static JSONObject postJson(String path, JSONObject body, String cookie, int timeoutMs) throws IOException {
        byte[] answer = post(path, body.toString().getBytes(StandardCharsets.UTF_8),
                             "application/json", cookie, timeoutMs);
        try {
            return new JSONObject(new String(answer, StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException("Rödd answered something that is not JSON");
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        if (in == null) {
            return new byte[0];
        }
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
