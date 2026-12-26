package com.cjyyxn.screenfilter;

import org.junit.Test;
import org.w3c.dom.Element;

import java.io.File;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class AccessibilityConfigTest {
    @Test
    public void defaultServiceOnlyNeedsGesturesForScreenshotTile() throws Exception {
        Element config = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/xml/app_accessibility.xml")).getDocumentElement();
        assertEquals("true", config.getAttribute("android:canPerformGestures"));
        assertFalse(config.hasAttribute("android:canRetrieveWindowContent"));
        assertFalse(config.hasAttribute("android:canRequestFilterKeyEvents"));
        assertFalse(config.hasAttribute("android:accessibilityEventTypes"));
        assertFalse(config.hasAttribute("android:accessibilityFlags"));
    }
}
