package dev.stormovar.homeupnext.mediaoutput;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Hands the settings to the hook inside SystemUI. The hook calls
 * {@code getContentResolver().call(URI, "get", null, null)} each time the media output panel
 * opens, so changes in the app apply the next time it opens. Read-only: nothing outside this app
 * can change the settings.
 */
public class SettingsProvider extends ContentProvider {

    static final String AUTHORITY = "dev.stormovar.homeupnext.mediaoutput";
    static final Uri URI = Uri.parse("content://" + AUTHORITY);
    static final String PREFS = "mediaoutput";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        if (c == null || !"get".equals(method)) return null;
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Config config = Config.from(p);
        // No switch value yet and HomeUp Next's master switch is off: stay off.
        if (!p.contains("enabled") && !c.getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("master", true)) {
            config.enabled = false;
        }
        return config.toBundle();
    }

    @Override
    public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
