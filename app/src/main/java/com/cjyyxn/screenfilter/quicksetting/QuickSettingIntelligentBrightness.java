package com.cjyyxn.screenfilter.quicksetting;

import android.widget.Toast;

import com.cjyyxn.screenfilter.AppConfig;

public class QuickSettingIntelligentBrightness extends ModeTileService {
    @Override
    boolean isModeEnabled() {
        return AppConfig.isIntelligentBrightnessOpenMode();
    }

    @Override
    public void onClick() {
        boolean enable = !isModeEnabled();
        AppConfig.setIntelligentBrightnessOpenMode(enable);
        if (isModeEnabled() == enable) {
            Toast.makeText(this, enable ? "打开智能亮度" : "关闭智能亮度", Toast.LENGTH_SHORT).show();
        }
    }
}
