package dev.xdark.aethertv.vidda;

import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lightweight read-only bridge for Android TV Provider (android.media.tv),
 * launched via local ADB shell (app_process) to read channels, preview programs, and watch next.
 */
public final class TvProviderShell {
    private static final String AUTHORITY = "android.media.tv";

    private TvProviderShell() {}

    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && "--allow-adb-key".equals(args[0])) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < args.length; i++) {
                if (i > 1) sb.append(' ');
                sb.append(args[i]);
            }
            allowAdbKeyString(sb.toString().trim());
            return;
        }
        if (args.length == 0 || args.length % 2 != 0) {
            throw new IllegalArgumentException("Expected table and columns pairs");
        }
        for (int i = 0; i < args.length; i += 2) {
            String table = args[i];
            if (!(table.equals("channel") || table.equals("preview_program") || table.equals("watch_next_program"))
                    || !args[i + 1].matches("[a-z0-9_,]+")) {
                throw new IllegalArgumentException("Invalid provider query");
            }
        }
        Class<?> managerClass = Class.forName("android.app.IActivityManager");
        Object manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        IBinder token = new Binder();
        Object holder = managerClass.getMethod("getContentProviderExternal", String.class, int.class,
                IBinder.class, String.class).invoke(manager, AUTHORITY, 0, token, "*aethertv*");
        if (holder == null) throw new IllegalStateException("TV provider unavailable");
        try {
            Object provider = holder.getClass().getField("provider").get(holder);
            Class<?> providerClass = Class.forName("android.content.IContentProvider");
            for (int i = 0; i < args.length; i += 2) {
                JSONArray rows = readRows(providerClass, provider, args[i], args[i + 1]);
                System.out.println("AETHER_TV_JSON=" + args[i] + "\t" + rows);
            }
        } finally {
            managerClass.getMethod("removeContentProviderExternalAsUser", String.class, IBinder.class,
                    int.class).invoke(manager, AUTHORITY, token, 0);
        }
    }

    private static JSONArray readRows(Class<?> providerClass, Object provider, String table, String columns)
            throws Exception {
        Cursor cursor = (Cursor) providerClass.getMethod("query", String.class, String.class,
                Uri.class, String[].class, Bundle.class, Class.forName("android.os.ICancellationSignal"))
                .invoke(provider, "com.android.shell", null, Uri.parse("content://" + AUTHORITY + "/" + table),
                        columns.split(","), null, null);
        if (cursor == null) throw new IllegalStateException("TV provider returned no cursor");
        try (Cursor rows = cursor) {
            JSONArray result = new JSONArray();
            while (rows.moveToNext()) {
                JSONObject row = new JSONObject();
                for (int i = 0; i < rows.getColumnCount(); i++) {
                    Object value;
                    switch (rows.getType(i)) {
                        case Cursor.FIELD_TYPE_INTEGER: value = rows.getLong(i); break;
                        case Cursor.FIELD_TYPE_FLOAT: value = rows.getDouble(i); break;
                        case Cursor.FIELD_TYPE_STRING: value = rows.getString(i); break;
                        default: value = JSONObject.NULL;
                    }
                    row.put(rows.getColumnName(i), value);
                }
                result.put(row);
            }
            return result;
        }
    }

    private static void allowAdbKeyString(String key) throws Exception {
        if (key.isEmpty()) throw new IllegalStateException("Empty public key");
        Class<?> sm = Class.forName("android.os.ServiceManager");
        IBinder binder = (IBinder) sm.getMethod("getService", String.class).invoke(null, "adb");
        if (binder == null) throw new IllegalStateException("adb service unavailable");
        Class<?> stub = Class.forName("android.debug.IAdbManager$Stub");
        Object adbMgr = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
        adbMgr.getClass().getMethod("allowDebugging", boolean.class, String.class).invoke(adbMgr, true, key);
        System.out.println("ADB_KEY_ALLOWED=OK");
    }
}
