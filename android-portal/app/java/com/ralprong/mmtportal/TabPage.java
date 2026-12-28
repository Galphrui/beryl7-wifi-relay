package com.ralprong.mmtportal;

import android.view.View;

import org.json.JSONObject;

/** One native page inside the main shell (home / status / modes / monitor / settings). */
interface TabPage {
    View build();

    void onConfig(JSONObject config);

    void onStatus(JSONObject status);

    void onShown();

    void onHidden();
}
