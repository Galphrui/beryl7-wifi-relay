package com.ralprong.mmtportal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Beryl 7（GL-MT3600BE，官方 OpenWrt）管理接口：ubus JSON-RPC over HTTP。
 *
 * 流程：POST /ubus  →  {"jsonrpc":"2.0","id":1,"method":"call","params":[sid,"session","login",{"username":"root","password":"..."}]}
 *       返回 ubus_rpc_session（SID），后续调用带上。
 *
 * 本类只做「读」与「按用户确认执行」两类动作；密码由调用方从 Keystore 解出后传入，绝不落日志。
 */
final class BerylClient {
    static final int DEFAULT_PORT = 80;

    static class Session {
        String sid = "";
        String error = "";
        int code = -1;
        boolean ok() {
            return sid != null && !sid.isEmpty();
        }
    }

    static class UbusResult {
        int httpCode = -1;
        int ubusCode = -1;
        JSONObject result;
        String error = "";
        boolean ok() {
            return httpCode == 200 && ubusCode == 0;
        }
    }

    private final String host;
    private final int port;
    private final String scheme;

    BerylClient(String scheme, String host, int port) {
        this.scheme = scheme == null ? "http" : scheme;
        this.host = host;
        this.port = port > 0 ? port : DEFAULT_PORT;
    }

    String baseUrl() {
        return scheme + "://" + host + ":" + port;
    }

    boolean reachable(int timeoutMs) {
        return NetProbe.tcp(host, port, timeoutMs);
    }

    Session login(String password) {
        Session s = new Session();
        JSONObject params = new JSONObject();
        try {
            params.put("username", "root");
            params.put("password", password == null ? "" : password);
        } catch (Exception ignored) {
        }
        UbusResult r = call(null, "session", "login", params, 6000);
        s.code = r.httpCode;
        if (r.ok() && r.result != null) {
            s.sid = r.result.optString("ubus_rpc_session", "");
        }
        if (!s.ok()) {
            s.error = r.error.isEmpty() ? ("ubus " + r.ubusCode) : r.error;
        }
        return s;
    }

    /** 读取 network 接口状态（wan / wan6 / usb / wwan 等，按 Beryl 7 实际命名返回）。 */
    List<IfStatus> interfaces(String sid) {
        List<IfStatus> out = new ArrayList<IfStatus>();
        UbusResult r = call(sid, "network.interface", "dump", new JSONObject(), 6000);
        if (!r.ok() || r.result == null) {
            return out;
        }
        JSONArray arr = r.result.optJSONArray("interface");
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            IfStatus st = new IfStatus();
            st.name = o.optString("interface", "");
            st.up = o.optBoolean("up", false);
            st.pending = o.optBoolean("pending", false);
            st.available = o.optBoolean("available", false);
            st.proto = o.optString("proto", "");
            st.device = o.optString("l3_device", o.optString("device", ""));
            JSONArray addrs = o.optJSONArray("ipv4-address");
            if (addrs != null && addrs.length() > 0) {
                JSONObject a0 = addrs.optJSONObject(0);
                st.ip = a0.optString("address", "");
                st.mask = a0.optString("mask", "");
            }
            JSONArray routes = o.optJSONArray("route");
            if (routes != null) {
                for (int j = 0; j < routes.length(); j++) {
                    JSONObject rt = routes.optJSONObject(j);
                    if (rt != null && "0.0.0.0".equals(rt.optString("target", ""))) {
                        st.gateway = rt.optString("nexthop", "");
                        break;
                    }
                }
            }
            st.uptime = o.optLong("uptime", 0);
            out.add(st);
        }
        return out;
    }

    static class IfStatus {
        String name;
        boolean up;
        boolean pending;
        boolean available;
        String proto;
        String device;
        String ip = "";
        String mask = "";
        String gateway = "";
        long uptime;
    }

    /** 读 uci network 配置（备份用），返回原始 JSON 字符串。 */
    String uciNetworkExport(String sid) {
        UbusResult r = call(sid, "uci", "get", obj("config", "network"), 6000);
        if (!r.ok() || r.result == null) {
            return "";
        }
        try {
            return r.result.getJSONObject("values").toString(2);
        } catch (Exception e) {
            return r.result.toString();
        }
    }

    /**
     * 设置接口优先级（metric）：数值越小越优先。把 target 设为最高优先、其余调大。
     * 这是可逆操作：恢复时把备份的 metric 写回即可。
     */
    boolean setMetric(String sid, String ifname, int metric) {
        JSONObject p = new JSONObject();
        try {
            p.put("config", "network");
            p.put("section", ifname);
            p.put("values", new JSONObject().put("metric", String.valueOf(metric)));
        } catch (Exception ignored) {
        }
        UbusResult r = call(sid, "uci", "set", p, 6000);
        if (!r.ok()) {
            lastError = "uci set " + ifname + ": " + r.httpCode + "/" + r.ubusCode + " " + r.error;
            return false;
        }
        UbusResult c = call(sid, "uci", "commit", obj("config", "network"), 6000);
        if (!c.ok()) {
            lastError = "uci commit: " + c.httpCode + "/" + c.ubusCode + " " + c.error;
            return false;
        }
        // 实测（Beryl 7 / OpenWrt 25.12.7 / GL.iNet 固件）：uci commit 后 netifd 会自动重载，
        // 路由表立即生效；而 network reload / ifup / ifdown / file exec 都被 rpcd ACL 拒绝。
        // 所以这里以 commit 成功为准，额外尝试 apply 仅作为兜底，不因被拒而判定失败。
        UbusResult apply = call(sid, "uci", "apply", obj("config", "network"), 10000);
        if (!apply.ok()) {
            call(sid, "network.interface", "reload", new JSONObject(), 10000);
        }
        lastError = "";
        return true;
    }

    String lastError = "";

    /** 启用/停用接口（ifup/ifdown）。 */
    boolean bringUp(String sid, String ifname, boolean up) {
        String method = up ? "up" : "down";
        UbusResult r = call(sid, "network.interface", method, obj("interface", ifname), 10000);
        return r.ok();
    }

    /**
     * 创建 USB 共享接口（proto=dhcp，device=usb0）。
     * 华为随身 WiFi 3 Pro 接 Beryl 7 后被识别为 usb0（RNDIS/ECM）。
     * 使用匿名 section（uci add），避免与已有接口冲突。
     */
    boolean createUsbInterface(String sid) {
        JSONObject p = new JSONObject();
        try {
            p.put("config", "network");
            p.put("type", "interface");
            p.put("name", "usb");
            p.put("values", new JSONObject()
                    .put("proto", "dhcp")
                    .put("device", "usb0"));
        } catch (Exception ignored) {
        }
        UbusResult r = call(sid, "uci", "add", p, 6000);
        if (!r.ok()) {
            return false;
        }
        UbusResult c = call(sid, "uci", "commit", obj("config", "network"), 6000);
        return c.ok();
    }

    /** 检查 uci 里是否已存在指定名字的接口。 */
    boolean hasInterface(String sid, String ifname) {
        UbusResult r = call(sid, "uci", "get", obj("config", "network"), 6000);
        if (!r.ok() || r.result == null) {
            return false;
        }
        JSONObject values = r.result.optJSONObject("values");
        return values != null && values.has(ifname);
    }

    /** 读取当前 uci network 下所有接口的 metric。 */
    java.util.Map<String, String> readMetrics(String sid) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<String, String>();
        UbusResult r = call(sid, "uci", "get", obj("config", "network"), 6000);
        if (!r.ok() || r.result == null) {
            return out;
        }
        JSONObject values = r.result.optJSONObject("values");
        if (values == null) {
            return out;
        }
        java.util.Iterator<String> it = values.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject v = values.optJSONObject(k);
            if (v == null) {
                continue;
            }
            if (v.has("metric")) {
                out.put(k, v.optString("metric", ""));
            }
        }
        return out;
    }

    /**
     * 读取 uci network 全部接口定义（name → proto/device），用于判断是否存在 USB 接口。
     * 与 readMetrics 的区别：这里返回所有接口，不只带 metric 的。
     */
    java.util.Map<String, String> readInterfaceDefs(String sid) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<String, String>();
        UbusResult r = call(sid, "uci", "get", obj("config", "network"), 6000);
        if (!r.ok() || r.result == null) {
            return out;
        }
        JSONObject values = r.result.optJSONObject("values");
        if (values == null) {
            return out;
        }
        java.util.Iterator<String> it = values.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject v = values.optJSONObject(k);
            if (v == null) {
                continue;
            }
            String proto = v.optString("proto", "");
            String dev = v.optString("device", "");
            out.put(k, proto + (dev.isEmpty() ? "" : ("|" + dev)));
        }
        return out;
    }

    /** 列出内核当前识别的网卡（/sys/class/net），用于判断 USB 网卡是否已被识别。 */
    List<String> listNetDevices(String sid) {
        List<String> out = new ArrayList<String>();
        JSONObject p = new JSONObject();
        try {
            p.put("path", "/sys/class/net");
        } catch (Exception ignored) {
        }
        UbusResult r = call(sid, "file", "list", p, 6000);
        if (!r.ok() || r.result == null) {
            lastError = "file list: " + r.httpCode + "/" + r.ubusCode + " " + r.error;
            return out;
        }
        JSONArray arr = r.result.optJSONArray("entries");
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            String n;
            Object o = arr.opt(i);
            if (o instanceof JSONObject) {
                n = ((JSONObject) o).optString("name", "");
            } else {
                n = arr.optString(i, "");
            }
            if (!n.isEmpty()) {
                out.add(n);
            }
        }
        return out;
    }

    /** 列出 USB 总线上的设备（/sys/bus/usb/devices），含 idVendor/idProduct。 */
    List<String> listUsbDevices(String sid) {
        List<String> out = new ArrayList<String>();
        List<String> names = listDir(sid, "/sys/bus/usb/devices");
        for (String name : names) {
            if (name.isEmpty() || name.contains(":")) {
                continue;
            }
            String base = "/sys/bus/usb/devices/" + name + "/";
            String vid = readSysFile(sid, base + "idVendor").trim();
            String pid = readSysFile(sid, base + "idProduct").trim();
            String cls = readSysFile(sid, base + "bDeviceClass").trim();
            String manuf = readSysFile(sid, base + "manufacturer").trim();
            String prod = readSysFile(sid, base + "product").trim();
            StringBuilder sb = new StringBuilder(name);
            if (!vid.isEmpty()) {
                sb.append("  ").append(vid).append(":").append(pid);
            }
            if (!cls.isEmpty()) {
                sb.append("  class=").append(cls);
            }
            if (!manuf.isEmpty() || !prod.isEmpty()) {
                sb.append("  ").append(manuf).append(" ").append(prod);
            }
            out.add(sb.toString());
        }
        return out;
    }

    /** 读取 1-1 这类 USB 设备目录下的文件名（含子接口目录），用于诊断驱动绑定情况。 */
    List<String> listUsbDeviceDetail(String sid, String devName) {
        List<String> out = new ArrayList<String>();
        List<String> names = listDir(sid, "/sys/bus/usb/devices/" + devName);
        for (String n : names) {
            if (n.equals("urb") || n.equals("power") || n.startsWith("ep_")) {
                continue;
            }
            out.add(n);
        }
        return out;
    }

    /** 列目录（file list），返回条目名列表。 */
    List<String> listDir(String sid, String path) {
        List<String> out = new ArrayList<String>();
        JSONObject p = new JSONObject();
        try {
            p.put("path", path);
        } catch (Exception ignored) {
        }
        UbusResult r = call(sid, "file", "list", p, 6000);
        if (!r.ok() || r.result == null) {
            return out;
        }
        JSONArray arr = r.result.optJSONArray("entries");
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            Object o = arr.opt(i);
            String n = o instanceof JSONObject ? ((JSONObject) o).optString("name", "") : arr.optString(i, "");
            if (!n.isEmpty()) {
                out.add(n);
            }
        }
        return out;
    }

    /** 读取 /sys/class/net/<dev>/operstate 等单值文件（root 会话）。 */
    String readSysFile(String sid, String path) {
        JSONObject p = new JSONObject();
        try {
            p.put("path", path);
            p.put("limit", 4096);
        } catch (Exception ignored) {
        }
        UbusResult r = call(sid, "file", "read", p, 6000);
        if (!r.ok() || r.result == null) {
            return "";
        }
        String data = r.result.optString("data", "");
        if (r.result.optBoolean("base64", false)) {
            try {
                data = new String(android.util.Base64.decode(data, android.util.Base64.DEFAULT), "UTF-8");
            } catch (Exception ignored) {
            }
        }
        return data;
    }

    /** 读 rpcd ACL 目录（诊断用）。 */
    List<String> listAclFiles(String sid) {
        return listDir(sid, "/usr/share/rpcd/acl.d");
    }

    /** 读任意文本文件（非 sysfs），用于查看 ACL 配置。 */
    String readTextFile(String sid, String path) {
        JSONObject p = new JSONObject();
        try {
            p.put("path", path);
            p.put("limit", 65536);
        } catch (Exception ignored) {
        }
        UbusResult r = call(sid, "file", "read", p, 6000);
        if (!r.ok() || r.result == null) {
            return "";
        }
        String data = r.result.optString("data", "");
        if (r.result.optBoolean("base64", false)) {
            try {
                data = new String(android.util.Base64.decode(data, android.util.Base64.DEFAULT), "UTF-8");
            } catch (Exception ignored) {
            }
        }
        return data;
    }

    /** 列出 ubus 上所有对象名（session 登录后）。 */
    List<String> listUbusObjects(String sid) {
        List<String> out = new ArrayList<String>();
        UbusResult r = call(sid, "session", "access", new JSONObject(), 6000);
        // 真正列对象要用 "list" 方法，不是 call。这里用 ubus JSON-RPC 的 list 代替。
        JSONObject body = new JSONObject();
        try {
            body.put("jsonrpc", "2.0");
            body.put("id", 1);
            body.put("method", "list");
            body.put("params", new JSONArray().put("'*'"));
        } catch (Exception ignored) {
        }
        PortalClient.HttpResult hr = PortalClient.request("POST", baseUrl() + "/ubus", null, body.toString(), 6000, 6000);
        if (hr.code != 200) {
            lastError = "list " + hr.code;
            return out;
        }
        try {
            JSONObject resp = new JSONObject(hr.body);
            JSONObject res = resp.optJSONObject("result");
            if (res == null) {
                res = resp;
            }
            java.util.Iterator<String> it = res.keys();
            while (it.hasNext()) {
                out.add(it.next());
            }
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName();
        }
        return out;
    }

    /** 通过 rpcd file exec 执行命令（需 ACL 允许），返回 {code, stdout, stderr}。 */
    String exec(String sid, String cmd) {
        JSONObject p = new JSONObject();
        try {
            p.put("command", cmd);
        } catch (Exception ignored) {
        }
        UbusResult r = call(sid, "file", "exec", p, 15000);
        if (!r.ok() || r.result == null) {
            lastError = "exec " + r.ubusCode + " " + r.error;
            return "";
        }
        return r.result.toString();
    }

    /** 测试：列出 ubus 对象名，逐个试 call 看哪个存在。 */
    String probeObjects(String sid) {
        StringBuilder sb = new StringBuilder();
        String[] objs = {"luci", "luci.ui", "network", "network.interface", "uci", "file", "system", "session"};
        for (String o : objs) {
            UbusResult r = call(sid, o, "dump", new JSONObject(), 3000);
            sb.append(o).append(":").append(r.httpCode).append("/").append(r.ubusCode).append(" ");
        }
        return sb.toString();
    }

    // ---------------- 低层 ----------------

    private static JSONObject obj(String k, String v) {
        JSONObject o = new JSONObject();
        try {
            o.put(k, v);
        } catch (Exception ignored) {
        }
        return o;
    }

    UbusResult call(String sid, String subsystem, String method, JSONObject params, int timeoutMs) {
        UbusResult out = new UbusResult();
        try {
            JSONArray parr = new JSONArray();
            parr.put(sid == null ? "00000000000000000000000000000000" : sid);
            parr.put(subsystem);
            parr.put(method);
            parr.put(params == null ? new JSONObject() : params);
            JSONObject body = new JSONObject();
            body.put("jsonrpc", "2.0");
            body.put("id", 1);
            body.put("method", "call");
            body.put("params", parr);
            PortalClient.HttpResult hr = PortalClient.request("POST", baseUrl() + "/ubus",
                    null, body.toString(), timeoutMs, timeoutMs);
            out.httpCode = hr.code;
            if (hr.code != 200) {
                out.error = hr.code < 0 ? hr.error : ("HTTP " + hr.code);
                return out;
            }
            JSONObject resp = new JSONObject(hr.body);
            if (resp.has("error")) {
                JSONObject e = resp.optJSONObject("error");
                out.ubusCode = e == null ? -1 : e.optInt("code", -1);
                out.error = e == null ? "ubus error" : e.optString("message", "ubus error");
                return out;
            }
            JSONArray res = resp.optJSONArray("result");
            if (res == null || res.length() < 1) {
                out.error = "ubus 返回格式异常";
                return out;
            }
            out.ubusCode = res.optInt(0, -1);
            if (out.ubusCode == 0 && res.length() > 1) {
                out.result = res.optJSONObject(1);
            }
            if (out.ubusCode != 0) {
                out.error = "ubus status " + out.ubusCode;
            }
        } catch (Exception e) {
            out.error = e.getClass().getSimpleName();
        }
        return out;
    }
}
