#!/usr/bin/env python3
"""Touch-first branch's small host-JDK regression suite, not an Android build."""
import itertools
from pathlib import Path
import re
import subprocess
import sys
import tempfile

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
FRAMEWORK_FILE = "packages/SystemUI/src/com/android/systemui/statusbar/phone/ShadeTouchableRegionManager.java"
LAUNCHER = {
    "TaskbarActivityContext": "quickstep/src/com/android/launcher3/taskbar/TaskbarActivityContext.java",
    "PortraitStatesTouchController": "quickstep/src/com/android/launcher3/uioverrides/touchcontrollers/PortraitStatesTouchController.java",
    "NavbarButtonsViewController": "quickstep/src/com/android/launcher3/taskbar/NavbarButtonsViewController.java",
    "DeviceProfile": "src/com/android/launcher3/DeviceProfile.java",
    "WindowManagerProxy": "src/com/android/launcher3/util/window/WindowManagerProxy.java",
    "PortraitStatesTouchControllerTest": "quickstep/tests/multivalentTests/src/com/android/launcher3/uioverrides/touchcontrollers/PortraitStatesTouchControllerTest.java",
}
IS_FRAMEWORK = (ROOT / FRAMEWORK_FILE).is_file()
FILES = [FRAMEWORK_FILE] if IS_FRAMEWORK else list(LAUNCHER.values())

def extract(path, name):
    """Use the verbatim method definition from the checked-out production source."""
    source = (ROOT / path).read_text()
    m = re.search(r"static (?:boolean|int) " + name + r"\([^)]*\)\s*\{", source)
    if not m:
        raise AssertionError(f"Missing policy method {name}: {path}")
    end = m.end()
    level = 1
    while level:
        level += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[m.start():end]

if IS_FRAMEWORK:
    definitions = [(FRAMEWORK_FILE, "shouldUseFullDesktopAuthenticationRegion")]
    tests = r"""
        for (int mask=0; mask<16; mask++) {
            boolean primary = (mask & 1) != 0, alternate = (mask & 2) != 0;
            boolean lock = (mask & 4) != 0, overlay = (mask & 8) != 0;
            check(shouldUseFullDesktopAuthenticationRegion(primary, alternate, lock, overlay)
                    == (mask != 0), "desktop authentication", mask);
        }
    """
else:
    definitions = [
        (LAUNCHER["TaskbarActivityContext"], "getAutoHideWindowSizeForState"),
        (LAUNCHER["PortraitStatesTouchController"], "allowsWorkspaceSwipe"),
        (LAUNCHER["PortraitStatesTouchController"], "allowsHomeSwipe"),
        (LAUNCHER["NavbarButtonsViewController"], "shouldShowPcNavPill"),
        (LAUNCHER["DeviceProfile"], "calculateSeparatePcHotseatSpacing"),
        (LAUNCHER["WindowManagerProxy"], "getLargeScreenBottomNavInset"),
    ]
    tests = r"""
        for (int mask=0; mask<8; mask++) {
            boolean auto = (mask & 1)!=0, revealed = (mask & 2)!=0, bouncer = (mask & 4)!=0;
            check(getAutoHideWindowSizeForState(202,6,auto,revealed,bouncer)
                    == (mask == 1 ? 6 : 202), "auto-hide and bouncer", mask);
        }
        for (int display : new int[]{0,1,2}) {
            for (int mask=0; mask<4; mask++) {
                check(allowsWorkspaceSwipe(display,(mask&1)!=0,(mask&2)!=0)
                        == (display == 0 && mask == 3), "display and settings", display*4+mask);
            }
        }
        for (int mask=0; mask<16; mask++) {
            boolean trackpad=(mask&1)!=0, edge=(mask&2)!=0, mode=(mask&4)!=0, touch=(mask&8)!=0;
            boolean expected = (mask & 3) != 0 || (mask & 12) == 12;
            check(allowsHomeSwipe(trackpad,edge,mode,touch)==expected, "input source",mask);
        }
        for (int mask=0; mask<16; mask++) {
            boolean mode=(mask&1)!=0, lock=(mask&2)!=0, occluded=(mask&4)!=0, bouncer=(mask&8)!=0;
            // All standard desktop cases retain original pill; in Touch-first, authentication
            // hides the background, but an occluding app retains it when no bouncer is showing.
            boolean expected = !mode || (mask == 1 || mask == 5 || mask == 7);
            check(shouldShowPcNavPill(mode,lock,occluded,bouncer)==expected,"navigation pill",mask);
        }
        int[][] spacing = {{1920,820,20,560},{1200,820,20,200},{600,820,20,0},
                          {801,820,20,0},{1000,820,20,100},{1000,800,0,100}};
        for (int i=0;i<spacing.length;i++) {
            int[] p=spacing[i];
            check(calculateSeparatePcHotseatSpacing(p[0],p[1],p[2])==p[3],"hotseat spacing",i);
        }
        for (int mask=0; mask<4; mask++) {
            for (int reported : new int[]{0,6,76,111,202}) {
                int expected = (mask&1)==0 ? 48 : (mask&2)==0 ? 0 : reported > 76 ? reported : 76;
                check(getLargeScreenBottomNavInset((mask&1)!=0,(mask&2)!=0,48,76,reported)
                    == expected, "separate nav inset", mask*1000+reported);
            }
        }
    """

parser = r'''
import java.util.*;
import javax.tools.*;
import com.sun.source.util.JavacTask;
public class ParseJava {
    public static void main(String[] args) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var manager = compiler.getStandardFileManager(diagnostics, null, null)) {
            var files = manager.getJavaFileObjectsFromStrings(Arrays.asList(args));
            var task = (JavacTask) compiler.getTask(null, manager, diagnostics,
                    List.of("-proc:none"), null, files);
            int count = 0;
            for (var unit : task.parse()) {
                System.out.println("PARSED " + unit.getSourceFile().getName()); count++;
            }
            diagnostics.getDiagnostics().forEach(System.out::println);
            long errors = diagnostics.getDiagnostics().stream()
                    .filter(x -> x.getKind()==Diagnostic.Kind.ERROR).count();
            if (errors != 0) throw new AssertionError(errors+" syntax errors");
            System.out.println("PASS: "+count+" Java source files parsed (not Android compilation)");
        }
    }
}
'''
smoke = """
public class PolicySmoke {
    static class Display { static final int DEFAULT_DISPLAY=0; }
    static int checks;
    static void check(boolean ok,String name,int scenario) {
        checks++;
        if (!ok) throw new AssertionError(name+" case "+scenario);
    }
""" + "\n".join(extract(path, name) for path,name in definitions) + """
    public static void main(String[] args) {
""" + tests + """
        System.out.println("PASS: "+checks+" extracted production Java policy cases");
    }
}
"""

with tempfile.TemporaryDirectory() as tmp:
    tmp = Path(tmp)
    (tmp / "ParseJava.java").write_text(parser)
    (tmp / "PolicySmoke.java").write_text(smoke)
    subprocess.run(["java", str(tmp / "ParseJava.java"), *[str(ROOT/p) for p in FILES]],
                   check=True)
    subprocess.run(["java", str(tmp / "PolicySmoke.java")], check=True)
print("Android/Kotlin compilation and on-device tests are NOT covered by this suite.")
