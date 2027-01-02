package io.github.hom27.hockey;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.webkit.WebView;

import java.io.PrintWriter;
import java.io.StringWriter;

/** If the app falls, the reason is kept and shown at the next start, so that it can be sent as a photo. Nothing leaves the phone. */
final class Trouble {
    private static boolean watching;

    private Trouble() {
    }

    static void watch(Context context) {
        if (watching) return;
        watching = true;
        Thread.UncaughtExceptionHandler usual = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            try {
                box(context).edit().putString("last", text(e)).commit();
            } catch (Throwable ignored) {
                // nothing more can be done
            }
            if (usual != null) usual.uncaughtException(thread, e);
        });
    }

    /** The reason of the last fall, told once. */
    static String last(Context context) {
        String s = box(context).getString("last", null);
        if (s != null) box(context).edit().remove("last").commit();
        return s;
    }

    static String text(Throwable e) {
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        String s = w.toString();
        return s.length() > 1800 ? s.substring(0, 1800) : s;
    }

    static String phone() {
        String view;
        try {
            PackageInfo p = WebView.getCurrentWebViewPackage();
            view = p == null ? "none" : p.packageName + " " + p.versionName;
        } catch (Throwable e) {
            view = "error " + e;
        }
        return Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (" + Build.VERSION.SDK_INT + "), WebView: " + view;
    }

    private static SharedPreferences box(Context context) {
        return context.getSharedPreferences("trouble", Context.MODE_PRIVATE);
    }
}
