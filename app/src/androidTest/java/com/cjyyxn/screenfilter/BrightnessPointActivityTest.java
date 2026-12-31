package com.cjyyxn.screenfilter;

import android.view.View;
import android.view.View.MeasureSpec;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.cjyyxn.screenfilter.ui.BrightnessPointActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class BrightnessPointActivityTest {
    @Test
    public void editorOpensAndKeepsAddVisibleInShortWindow() {
        AppConfig.init(ApplicationProvider.getApplicationContext());
        try (ActivityScenario<BrightnessPointActivity> scenario =
                     ActivityScenario.launch(BrightnessPointActivity.class)) {
            scenario.onActivity(activity -> {
                ViewGroup content = activity.findViewById(android.R.id.content);
                View editor = content.getChildAt(0);
                float density = activity.getResources().getDisplayMetrics().density;
                int width = Math.round(640 * density);
                int height = Math.round(320 * density);
                editor.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
                editor.layout(0, 0, width, height);

                View add = editor.findViewById(R.id.bt_list_brightness_point_add);
                assertTrue(add.isShown());
                assertTrue(add.getHeight() > 0);
                assertTrue(add.getBottom() <= height - editor.getPaddingBottom());
            });
        }
    }
}
