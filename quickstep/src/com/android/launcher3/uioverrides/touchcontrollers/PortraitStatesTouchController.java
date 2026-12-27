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

import static com.android.launcher3.AbstractFloatingView.TYPE_TOUCH_CONTROLLER_NO_INTERCEPT;
import static com.android.launcher3.AbstractFloatingView.getTopOpenViewWithType;
import static com.android.launcher3.LauncherState.ALL_APPS;
import static com.android.launcher3.LauncherState.NORMAL;
import static com.android.launcher3.LauncherState.OVERVIEW;
import static com.android.launcher3.MotionEventsUtils.isTrackpadMotionEvent;
import static com.android.launcher3.taskbar.TaskbarManagerImpl.ENABLE_TASKBAR_URI;
import static com.android.window.flags.Flags.betterDeskDeactivationInRecentsTransition;

import android.provider.Settings;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.WindowInsets;

import androidx.annotation.VisibleForTesting;

import com.android.internal.jank.Cuj;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.Utilities;
import com.android.launcher3.allapps.AllAppsTransitionController;
import com.android.launcher3.display.DisplayController;
import com.android.launcher3.states.StateAnimationConfig;
import com.android.launcher3.testing.shared.ResourceUtils;
import com.android.launcher3.touch.AbstractStateChangeTouchController;
import com.android.launcher3.touch.AllAppsSwipeController;
import com.android.launcher3.touch.SingleAxisSwipeDetector;
import com.android.launcher3.uioverrides.QuickstepLauncher;
import com.android.launcher3.uioverrides.states.OverviewState;
import com.android.launcher3.util.SettingsCache;
import com.android.launcher3.util.WindowBlurState;
import com.android.quickstep.SystemUiProxy;
import com.android.systemui.contextualeducation.GestureType;
import com.android.systemui.shared.system.InteractionJankMonitorWrapper;

/**
 * Touch controller for handling various state transitions in portrait UI.
 */
public class PortraitStatesTouchController extends AbstractStateChangeTouchController {

    private static final String TAG = "PortraitStatesTouchCtrl";

    private final PortraitOverviewStateTouchHelper mOverviewPortraitStateTouchHelper;
    /** Height of the bottom edge zone, above the taskbar or navigation bar (in pixels). */
    private final int mBottomEdgeHeight;

    public PortraitStatesTouchController(Launcher l) {
        super(l, SingleAxisSwipeDetector.VERTICAL);
        mOverviewPortraitStateTouchHelper = new PortraitOverviewStateTouchHelper(l);
        mBottomEdgeHeight = ResourceUtils.getNavbarSize(
                ResourceUtils.NAVBAR_BOTTOM_GESTURE_SIZE, l.getResources());
    }

    @Override
    protected boolean canInterceptTouch(MotionEvent ev) {
        // Keep the desktop's bottom-edge policy (issue #243), but allow touch-first tablet
        // mode to open All Apps by swiping the workspace. Mouse input remains unchanged.
        boolean isNormal = mLauncher.isInState(NORMAL);
        boolean touchFirst = isNormal && isTouchFirstPcTabletMode();
        boolean interceptAnywhere = isNormal && allowsHomeSwipe(
                isTrackpadMotionEvent(ev), isAtBottomEdge(ev, touchFirst), touchFirst,
                ev.isFromSource(InputDevice.SOURCE_TOUCHSCREEN));
        if (mCurrentAnimation != null) {
            AllAppsTransitionController allAppsController = mLauncher.getAllAppsController();
            if (ev.getY() >= allAppsController.getShiftRange() * allAppsController.getProgress()
                    || interceptAnywhere) {
                // If we are already animating from a previous state, we can intercept as long as
                // the touch is below the current all apps progress (to allow for double swipe).
                return true;
            }
            // Otherwise, don't intercept so they can scroll recents, dismiss a task, etc.
            return false;
        }
        if (isNormal && !interceptAnywhere) {
            return false;
        }
        if (mLauncher.isInState(ALL_APPS)) {
            // In all-apps only listen if the container cannot scroll itself
            if (!mLauncher.getAppsView().shouldContainerScroll(ev)) {
                return false;
            }
        } else if (mLauncher.isInState(OVERVIEW)) {
            if (!mOverviewPortraitStateTouchHelper.canInterceptTouch(ev)) {
                return false;
            }
        } else {
            // For non-normal states, only listen if the event originated below the hotseat height
            if (!interceptAnywhere && !isTouchOverHotseat(mLauncher, ev)) {
                return false;
            }
        }
        if (getTopOpenViewWithType(mLauncher, TYPE_TOUCH_CONTROLLER_NO_INTERCEPT) != null) {
            return false;
        }
        return true;
    }

    @Override
    protected LauncherState getTargetState(LauncherState fromState, boolean isDragTowardPositive) {
        if (fromState == ALL_APPS && !isDragTowardPositive) {
            return NORMAL;
        } else if (fromState == NORMAL && shouldOpenAllApps(isDragTowardPositive)) {
            return ALL_APPS;
        }
        return fromState;
    }

    @Override
    protected StateAnimationConfig getConfigForStates(
            LauncherState fromState, LauncherState toState) {
        final StateAnimationConfig config = new StateAnimationConfig();
        config.animProps |= StateAnimationConfig.USER_CONTROLLED;
        if (fromState == NORMAL && toState == ALL_APPS) {
            AllAppsSwipeController.applyNormalToAllAppsAnimConfig(config);
        } else if (fromState == ALL_APPS && toState == NORMAL) {
            AllAppsSwipeController.applyAllAppsToNormalConfig(config);
        }
        return config;
    }

    @Override
    protected float initCurrentAnimation() {
        float range = getShiftRange();
        long maxAccuracy = (long) (2 * range);

        float startVerticalShift = mFromState.getVerticalProgress(mLauncher) * range;
        float endVerticalShift = mToState.getVerticalProgress(mLauncher) * range;

        float totalShift = endVerticalShift - startVerticalShift;

        final StateAnimationConfig config = totalShift == 0 ? new StateAnimationConfig()
                : getConfigForStates(mFromState, mToState);
        config.duration = maxAccuracy;

        if (mCurrentAnimation != null) {
            mCurrentAnimation.getTarget().removeListener(mClearStateOnCancelListener);
            mCurrentAnimation.dispatchOnCancel();
        }

        mGoingBetweenStates = true;
        mCurrentAnimation = mLauncher.getStateManager()
                .createAnimationToNewWorkspace(mToState, config);
        mCurrentAnimation.getTarget().addListener(mClearStateOnCancelListener);

        if (totalShift == 0) {
            totalShift = Math.signum(mFromState.ordinal - mToState.ordinal)
                    * OverviewState.getDefaultSwipeHeight(mLauncher);
        }
        return 1 / totalShift;
    }

    @Override
    protected void onSwipeInteractionCompleted(LauncherState targetState) {
        super.onSwipeInteractionCompleted(targetState);
        SystemUiProxy sysUIProxy = SystemUiProxy.INSTANCE.get(mLauncher);
        if (!betterDeskDeactivationInRecentsTransition()
                && mStartState == NORMAL && targetState == OVERVIEW) {
            sysUIProxy.onOverviewShown(true, TAG);
        }

        if (targetState == OVERVIEW) {
            sysUIProxy.updateContextualEduStats(
                    mDetector.isTrackpadGesture(), GestureType.OVERVIEW);
        } else if (targetState == ALL_APPS && !mDetector.isTrackpadGesture()) {
            // Only update if it is touch gesture as trackpad gesture is not relevant for all apps
            // which only provides keyboard education.
            sysUIProxy.updateContextualEduStats(
                    /* isTrackpadGesture= */ false, GestureType.ALL_APPS);
        }
    }

    private boolean isTouchFirstPcTabletMode() {
        if (!Utilities.isDesktopFormFactor(mLauncher)
                || mLauncher.getDisplay() == null
                || mLauncher.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) {
            return false;
        }
        // Keep the policy in sync with DesktopDisplayModeController.
        return allowsWorkspaceSwipe(
                mLauncher.getDisplay().getDisplayId(),
                Settings.Global.getInt(mLauncher.getContentResolver(),
                        "pc_tablet_mode_switch_ui", 0) != 0,
                Settings.Global.getInt(mLauncher.getContentResolver(),
                        "pc_tablet_mode", 0) != 0);
    }

    @VisibleForTesting
    static boolean allowsWorkspaceSwipe(int displayId, boolean switchUi, boolean tabletMode) {
        return displayId == Display.DEFAULT_DISPLAY && switchUi && tabletMode;
    }

    @VisibleForTesting
    static boolean allowsHomeSwipe(boolean trackpad, boolean bottomEdge, boolean touchFirst,
            boolean touchscreen) {
        return trackpad || bottomEdge || (touchFirst && touchscreen);
    }

    /**
     * Whether the touch starts at the bottom edge: on the taskbar or navigation bar when the
     * launcher gets it, else within the system's bottom gesture height from the screen's bottom.
     */
    private boolean isAtBottomEdge(MotionEvent ev, boolean touchFirst) {
        DeviceProfile dp = mLauncher.getDeviceProfile();
        int bottomInset = dp.getInsets().bottom;
        if (touchFirst && dp.getDeviceProperties().getTaskbarConfiguration().isTaskbarPresent()
                && !dp.getDeviceProperties().getDeviceConfiguration().isGestureMode()
                && SettingsCache.INSTANCE.get(mLauncher).getValue(ENABLE_TASKBAR_URI)
                && !DisplayController.getInfo(mLauncher).getShowDesktopTaskbarForFreeformDisplay()) {
            // Home may reserve space for a separate PC navigation pill. That synthetic
            // workspace inset is not an expanded mouse/pen swipe starting zone.
            WindowInsets insets = mLauncher.getDragLayer().getRootWindowInsets();
            DisplayCutout cutout = insets == null ? null : insets.getDisplayCutout();
            bottomInset = cutout == null ? 0 : cutout.getSafeInsetBottom();
        }
        int edge = Math.max(bottomInset, mBottomEdgeHeight);
        return ev.getY() >= mLauncher.getDragLayer().getHeight() - edge;
    }

    /**
     * Whether the motion event is over the hotseat.
     *
     * @param launcher the launcher activity
     * @param ev       the event to check
     * @return true if the event is over the hotseat
     */
    static boolean isTouchOverHotseat(Launcher launcher, MotionEvent ev) {
        DeviceProfile dp = launcher.getDeviceProfile();
        int hotseatHeight = dp.getHotseatProfile().getBarSizePx() + dp.getInsets().bottom;
        return (ev.getY() >= (launcher.getDragLayer().getHeight() - hotseatHeight));
    }

    @Override
    public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getAction()) {
            case MotionEvent.ACTION_DOWN:
                InteractionJankMonitorWrapper.begin(
                        mLauncher.getRootView(), Cuj.CUJ_LAUNCHER_OPEN_ALL_APPS, /*tag=*/ "swipe");
                InteractionJankMonitorWrapper.begin(
                        mLauncher.getRootView(), Cuj.CUJ_LAUNCHER_CLOSE_ALL_APPS_SWIPE);
                break;

            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                InteractionJankMonitorWrapper.cancel(Cuj.CUJ_LAUNCHER_OPEN_ALL_APPS);
                InteractionJankMonitorWrapper.cancel(Cuj.CUJ_LAUNCHER_CLOSE_ALL_APPS_SWIPE);
                break;
        }
        return super.onControllerInterceptTouchEvent(ev);

    }

    @Override
    protected void onReinitToState(LauncherState newToState) {
        super.onReinitToState(newToState);
        if (WindowBlurState.getInstance(mLauncher).getValue() && newToState == ALL_APPS) {
            // About to start blurring during swipe to All Apps; prepare the renderer.
            ((QuickstepLauncher) mLauncher).getDepthController().setEarlyWakeup(true);
        }
        if (newToState != ALL_APPS) {
            InteractionJankMonitorWrapper.cancel(Cuj.CUJ_LAUNCHER_OPEN_ALL_APPS);
        }
        if (newToState != NORMAL) {
            InteractionJankMonitorWrapper.cancel(Cuj.CUJ_LAUNCHER_CLOSE_ALL_APPS_SWIPE);
        }
    }

    @Override
    protected void onReachedFinalState(LauncherState toState) {
        super.onReachedFinalState(toState);
        if (toState == ALL_APPS) {
            InteractionJankMonitorWrapper.end(Cuj.CUJ_LAUNCHER_OPEN_ALL_APPS);
        } else if (toState == NORMAL) {
            InteractionJankMonitorWrapper.end(Cuj.CUJ_LAUNCHER_CLOSE_ALL_APPS_SWIPE);
        }
    }

    @Override
    protected void clearState() {
        super.clearState();
        InteractionJankMonitorWrapper.cancel(Cuj.CUJ_LAUNCHER_OPEN_ALL_APPS);
        InteractionJankMonitorWrapper.cancel(Cuj.CUJ_LAUNCHER_CLOSE_ALL_APPS_SWIPE);
    }
}
