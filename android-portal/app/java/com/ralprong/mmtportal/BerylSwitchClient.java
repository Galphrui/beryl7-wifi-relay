package com.ralprong.mmtportal;

import org.json.JSONObject;

/**
 * Beryl 7 本机切换接口客户端：/cgi-bin/beryl-switch-api（uhttpd CGI，运行在 Beryl 7 上）。
 *
 * 所有上行（网线 / USB 共享 / Wi-Fi 中转）的查看与切换、Wi-Fi 扫描/连接/断开/记住网络、
 * 自动模式与顺序都走这一个接口，避免 APK 与路由器各维护一套逻辑。
 *
 * 无需口令（个人使用、局域网直连）；上游 Wi-Fi 密码只随 wifi_connect /
 * wifi_reconnect 的请求体发往 Beryl 7 本机，不写入本机任何文件、不打印日志。
 */
final class BerylSwitchClient {
    static final String PATH = "/cgi-bin/beryl-switch-api";

    private final String baseUrl;

    BerylSwitchClient(String scheme, String host, int port) {
        String s = scheme == null || scheme.isEmpty() ? "http" : scheme;
        this.baseUrl = s + "://" + host + ":" + (port > 0 ? port : 80);
    }

    String baseUrl() {
        return baseUrl;
    }

    JSONObject call(String action, JSONObject extra, int timeoutMs) {
        JSONObject body = new JSONObject();
        try {
            body.put("action", action);
            if (extra != null) {
                java.util.Iterator<String> it = extra.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    body.put(k, extra.get(k));
                }
            }
        } catch (Exception ignored) {
        }
        JSONObject out;
        PortalClient.HttpResult hr = PortalClient.request("POST", baseUrl + PATH, null,
                body.toString(), 6000, timeoutMs);
        if (hr.code <= 0) {
            out = new JSONObject();
            try {
                out.put("ok", false);
                out.put("error", "network");
                out.put("message", "无法连接 Beryl 7（" + baseUrl + "），请确认手机已连接 RA-5G。");
            } catch (Exception ignored) {
            }
            putQuiet(out, "_http", -1);
            return out;
        }
        try {
            out = new JSONObject(hr.body == null ? "" : hr.body);
        } catch (Exception e) {
            out = new JSONObject();
            try {
                out.put("ok", false);
                out.put("error", "bad_response");
                out.put("message", "Beryl 7 返回格式异常（HTTP " + hr.code + "）");
            } catch (Exception ignored) {
            }
        }
        putQuiet(out, "_http", hr.code);
        return out;
    }

    private static void putQuiet(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (Exception ignored) {
        }
    }

    JSONObject status() {
        return call("status", null, 14000);
    }

    JSONObject scan() {
        return call("wifi_scan", null, 45000);
    }

    JSONObject connect(String ssid, String key, String band, boolean remember) {
        JSONObject p = new JSONObject();
        try {
            p.put("ssid", ssid);
            p.put("key", key == null ? "" : key);
            p.put("band", band == null ? "auto" : band);
            p.put("remember", remember ? "1" : "0");
        } catch (Exception ignored) {
        }
        return call("wifi_connect", p, 50000);
    }

    JSONObject disconnect() {
        return call("wifi_disconnect", null, 45000);
    }

    JSONObject saved() {
        return call("wifi_saved", null, 14000);
    }

    JSONObject reconnect(String ssid) {
        JSONObject p = new JSONObject();
        try {
            p.put("ssid", ssid);
        } catch (Exception ignored) {
        }
        return call("wifi_reconnect", p, 50000);
    }

    JSONObject forget(String ssid) {
        JSONObject p = new JSONObject();
        try {
            p.put("ssid", ssid);
        } catch (Exception ignored) {
        }
        return call("wifi_forget", p, 45000);
    }

    JSONObject switchTo(String target) {
        JSONObject p = new JSONObject();
        try {
            p.put("target", target);
        } catch (Exception ignored) {
        }
        return call("switch", p, 60000);
    }

    JSONObject restore() {
        return call("restore", null, 30000);
    }

    JSONObject setMode(String mode) {
        JSONObject p = new JSONObject();
        try {
            p.put("mode", mode);
        } catch (Exception ignored) {
        }
        return call("mode", p, 30000);
    }

    JSONObject setOrder(String orderCsv) {
        JSONObject p = new JSONObject();
        try {
            p.put("order", orderCsv);
        } catch (Exception ignored) {
        }
        return call("order", p, 30000);
    }

}
