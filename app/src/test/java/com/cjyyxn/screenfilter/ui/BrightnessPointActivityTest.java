package com.cjyyxn.screenfilter.ui;

import com.androidplot.xy.XYSeries;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class BrightnessPointActivityTest {
    @Test
    public void extensionUsesLastBrightnessWithoutAddingASavedPoint() {
        List<float[]> points = Arrays.asList(new float[]{0, 0f}, new float[]{5000, 0.75f});
        XYSeries extension = BrightnessPointActivity.curveExtension(points, 6000);
        assertEquals(2, extension.size());
        assertEquals(5000f, extension.getX(0).floatValue(), 0f);
        assertEquals(6000f, extension.getX(1).floatValue(), 0f);
        assertEquals(75f, extension.getY(0).floatValue(), 0f);
        assertEquals(75f, extension.getY(1).floatValue(), 0f);
        assertEquals(2, points.size());
        assertEquals(5000f, points.get(1)[0], 0f);
    }

    @Test
    public void noExtensionWithoutAGap() {
        List<float[]> points = Collections.singletonList(new float[]{5000, 1f});
        assertNull(BrightnessPointActivity.curveExtension(points, 5000));
        assertNull(BrightnessPointActivity.curveExtension(points, 4000));
        assertNull(BrightnessPointActivity.curveExtension(Collections.emptyList(), 6000));
    }
}
