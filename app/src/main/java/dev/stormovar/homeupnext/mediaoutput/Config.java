package dev.stormovar.homeupnext.mediaoutput;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;

/**
 * Settings shared between the module app and the hook inside SystemUI. The hook reads them through
 * {@link SettingsProvider} each time the media output panel opens. By default the output buttons
 * open the popup card; colours and opacity stay as One UI draws them.
 */
final class Config {

    /** One UI highlights the selected output device row with a light fill at this opacity (percent). */
    static final int STOCK_ROW_ALPHA = 10;

    boolean enabled = true;
    /** Corner radius of the floating panel in dp. 0 = One UI's own radius. */
    int radiusDp = 0;
    /** Opacity of the whole panel, percent. 100 = stock. */
    int panelAlpha = 100;
    /** Opacity of the highlight behind the selected device row, percent. */
    int rowAlpha = STOCK_ROW_ALPHA;
    /** Replace the accent colour of the panel's controls. */
    boolean accent = false;
    /** Accent hue in degrees. */
    int accentHue = 210;
    /**
     * The media player's output button and the "Media output" button open the media output tile inside the quick
     * panel's popup card (the Wi-Fi / Bluetooth card frame) instead of the full media output scene.
     */
    boolean card = true;
    /** In the card, draw only the device list (no player header, thumbnail or backdrop). */
    boolean listOnly = true;
    /** Round the bottom corners of the card's player. Off cuts it off square. */
    boolean playerRound = true;
    /** Radius of those corners in dp. The top ones always follow the card. */
    int playerRadiusDp = 22;
    boolean debug = false;

    /** The accent as a plain ARGB int, or white when the accent is off. */
    int accentArgb() {
        return accent ? Color.HSVToColor(new float[]{accentHue % 360, 0.45f, 1f}) : Color.WHITE;
    }

    static Config from(SharedPreferences p) {
        Config c = new Config();
        c.enabled = p.getBoolean("enabled", c.enabled);
        c.radiusDp = p.getInt("radiusDp", c.radiusDp);
        c.panelAlpha = p.getInt("panelAlpha", c.panelAlpha);
        c.rowAlpha = p.getInt("rowAlpha", c.rowAlpha);
        c.accent = p.getBoolean("accent", c.accent);
        c.accentHue = p.getInt("accentHue", c.accentHue);
        c.card = p.getBoolean("card", c.card);
        c.listOnly = p.getBoolean("listOnly", c.listOnly);
        c.playerRound = p.getBoolean("playerRound", c.playerRound);
        c.playerRadiusDp = p.getInt("playerRadiusDp", c.playerRadiusDp);
        c.debug = p.getBoolean("debug", c.debug);
        return c;
    }

    static Config from(Bundle b) {
        Config c = new Config();
        if (b == null) return c;
        c.enabled = b.getBoolean("enabled", c.enabled);
        c.radiusDp = b.getInt("radiusDp", c.radiusDp);
        c.panelAlpha = b.getInt("panelAlpha", c.panelAlpha);
        c.rowAlpha = b.getInt("rowAlpha", c.rowAlpha);
        c.accent = b.getBoolean("accent", c.accent);
        c.accentHue = b.getInt("accentHue", c.accentHue);
        c.card = b.getBoolean("card", c.card);
        c.listOnly = b.getBoolean("listOnly", c.listOnly);
        c.playerRound = b.getBoolean("playerRound", c.playerRound);
        c.playerRadiusDp = b.getInt("playerRadiusDp", c.playerRadiusDp);
        c.debug = b.getBoolean("debug", c.debug);
        return c;
    }

    Bundle toBundle() {
        Bundle b = new Bundle();
        b.putBoolean("enabled", enabled);
        b.putInt("radiusDp", radiusDp);
        b.putInt("panelAlpha", panelAlpha);
        b.putInt("rowAlpha", rowAlpha);
        b.putBoolean("accent", accent);
        b.putInt("accentHue", accentHue);
        b.putBoolean("card", card);
        b.putBoolean("listOnly", listOnly);
        b.putBoolean("playerRound", playerRound);
        b.putInt("playerRadiusDp", playerRadiusDp);
        b.putBoolean("debug", debug);
        return b;
    }
}
