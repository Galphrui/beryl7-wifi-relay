package com.ralprong.mmtportal;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Native HTTP client for the unified portal and the Mihomo API.
 */
public final class PortalClient {
    public static final String DEFAULT_SERVER = "http://192.168.50.176:18080";
    public static final String[] DISCOVERY_CANDIDATES = new String[]{
            DEFAULT_SERVER,
            "http://RalphRong.local:18080"
    };
    public static final String COOKIE_NAME = "mmtest_portal_session";

    private PortalClient() {
    }

    public static class HttpResult {
        public int code = -1;
        public String body = "";
        public String error = "";
    }

    public static class LoginResult {
        public int code = -1;
        public String cookie = "";
        public String body = "";
        public String error = "";
        public int retryAfter = 0;
    }

    public static String normalizeUrl(String input) {
        if (input == null) {
            return "";
        }
        String s = input.trim();
        if (s.isEmpty()) {
            return "";
        }
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    public static boolean isValidServerUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            URL u = new URL(url);
            String h = u.getHost();
            return h != null && !h.isEmpty()
                    && (u.getProtocol().equals("http") || u.getProtocol().equals("https"));
        } catch (Exception e) {
            return false;
        }
    }

    public static HttpResult request(String method, String urlStr, String cookie,
                                     String jsonBody, int connectTimeout, int readTimeout) {
        HttpResult r = new HttpResult();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(connectTimeout);
            conn.setReadTimeout(readTimeout);
            conn.setRequestMethod(method);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            if (cookie != null && !cookie.isEmpty()) {
                conn.setRequestProperty("Cookie", cookie);
            }
            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes("UTF-8");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(bytes.length);
                OutputStream os = conn.getOutputStream();
                os.write(bytes);
                os.flush();
                os.close();
            }
            r.code = conn.getResponseCode();
            InputStream is = r.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            r.body = readAll(is);
        } catch (Exception e) {
            r.code = -1;
            r.error = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return r;
    }

    private static String readAll(InputStream is) {
        if (is == null) {
            return "";
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        } finally {
            try {
                is.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** POST /api/login and capture the session cookie from Set-Cookie. */
    public static LoginResult login(String baseUrl, String password) {
        LoginResult lr = new LoginResult();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + "/api/login");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("POST");
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            byte[] bytes = ("{\"password\":" + JSONObject.quote(password == null ? "" : password) + "}")
                    .getBytes("UTF-8");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = conn.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
            lr.code = conn.getResponseCode();
            InputStream is = lr.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            lr.body = readAll(is);
            List<String> cookies = new ArrayList<String>();
            Map<String, List<String>> headers = conn.getHeaderFields();
            if (headers != null) {
                for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                    if (e.getKey() != null && e.getKey().equalsIgnoreCase("Set-Cookie") && e.getValue() != null) {
                        for (String sc : e.getValue()) {
                            String c = extractCookie(sc);
                            if (!c.isEmpty()) {
                                cookies.add(c);
                            }
                        }
                    }
                }
            }
            StringBuilder sb = new StringBuilder();
            for (String c : cookies) {
                if (sb.length() > 0) {
                    sb.append("; ");
                }
                sb.append(c);
            }
            lr.cookie = sb.toString();
            if (lr.code == 429) {
                try {
                    lr.retryAfter = new JSONObject(lr.body).optInt("retry_after", 0);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            lr.code = -1;
            lr.error = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return lr;
    }

    /** Extract "name=value" from one Set-Cookie header value. */
    public static String extractCookie(String setCookie) {
        if (setCookie == null) {
            return "";
        }
        int semi = setCookie.indexOf(';');
        String first = semi >= 0 ? setCookie.substring(0, semi) : setCookie;
        int eq = first.indexOf('=');
        if (eq <= 0) {
            return "";
        }
        String name = first.substring(0, eq).trim();
        String val = first.substring(eq + 1).trim();
        if (name.isEmpty() || val.isEmpty()) {
            return "";
        }
        return name + "=" + val;
    }

    /** Value of a cookie by name inside a "a=b; c=d" cookie string. */
    public static String cookieValue(String cookie, String name) {
        if (cookie == null || name == null) {
            return "";
        }
        for (String part : cookie.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).trim().equals(name)) {
                return p.substring(eq + 1).trim();
            }
        }
        return "";
    }

    /** GET/POST/PUT to the portal API; returns raw HttpResult. */
    public static HttpResult api(String baseUrl, String method, String path, String cookie,
                                 String jsonBody, int connectTimeout, int readTimeout) {
        return request(method, baseUrl + path, cookie, jsonBody, connectTimeout, readTimeout);
    }

    /** Call the Mihomo REST API with Bearer auth. */
    public static HttpResult mihomo(String base, String secret, String method, String path,
                                    String jsonBody, int connectTimeout, int readTimeout) {
        HttpResult r = new HttpResult();
        HttpURLConnection conn = null;
        try {
            String b = base == null ? "" : base.trim();
            while (b.endsWith("/")) {
                b = b.substring(0, b.length() - 1);
            }
            URL url = new URL(b + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(connectTimeout);
            conn.setReadTimeout(readTimeout);
            conn.setRequestMethod(method);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json");
            if (secret != null && !secret.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + secret);
            }
            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes("UTF-8");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(bytes.length);
                OutputStream os = conn.getOutputStream();
                os.write(bytes);
                os.flush();
                os.close();
            }
            r.code = conn.getResponseCode();
            InputStream is = r.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            r.body = readAll(is);
        } catch (Exception e) {
            r.code = -1;
            r.error = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return r;
    }

    /** Portal is reachable if /api/me answers 200 (logged in) or 401 (needs login). */
    public static boolean probe(String baseUrl) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return false;
        }
        HttpResult r = request("GET", baseUrl + "/api/me", null, null, 5000, 5000);
        return r.code == 200 || r.code == 401;
    }

    /** Returns the probe outcome with error detail, for diagnostics. */
    public static String probeDetail(String baseUrl) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return "地址为空";
        }
        HttpResult r = request("GET", baseUrl + "/api/me", null, null, 5000, 5000);
        if (r.code == 200 || r.code == 401) {
            return "可连接";
        }
        return r.code < 0 ? ("连接失败：" + r.error) : ("HTTP " + r.code);
    }

    public static JSONObject fetchConfig(String baseUrl, String cookie) throws IOException {
        HttpResult r = request("GET", baseUrl + "/api/config", cookie, null, 4000, 8000);
        if (r.code == 401) {
            throw new IOException("未登录（HTTP 401）");
        }
        if (r.code != 200) {
            throw new IOException(r.code < 0 ? ("连接失败：" + r.error) : ("HTTP " + r.code));
        }
        try {
            return new JSONObject(r.body);
        } catch (Exception e) {
            throw new IOException("返回格式错误");
        }
    }

    public static JSONObject fetchStatus(String baseUrl, String cookie) throws IOException {
        HttpResult r = request("GET", baseUrl + "/api/status", cookie, null, 4000, 15000);
        if (r.code == 401) {
            throw new IOException("未登录（HTTP 401）");
        }
        if (r.code != 200) {
            throw new IOException(r.code < 0 ? ("连接失败：" + r.error) : ("HTTP " + r.code));
        }
        try {
            return new JSONObject(r.body);
        } catch (Exception e) {
            throw new IOException("返回格式错误");
        }
    }

    public static JSONObject startService(String baseUrl, String cookie, String name) throws IOException {
        HttpResult r = request("POST", baseUrl + "/api/service/start", cookie,
                "{\"name\":" + JSONObject.quote(name) + "}", 4000, 30000);
        if (r.code == 401) {
            throw new IOException("未登录（HTTP 401）");
        }
        if (r.code == 200 || r.code == 502) {
            try {
                return new JSONObject(r.body);
            } catch (Exception e) {
                throw new IOException("返回格式错误");
            }
        }
        throw new IOException(r.code < 0 ? ("连接失败：" + r.error) : ("HTTP " + r.code));
    }

    /** Only LAN / private hosts are allowed to bypass a self-signed certificate (e.g. LuCI on 192.168.50.2). */
    public static boolean isPrivateHost(String host) {
        if (host == null) {
            return false;
        }
        host = host.toLowerCase(Locale.US);
        if (host.equals("localhost") || host.endsWith(".local") || host.endsWith(".lan")
                || host.endsWith(".home.arpa")) {
            return true;
        }
        if (!host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            return false;
        }
        String[] p = host.split("\\.");
        try {
            int a = Integer.parseInt(p[0]);
            int b = Integer.parseInt(p[1]);
            if (a == 10 || a == 127) {
                return true;
            }
            if (a == 192 && b == 168) {
                return true;
            }
            if (a == 172 && b >= 16 && b <= 31) {
                return true;
            }
            if (a == 100 && b >= 64 && b <= 127) {
                return true;
            }
            if (a == 169 && b == 254) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
