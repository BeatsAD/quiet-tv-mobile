package home.quiet.mobile.query;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Looper;
import android.os.UserHandle;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs once as the already authorized shell user. Queries only; no package or setting writes. */
public final class PackageQuery {
    private static String text(Object value, int limit) {
        String s = value == null ? "" : value.toString().replaceAll("[\\p{Cntrl}]", " ");
        return s.substring(0, Math.min(s.length(), limit));
    }
    @SuppressWarnings("deprecation")
    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new IllegalArgumentException();
            int user = Integer.parseInt(args[0]);
            if (user < 0) throw new IllegalArgumentException();
            if (Looper.myLooper() == null) Looper.prepareMainLooper();
            Class<?> threadClass = Class.forName("android.app.ActivityThread");
            Object thread = threadClass.getMethod("systemMain").invoke(null);
            Context context = (Context) threadClass.getMethod("getSystemContext").invoke(thread);
            if (Build.VERSION.SDK_INT >= 17) {
                UserHandle handle = UserHandle.class.getConstructor(int.class).newInstance(user);
                context = (Context) Context.class.getMethod("createContextAsUser", UserHandle.class, int.class).invoke(context, handle, 0);
                int actual = (Integer) Context.class.getMethod("getUserId").invoke(context);
                if (actual != user) throw new IllegalStateException();
            } else if (user != 0) throw new IllegalStateException();
            PackageManager pm = context.getPackageManager();
            JSONArray rows = new JSONArray();
            int iconBudget = 512 * 1024;
            for (PackageInfo p : pm.getInstalledPackages(0)) {
                if (rows.length() >= 2000) throw new IllegalStateException();
                ApplicationInfo a = p.applicationInfo;
                if (a == null) continue;
                JSONObject row = new JSONObject();
                row.put("packageName", p.packageName);
                String label = p.packageName;
                try { label = text(a.loadLabel(pm), 160); } catch (RuntimeException ignored) { }
                row.put("label", label.isEmpty() ? p.packageName : label);
                row.put("versionName", text(p.versionName, 120));
                row.put("versionCode", Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : (long) p.versionCode);
                row.put("system", (a.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
                row.put("enabled", pm.getApplicationEnabledSetting(p.packageName));
                long size = a.sourceDir == null ? 0 : new File(a.sourceDir).length();
                if (Build.VERSION.SDK_INT >= 21 && a.splitSourceDirs != null) {
                    for (String path : a.splitSourceDirs) size += new File(path).length();
                }
                if (size > 0) row.put("bytes", size);
                if (iconBudget > 4096) try {
                    Drawable icon = a.loadIcon(pm);
                    Bitmap bitmap = Bitmap.createBitmap(36, 36, Bitmap.Config.ARGB_8888);
                    icon.setBounds(0, 0, 36, 36); icon.draw(new Canvas(bitmap));
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes); bitmap.recycle();
                    if (bytes.size() <= 4096) {
                        row.put("icon", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP));
                        iconBudget -= bytes.size();
                    }
                } catch (RuntimeException ignored) { }
                rows.put(row);
            }
            System.out.println("QT_APPS_V1:" + new JSONObject().put("schema", 1).put("user", user).put("apps", rows));
            System.exit(0);
        } catch (Throwable unavailable) {
            System.err.println("QT_METADATA_UNAVAILABLE");
            System.exit(2);
        }
    }
}
