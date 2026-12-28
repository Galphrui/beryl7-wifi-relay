package com.ralprong.mmtportal;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 设备列表存储（仅本机，不上传）。
 *
 * 三份键：
 *   presets_overrides —— 用户对预置设备的修改（改名 / 改地址 / 隐藏），按 presetId 存 JSON
 *   user_devices     —— 用户手动添加的设备（JSON 数组），可编辑删除
 *   presets_order    —— 预置设备的显示顺序（可选）
 */
class DeviceStore {
    private final SharedPreferences sp;

    DeviceStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("mmt_devices", Context.MODE_PRIVATE);
    }

    /** 合并预置 + 自加，返回按预置顺序排列的列表（不含 hidden）。 */
    List<Device> all(boolean includeHidden) {
        List<Device> out = new ArrayList<Device>();
        JSONArray presets = PresetDevices.builtin();
        for (int i = 0; i < presets.length(); i++) {
            Device base = Device.fromJson(presets.optJSONObject(i));
            if (base == null) {
                continue;
            }
            String ov = sp.getString("po:" + base.presetId, null);
            if (ov != null && !ov.isEmpty()) {
                try {
                    Device merged = Device.fromJson(new JSONObject(ov));
                    if (merged != null) {
                        merged.key = base.key;
                        merged.presetId = base.presetId;
                        merged.modified = true;
                        base = merged;
                    }
                } catch (Exception ignored) {
                }
            }
            if (includeHidden || !base.hidden) {
                out.add(base);
            }
        }
        String user = sp.getString("user_devices", "[]");
        try {
            JSONArray ua = new JSONArray(user);
            for (int i = 0; i < ua.length(); i++) {
                Device d = Device.fromJson(ua.optJSONObject(i));
                if (d == null) {
                    continue;
                }
                if (d.key.isEmpty()) {
                    d.key = "u:" + UUID.randomUUID().toString();
                }
                if (includeHidden || !d.hidden) {
                    out.add(d);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    Device find(String key) {
        for (Device d : all(true)) {
            if (d.key != null && d.key.equals(key)) {
                return d;
            }
        }
        return null;
    }

    /** 保存设备：预置设备只写覆盖项；自建设备写入数组。 */
    void save(Device d) {
        if (d == null) {
            return;
        }
        if (d.isPreset()) {
            sp.edit().putString("po:" + d.presetId, d.toJson().toString()).apply();
            return;
        }
        if (d.key == null || d.key.isEmpty()) {
            d.key = "u:" + UUID.randomUUID().toString();
        }
        List<Device> list = all(true);
        List<Device> keep = new ArrayList<Device>();
        for (Device x : list) {
            if (!x.isPreset() && !x.key.equals(d.key)) {
                keep.add(x);
            }
        }
        keep.add(d);
        JSONArray arr = new JSONArray();
        for (Device x : keep) {
            arr.put(x.toJson());
        }
        sp.edit().putString("user_devices", arr.toString()).apply();
    }

    void delete(String key) {
        Device d = find(key);
        if (d == null) {
            return;
        }
        if (d.isPreset()) {
            sp.edit().remove("po:" + d.presetId).apply();
            return;
        }
        List<Device> keep = new ArrayList<Device>();
        for (Device x : all(true)) {
            if (!x.isPreset() && !x.key.equals(key)) {
                keep.add(x);
            }
        }
        JSONArray arr = new JSONArray();
        for (Device x : keep) {
            arr.put(x.toJson());
        }
        sp.edit().putString("user_devices", arr.toString()).apply();
    }

    /** 恢复全部预置（丢弃对预置的修改，不影响自加设备）。 */
    void restorePresets() {
        SharedPreferences.Editor ed = sp.edit();
        JSONArray presets = PresetDevices.builtin();
        for (int i = 0; i < presets.length(); i++) {
            JSONObject o = presets.optJSONObject(i);
            if (o != null) {
                ed.remove("po:" + o.optString("presetId", ""));
            }
        }
        ed.apply();
    }

    boolean hasPresetOverrides() {
        JSONArray presets = PresetDevices.builtin();
        for (int i = 0; i < presets.length(); i++) {
            String id = presets.optJSONObject(i).optString("presetId", "");
            if (!id.isEmpty() && sp.contains("po:" + id)) {
                return true;
            }
        }
        return false;
    }
}
