package com.ralprong.mmtportal;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 一台可管理的设备（软路由 / 博客 / 其他服务）。
 *
 * 预置设备与用户自加设备分开存储：预置的允许改名、改地址、隐藏，但可通过「恢复预置」一键还原；
 * 自加的允许编辑与删除。type / tags 为后续扩展预留字段，不在界面代码里写死具体设备。
 */
class Device {
    static final String TYPE_ROUTER = "router";
    static final String TYPE_BLOG = "blog";
    static final String TYPE_SERVICE = "service";

    /** 预置 ID（稳定不变，用于「恢复预置」）；用户自加设备为空。 */
    String presetId;
    /** 存储键：预置用 "p:" + presetId，自加用 "u:" + uuid。 */
    String key;
    String name;
    String role;
    String host;
    int port;
    String scheme;
    String adminUrl;
    String type;
    String tags;
    /** 探测方式：ping / http / none。 */
    String probe;
    String note;
    boolean hidden;
    /** 仅预置设备：用户是否修改过（改名/改地址等），用于提示可恢复。 */
    boolean modified;

    boolean isPreset() {
        return presetId != null && !presetId.isEmpty();
    }

    String displayAddress() {
        return scheme + "://" + host + ":" + port;
    }

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("presetId", presetId == null ? "" : presetId);
            o.put("key", key == null ? "" : key);
            o.put("name", name == null ? "" : name);
            o.put("role", role == null ? "" : role);
            o.put("host", host == null ? "" : host);
            o.put("port", port);
            o.put("scheme", scheme == null ? "http" : scheme);
            o.put("adminUrl", adminUrl == null ? "" : adminUrl);
            o.put("type", type == null ? TYPE_SERVICE : type);
            o.put("tags", tags == null ? "" : tags);
            o.put("probe", probe == null ? "http" : probe);
            o.put("note", note == null ? "" : note);
            o.put("hidden", hidden);
            o.put("modified", modified);
        } catch (JSONException ignored) {
        }
        return o;
    }

    static Device fromJson(JSONObject o) {
        if (o == null) {
            return null;
        }
        Device d = new Device();
        d.presetId = o.optString("presetId", "");
        d.key = o.optString("key", "");
        d.name = o.optString("name", "");
        d.role = o.optString("role", "");
        d.host = o.optString("host", "");
        d.port = o.optInt("port", 80);
        d.scheme = o.optString("scheme", "http");
        d.adminUrl = o.optString("adminUrl", "");
        d.type = o.optString("type", TYPE_SERVICE);
        d.tags = o.optString("tags", "");
        d.probe = o.optString("probe", "http");
        d.note = o.optString("note", "");
        d.hidden = o.optBoolean("hidden", false);
        d.modified = o.optBoolean("modified", false);
        if (d.key.isEmpty()) {
            d.key = d.isPreset() ? ("p:" + d.presetId) : "";
        }
        return d;
    }
}
