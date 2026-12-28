package com.ralprong.mmtportal;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;

/**
 * LuCI HTTP 客户端：用 root 密码登录 LuCI，拿 sysauth_http cookie，
 * 再调用 /admin/uci/apply 让 uci 改动真正生效。
 *
 * 之所以需要它：GL.iNet 固件的 rpcd ACL 只给 ubus 会话开放了 uci 读写，
 * 但 network reload / ifup / ifdown / file exec 全部被拒，所以切换无法通过 ubus 生效。
 * LuCI 自己的 session 走 luci-base 的 ACL，拥有 apply 权限。
 */
final class LuciClient {
    private final String scheme;
    private final String host;
    private final int port;
    private String cookie = "";
    private String token = "";

    LuciClient(String scheme, String host, int port) {
        this.scheme = scheme == null ? "http" : scheme;
        this.host = host;
        this.port = port > 0 ? port : 80;
    }

    String baseUrl() {
        return scheme + "://" + host + ":" + port;
    }

    boolean login(String password) {
        String body = "luci_username=" + enc("root") + "&luci_password=" + enc(password == null ? "" : password);
        Resp r = post(baseUrl() + "/cgi-bin/luci/", body, null);
        if (r.code != 302 && r.code != 200 && r.code != 303) {
            return false;
        }
        List<String> scs = r.headers.get("set-cookie");
        if (scs == null || scs.isEmpty()) {
            return false;
        }
        StringBuilder scb = new StringBuilder();
        for (String h : scs) {
            scb.append(h).append("\n");
        }
        for (String part : scb.toString().split(";")) {
            String p = part.trim();
            if (p.startsWith("sysauth")) {
                int i = p.indexOf('=');
                if (i > 0) {
                    cookie = p.substring(i + 1);
                    break;
                }
            }
        }
        return !cookie.isEmpty();
    }

    /** 抓 CSRF token（LuCI 23+ 需要 token 才能调用 apply）。 */
    boolean fetchToken() {
        Resp r = get(baseUrl() + "/cgi-bin/luci/admin/status/overview");
        if (r.code != 200) {
            return false;
        }
        // 页面里 L.env.token = 'xxxx' 或 data-token="xxxx"
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("token['\"]?\\s*[:=]\\s*['\"]([A-Za-z0-9_-]{8,})['\"]").matcher(r.body);
        if (m.find()) {
            token = m.group(1);
            return true;
        }
        return false;
    }

    /** 触发 uci apply（让 uci set/commit 的改动真正 reload）。 */
    boolean apply() {
        String url = baseUrl() + "/cgi-bin/luci/admin/uci/apply";
        if (!token.isEmpty()) {
            url += (url.contains("?") ? "&" : "?") + "token=" + token;
        }
        Resp r = post(url, "token=" + enc(token), null);
        return r.code == 200 || r.code == 302 || r.code == 303;
    }

    // ---------------- low level ----------------

    static class Resp {
        int code = -1;
        String body = "";
        Map<String, List<String>> headers = new java.util.HashMap<String, List<String>>();
    }

    private Resp get(String url) {
        return request("GET", url, null, null);
    }

    private Resp post(String url, String body, String ct) {
        return request("POST", url, body, ct == null ? "application/x-www-form-urlencoded" : ct);
    }

    private Resp request(String method, String url, String body, String ct) {
        Resp out = new Resp();
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(6000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(false);
            if (!cookie.isEmpty()) {
                c.setRequestProperty("Cookie", "sysauth_http=" + cookie + "; sysauth=" + cookie);
            }
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", ct);
                byte[] b = body.getBytes("UTF-8");
                c.setFixedLengthStreamingMode(b.length);
                OutputStream os = c.getOutputStream();
                os.write(b);
                os.flush();
                os.close();
            }
            out.code = c.getResponseCode();
            out.headers = c.getHeaderFields();
            InputStream is = out.code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (is != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                is.close();
                out.body = new String(bos.toByteArray(), "UTF-8");
            }
        } catch (Exception e) {
            out.code = -1;
            out.body = e.getClass().getSimpleName();
        }
        return out;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
