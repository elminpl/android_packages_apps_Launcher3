/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.launcher3.display

import android.content.ComponentCallbacks
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display.DEFAULT_DISPLAY
import com.android.launcher3.Flags
import com.android.launcher3.Utilities
import com.android.launcher3.display.LauncherDisplayInfo.Companion.CHANGE_SUPPORTED_BOUNDS
import com.android.launcher3.display.PortraitSize.Companion.from
import com.android.launcher3.util.MutableDiffAwareRef
import com.android.launcher3.util.WindowBounds
import com.android.launcher3.util.window.CachedDisplayInfo
import com.android.launcher3.util.window.WindowManagerProxy

/** Class to manage LauncherDisplayInfo for a single display */
class DisplayInfoContainer(
    val displayId: Int,
    val windowContext: Context,
    private val wmProxy: WindowManagerProxy,
) : ComponentCallbacks {

    private val isDesktopFormFactor =
        Flags.enableScalabilityForDesktopExperience() &&
            windowContext.packageManager.hasSystemFeature(PackageManager.FEATURE_PC)

    private var touchFirstPcTabletUi = WindowManagerProxy.isTouchFirstPcTabletUi(windowContext)
    private var cleanedUp = false
    private val observeTouchFirst =
        displayId == DEFAULT_DISPLAY && Utilities.isDesktopFormFactor(windowContext)
    private val touchFirstObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (!cleanedUp) notifyConfigChange()
            }
        }

    private val _info: MutableDiffAwareRef<LauncherDisplayInfo, Int> =
        MutableDiffAwareRef(getNewInfo())
    val info = _info.asListenable()

    init {
        windowContext.registerComponentCallbacks(this)
        if (observeTouchFirst) {
            for (key in listOf("pc_tablet_mode_switch_ui", "pc_tablet_mode")) {
                windowContext.contentResolver.registerContentObserver(
                    Settings.Global.getUriFor(key), false, touchFirstObserver
                )
            }
            // Catch a change between initial snapshot and registration.
            notifyConfigChange()
        }
    }

    override fun onConfigurationChanged(config: Configuration) {
        val info: LauncherDisplayInfo = _info.value
        if (
            config.densityDpi != info.densityDpi ||
                config.fontScale != info.fontScale ||
                (info.screenSizeDp != from(config.screenHeightDp, config.screenWidthDp)) ||
                windowContext.display.rotation != info.rotation ||
                (wmProxy.showDesktopTaskbarForFreeformDisplay(windowContext) !=
                    info.showDesktopTaskbarForFreeformDisplay) ||
                config.isNightModeActive != info.isNightModeActive ||
                touchFirstPcTabletUi != WindowManagerProxy.isTouchFirstPcTabletUi(windowContext)
        ) {
            notifyConfigChange()
        }
    }

    fun notifyConfigChange() {
        val oldInfo = _info.value
        val newTouchFirst = WindowManagerProxy.isTouchFirstPcTabletUi(windowContext)
        val touchFirstChanged = newTouchFirst != touchFirstPcTabletUi
        touchFirstPcTabletUi = newTouchFirst
        var newInfo = getNewInfo(oldInfo.perDisplayBounds)

        if (
            touchFirstChanged ||
                newInfo.densityDpi != oldInfo.densityDpi ||
                newInfo.fontScale != oldInfo.fontScale ||
                newInfo.navigationMode != oldInfo.navigationMode ||
                newInfo.showDesktopTaskbarForFreeformDisplay !=
                    oldInfo.showDesktopTaskbarForFreeformDisplay
        ) {
            // Bounds cache may not be valid anymore, recreate without cache
            newInfo = getNewInfo()
        }
        // Even equal bounds can require new hotseat padding after switching modes.
        val flags =
            oldInfo.diff(newInfo) or (if (touchFirstChanged) CHANGE_SUPPORTED_BOUNDS else 0)
        if (flags != 0) _info.dispatchValue(newInfo, flags)
    }

    private fun getNewInfo(
        perDisplayBounds: Map<CachedDisplayInfo, List<WindowBounds>> =
            wmProxy.estimateInternalDisplayBounds(windowContext)
    ) =
        LauncherDisplayInfo(
            windowContext,
            wmProxy,
            isDesktopFormFactor,
            perDisplayBounds,
            DisplayMetrics.DENSITY_DEVICE_STABLE,
        )

    override fun onLowMemory() {}

    fun cleanup() {
        cleanedUp = true
        if (observeTouchFirst) {
            windowContext.contentResolver.unregisterContentObserver(touchFirstObserver)
        }
        windowContext.unregisterComponentCallbacks(this)
    }
}
