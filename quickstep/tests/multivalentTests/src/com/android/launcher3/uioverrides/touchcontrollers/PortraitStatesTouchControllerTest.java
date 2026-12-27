/*
 * Copyright (C) 2018 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.uioverrides.touchcontrollers;

import static android.view.Display.DEFAULT_DISPLAY;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class PortraitStatesTouchControllerTest {
    @Test
    public void touchFirstRequiresBothModeSettingsOnPrimaryDisplay() {
        assertTrue(PortraitStatesTouchController.allowsWorkspaceSwipe(DEFAULT_DISPLAY, true, true));
        assertFalse(PortraitStatesTouchController.allowsWorkspaceSwipe(DEFAULT_DISPLAY, false, true));
        assertFalse(PortraitStatesTouchController.allowsWorkspaceSwipe(DEFAULT_DISPLAY, true, false));
        assertFalse(PortraitStatesTouchController.allowsWorkspaceSwipe(DEFAULT_DISPLAY, false, false));
    }

    @Test
    public void externalDisplayKeepsDesktopSwipePolicy() {
        assertFalse(PortraitStatesTouchController.allowsWorkspaceSwipe(1, true, true));
    }
    @Test
    public void onlyTouchscreenAddsNewSwipeOrigins() {
        assertTrue(PortraitStatesTouchController.allowsHomeSwipe(false, false, true, true));
        assertFalse(PortraitStatesTouchController.allowsHomeSwipe(false, false, true, false));
        assertFalse(PortraitStatesTouchController.allowsHomeSwipe(false, false, false, true));
        assertTrue(PortraitStatesTouchController.allowsHomeSwipe(true, false, false, false));
        assertTrue(PortraitStatesTouchController.allowsHomeSwipe(false, true, false, false));
    }
}
