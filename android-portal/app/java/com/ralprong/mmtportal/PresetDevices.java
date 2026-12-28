package com.ralprong.mmtportal;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 预置设备清单（数据，不是界面）。后续新增设备只改这里，界面自动适配。
 *
 * probe 说明：
 *   http —— ping + 访问管理地址（返回任意 HTTP 状态码即视为在线）
 *   ping —— 仅 ICMP，适用于屏蔽 Web 或不应主动访问其服务端口的测试机
 *   none —— 不探测（如与手机不在同一网段时必然失败的设备可单独关闭探测）
 */
final class PresetDevices {
    private PresetDevices() {
    }

    static JSONArray builtin() {
        JSONArray a = new JSONArray();

        // 1) NAS 主软路由（OpenWrt + Mihomo 透明代理，旁路由 macvlan）
        a.put(device(
                "nas-main",
                "NAS 主软路由",
                "OpenWrt + Mihomo · 透明代理主路由",
                "192.168.50.2", 443, "https",
                "https://192.168.50.2/cgi-bin/luci/",
                Device.TYPE_ROUTER, "openwrt,mihomo,主路由",
                "http",
                "LuCI 仅 HTTPS；22 端口关闭，不做 SSH 探测。Mihomo 面板 9090。"));

        // 2) 猫猫云测试机（只给 .2 供节点，7893 仅允许 .2 访问）
        a.put(device(
                "maomao-test",
                "猫猫云测试机",
                "猫猫云官方插件 · 测试机，勿直接连",
                "192.168.50.180", 80, "http",
                "http://192.168.50.180/cgi-bin/luci/",
                Device.TYPE_ROUTER, "openwrt,猫猫云,测试机",
                "ping",
                "仅向 192.168.50.2 提供 7893 节点，其他来源被防火墙拒绝；只做 ping/Web 探测。"));

        // 3) Beryl 7 随身路由（GL-MT3600BE，独立网段）
        a.put(device(
                "beryl7",
                "Beryl 7 随身路由",
                "GL-MT3600BE · 官方 OpenWrt · Wi-Fi RA-5G/RA-2.4G",
                "192.168.10.1", 80, "http",
                "http://192.168.10.1/cgi-bin/luci/",
                Device.TYPE_ROUTER, "openwrt,beryl7,随身路由",
                "ping",
                "独立网段，手机未连 RA-5G 时探测不到属正常。支持网络来源切换（网线 / USB 共享 / Wi-Fi 中转）。"));

        return a;
    }

    private static JSONObject device(String id, String name, String role, String host, int port,
                                    String scheme, String adminUrl, String type, String tags,
                                    String probe, String note) {
        Device d = new Device();
        d.presetId = id;
        d.key = "p:" + id;
        d.name = name;
        d.role = role;
        d.host = host;
        d.port = port;
        d.scheme = scheme;
        d.adminUrl = adminUrl;
        d.type = type;
        d.tags = tags;
        d.probe = probe;
        d.note = note;
        d.hidden = false;
        d.modified = false;
        return d.toJson();
    }
}
