package com.cjyyxn.screenfilter.quicksetting;

import android.widget.Toast;

import com.cjyyxn.screenfilter.AppConfig;

public class QuickSettingFilter extends ModeTileService {
    @Override
    boolean isModeEnabled() {
        return AppConfig.isFilterOpenMode();
    }

    @Override
    public void onClick() {
        boolean enable = !isModeEnabled();
        AppConfig.setFilterOpenMode(enable);
        if (isModeEnabled() == enable) {
            Toast.makeText(this, enable ? "打开屏幕滤镜" : "关闭屏幕滤镜", Toast.LENGTH_SHORT).show();
        }
    }
}
