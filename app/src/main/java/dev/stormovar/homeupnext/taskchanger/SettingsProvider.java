package dev.stormovar.homeupnext.taskchanger;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Hands the settings to One UI Home, and takes back one line of status (what the hook found) for
 * the settings screen. Settings are read-only from outside; the status is plain, size-capped text.
 */
public class SettingsProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        if (c == null) return null;
        if ("get".equals(method)) {
            return Config.from(c.getSharedPreferences(Config.FILE, Context.MODE_PRIVATE)).toBundle();
        }
        if ("status".equals(method) && arg != null && arg.length() < 2000) {
            String chain = extras != null ? extras.getString("container", "") : "";
            if (chain.length() > 2000) chain = chain.substring(0, 2000);
            c.getSharedPreferences(Config.STATUS_FILE, Context.MODE_PRIVATE).edit()
                    .putString("status", arg).putString("chain", chain)
                    .putLong("at", System.currentTimeMillis()).apply();
            Bundle ok = new Bundle();
            ok.putBoolean("ok", true);
            return ok;
        }
        return null;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
