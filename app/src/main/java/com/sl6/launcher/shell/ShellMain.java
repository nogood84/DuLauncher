package com.sl6.launcher.shell;

import android.graphics.Rect;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Runs inside app_process started from the ADB shell (uid 2000), never inside the app:
 *   CLASSPATH=<base.apk> app_process /system/bin com.sl6.launcher.shell.ShellMain freeform PKG DISPLAY L T R B
 *   ... ShellMain fullscreen PKG
 * Uses IActivityTaskManager (API 29) by reflection: setTaskResizeable → setTaskWindowingMode(FREEFORM)
 * → resizeTask, the order OverDrive's ClusterFreeformWindow documents (resizeTask throws unless the
 * task is already freeform). Prints "OK" or "ERR <reason>".
 */
public final class ShellMain {
    private static final int WINDOWING_MODE_FULLSCREEN = 1;
    private static final int WINDOWING_MODE_FREEFORM = 5;
    private static final int RESIZE_MODE_FORCE_RESIZEABLE = 2;
    private static final int RESIZE_MODE_USER = 1;

    public static void main(String[] args) {
        try {
            String cmd = args.length > 0 ? args[0] : "";
            Object atm = atm();
            if ("freeform".equals(cmd)) {
                String pkg = args[1];
                int display = Integer.parseInt(args[2]);
                Rect r = new Rect(Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                        Integer.parseInt(args[5]), Integer.parseInt(args[6]));
                int task = findTask(atm, pkg, display);
                if (task < 0) { System.out.println("ERR no task for " + pkg + " on display " + display); return; }
                call(atm, "setTaskResizeable", task, RESIZE_MODE_FORCE_RESIZEABLE);
                Object mode = call(atm, "setTaskWindowingMode", task, WINDOWING_MODE_FREEFORM, true);
                try {
                    call(atm, "resizeTask", task, r, RESIZE_MODE_USER);
                } catch (Throwable t) {
                    System.out.println("ERR resize refused (freeform support off?) mode=" + mode + " " + root(t));
                    return;
                }
                System.out.println("OK task=" + task);
            } else if ("fullscreen".equals(cmd)) {
                String pkg = args[1];
                int task = findTask(atm, pkg, -1);
                if (task < 0) { System.out.println("OK none"); return; }
                try { call(atm, "resizeTask", task, null, RESIZE_MODE_USER); } catch (Throwable ignored) {}
                call(atm, "setTaskWindowingMode", task, WINDOWING_MODE_FULLSCREEN, false);
                System.out.println("OK task=" + task);
            } else {
                System.out.println("ERR usage");
            }
        } catch (Throwable t) {
            System.out.println("ERR " + root(t));
        }
    }

    private static String root(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t.toString();
    }

    private static Object atm() throws Exception {
        Class<?> c = Class.forName("android.app.ActivityTaskManager");
        Method m = c.getMethod("getService");
        return m.invoke(null);
    }

    private static Object call(Object o, String name, Object... args) throws Throwable {
        for (Method m : o.getClass().getMethods()) {
            if (!m.getName().equals(name) || m.getParameterTypes().length != args.length) continue;
            try { return m.invoke(o, args); }
            catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
        }
        throw new NoSuchMethodException(name);
    }

    /** Top task of [pkg] on [display] (any display when -1), from getAllStackInfos(). */
    @SuppressWarnings("unchecked")
    private static int findTask(Object atm, String pkg, int display) throws Throwable {
        List<Object> stacks = (List<Object>) call(atm, "getAllStackInfos");
        for (Object s : stacks) {
            int d = getInt(s, "displayId");
            if (display >= 0 && d != display) continue;
            int[] ids = (int[]) get(s, "taskIds");
            String[] names = (String[]) get(s, "taskNames");
            if (ids == null || names == null) continue;
            for (int i = names.length - 1; i >= 0; i--) {
                if (names[i] != null && names[i].startsWith(pkg + "/")) return ids[i];
            }
        }
        return -1;
    }

    private static Object get(Object o, String f) throws Exception {
        Field field = o.getClass().getField(f);
        return field.get(o);
    }

    private static int getInt(Object o, String f) {
        try { return ((Number) get(o, f)).intValue(); } catch (Exception e) { return -1; }
    }
}
