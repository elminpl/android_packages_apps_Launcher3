# Touch-first tablet UI — integration test branch

This branch is for testing only, not for direct upstream merge. It pairs with the branch of the same name (`test/touch-first-regression-646-648-651`) in the other fork:

- https://github.com/elminpl/android_frameworks_base/tree/test/touch-first-regression-646-648-651
- https://github.com/elminpl/android_packages_apps_Launcher3/tree/test/touch-first-regression-646-648-651

It integrates SystemUI PR #8 and Launcher3 PRs #9–#13 for device issues #646, #648, #651. The code merge commit in this repository is `a779e5111650aa8bdebf1d13a72030f3f2456a47`, using upstream `92554d24feebc90122d5a8cd3e1d8c41e8ae4cc3` as its first parent.

## Host checks

Run `python3 .github/ci/touch_first_regression.py .` using JDK 21. The workflow checks whitespace, Java syntax via the JDK parser, and small host-side tests that extract production Java policy methods. Launcher3 has 78 cases; SystemUI has 16 cases. This does **not** resolve Android APIs, compile Kotlin, build APKs or run Android instrumentation tests.

## Required before marking the PRs ready

Use both integration branches in a matching Android 17 / lineage-next development build (not a production install). Compile Launcher3 and SystemUI with their real Android dependencies, then run their applicable multivalent/unit tests and validate on a physical PC/tablet:

- Switch Touch-first on/off without restarting and verify the desktop layout and external displays.
- Check landscape/portrait, DPI, workspace icons, pinned apps, hotseat-to-taskbar animation and both nav modes.
- Enable and disable auto-hide; try quick reveal/collapse, IME, notifications, drag/drop, mouse, touchscreen and trackpad.
- Lock and unlock in both orientations, rotate during PIN entry, verify Back, occluded lockscreen and camera; verify touches outside unlocked shade overlays still reach the app.
- Open All Apps by touchscreen swipe from Home, verify mouse/pen/trackpad and external display keep the old gesture rules.
- Switch through fullscreen, freeform and split tasks / external displays in Recents and keyboard quick switching.
- Confirm app launch mode and state remain correct after a reboot.

Independent sensor S3 and icon duplication/data loss reports are not claimed fixed by this branch. Device tests are outstanding.
