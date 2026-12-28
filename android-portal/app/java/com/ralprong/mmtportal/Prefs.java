package com.ralprong.mmtportal;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("mmt_portal", Context.MODE_PRIVATE);
    }

    public String getServerUrl() {
        String v = sp.getString("server_url", PortalClient.DEFAULT_SERVER);
        return (v == null || v.trim().isEmpty()) ? PortalClient.DEFAULT_SERVER : v;
    }

    public void setServerUrl(String v) {
        sp.edit().putString("server_url", v).apply();
    }

    public String getPassword() {
        String v = sp.getString("password", "");
        return v == null ? "" : v;
    }

    public void setPassword(String v) {
        sp.edit().putString("password", v == null ? "" : v).apply();
    }

    public boolean isAutoLogin() {
        return sp.getBoolean("auto_login", false);
    }

    public void setAutoLogin(boolean v) {
        sp.edit().putBoolean("auto_login", v).apply();
    }

    public boolean isWifiBind() {
        return sp.getBoolean("wifi_bind", true);
    }

    public void setWifiBind(boolean v) {
        sp.edit().putBoolean("wifi_bind", v).apply();
    }

    public String getCachedConfig() {
        String v = sp.getString("cached_config", "");
        return v == null ? "" : v;
    }

    public void setCachedConfig(String v) {
        sp.edit().putString("cached_config", v == null ? "" : v).apply();
    }

    public String getCachedStatus() {
        String v = sp.getString("cached_status", "");
        return v == null ? "" : v;
    }

    public void setCachedStatus(String v) {
        sp.edit().putString("cached_status", v == null ? "" : v).apply();
    }

    /** Portal session cookie in "name=value" form (mmtest_portal_session=...). */
    public String getCookie() {
        String v = sp.getString("session_cookie", "");
        return v == null ? "" : v;
    }

    public void setCookie(String v) {
        sp.edit().putString("session_cookie", v == null ? "" : v).apply();
    }
}
