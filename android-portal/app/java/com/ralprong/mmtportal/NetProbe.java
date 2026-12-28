package com.ralprong.mmtportal;

import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;

/** 设备在线探测：ICMP ping（Android 用 InetAddress）+ 管理页 HTTP 探测，全部带超时。 */
final class NetProbe {
    private NetProbe() {
    }

    static final int STATE_ONLINE = 1;
    static final int STATE_OFFLINE = 2;
    static final int STATE_UNREACHABLE = 3;   // 不在同一网段（预期行为）
    static final int STATE_SKIPPED = 4;       // 不探测

    static class Result {
        int state = STATE_OFFLINE;
        long pingMs = -1;
        int httpCode = -1;
        String detail = "";

        boolean online() {
            return state == STATE_ONLINE;
        }
    }

    /**
     * @param probe  "http" | "ping" | "none"
     * @param subnetPrefix 若设备地址不以此前缀开头，且手机不在该网段，则返回 UNREACHABLE
     */
    static Result probe(Device d, String subnetPrefix, int pingTimeoutMs, int httpTimeoutMs) {
        Result r = new Result();
        if (d == null || d.probe == null || "none".equals(d.probe)) {
            r.state = STATE_SKIPPED;
            r.detail = "不探测";
            return r;
        }
        if (subnetPrefix != null && !subnetPrefix.isEmpty()
                && (d.host == null || !d.host.startsWith(subnetPrefix))) {
            r.state = STATE_UNREACHABLE;
            r.detail = "未连接（不在同一网段）";
            return r;
        }
        // Android 非 root 进程的 InetAddress.isReachable 只能做 TCP echo（端口 7），
        // 对路由器基本不可用；改用「TCP 连接管理端口」+「可选 HTTP 探测」判断在线。
        long t0 = System.currentTimeMillis();
        boolean portOpen = NetProbe.tcp(d.host, d.port, pingTimeoutMs);
        if (portOpen) {
            r.state = STATE_ONLINE;
            r.pingMs = System.currentTimeMillis() - t0;
            r.detail = "端口 " + d.port + " 可达";
            return r;
        }
        // 端口不通时再试 ICMP（部分设备响应）
        if (ping(d.host, pingTimeoutMs)) {
            r.state = STATE_ONLINE;
            r.pingMs = System.currentTimeMillis() - t0;
            r.detail = "ping 通，管理端口未开";
            return r;
        }
        if ("http".equals(d.probe)) {
            HttpResult h = httpHead(d.scheme + "://" + d.host + ":" + d.port + "/", httpTimeoutMs);
            r.httpCode = h.code;
            if (h.code > 0) {
                r.state = STATE_ONLINE;
                r.detail = "HTTP " + h.code;
                return r;
            }
            r.detail = h.error;
        } else {
            r.detail = "ping 不通";
        }
        r.state = STATE_OFFLINE;
        return r;
    }

    static boolean ping(String host, int timeoutMs) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        try {
            InetAddress a = InetAddress.getByName(host);
            return a.isReachable(timeoutMs);
        } catch (Exception e) {
            return false;
        }
    }

    static class HttpResult {
        int code = -1;
        String error = "";
    }

    /** 仅取响应码，忽略证书（局域网自签证书），不跟随跳转。 */
    static HttpResult httpHead(String urlStr, int timeoutMs) {
        HttpResult out = new HttpResult();
        HttpURLConnection conn = null;
        try {
            if (urlStr.startsWith("https://")) {
                trustAllCert();
            }
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "*/*");
            out.code = conn.getResponseCode();
        } catch (Exception e) {
            out.error = e.getClass().getSimpleName();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return out;
    }

    /** TCP 层可达性（用于判断端口是否被防火墙拒绝）。 */
    static boolean tcp(String host, int port, int timeoutMs) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static boolean certInstalled = false;

    private static synchronized void trustAllCert() {
        if (certInstalled) {
            return;
        }
        try {
            javax.net.ssl.TrustManager[] tm = new javax.net.ssl.TrustManager[]{
                    new javax.net.ssl.X509TrustManager() {
                        public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                            return new java.security.cert.X509Certificate[0];
                        }

                        public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) {
                        }

                        public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) {
                        }
                    }
            };
            javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, tm, new java.security.SecureRandom());
            javax.net.ssl.HttpsURLConnection.setDefaultSSLSocketFactory(ctx.getSocketFactory());
            javax.net.ssl.HttpsURLConnection.setDefaultHostnameVerifier(
                    new javax.net.ssl.HostnameVerifier() {
                        public boolean verify(String h, javax.net.ssl.SSLSession s) {
                            return true;
                        }
                    });
            certInstalled = true;
        } catch (Exception ignored) {
        }
    }
}
