package com.fuzkafx.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

/** One thing placed on the home screen: an app, a folder of apps or a widget. */
final class Item {
    static final int APP = 0, FOLDER = 1, WIDGET = 2, BUILTIN = 3;   // BUILTIN: comp is the kind, color 1 = no plate
    static final int DOCK = -1;

    long id;
    int type;
    int page;
    int x, y, w = 1, h = 1;
    String comp = "";                                   // APP: flattened ComponentName
    String title = "Папка";                             // FOLDER
    int color;                                          // FOLDER: 0 glass, else a tint colour
    int shape = -1;                                     // FOLDER: own tile shape, -1 the shape setting
    final ArrayList<String> kids = new ArrayList<>();   // FOLDER: component names
    int widgetId;                                       // WIDGET
    JSONObject opts = new JSONObject();                 // BUILTIN, WIDGET: the widget's own settings

    Item(int type) {
        this.type = type;
    }

    /** A system widget or one of the launcher's own: spans cells, never joins folders or the dock. */
    boolean isWidget() {
        return type == WIDGET || type == BUILTIN;
    }

    boolean overlaps(int px, int py, int pw, int ph) {
        return x < px + pw && px < x + w && y < py + ph && py < y + h;
    }

    JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id).put("t", type).put("p", page).put("x", x).put("y", y).put("w", w).put("h", h);
        if (type == APP || type == BUILTIN) o.put("c", comp);
        if (type == BUILTIN && color != 0) o.put("col", color);
        if ((type == BUILTIN || type == WIDGET) && opts.length() > 0) o.put("o", opts);
        if (type == FOLDER) {
            o.put("n", title);
            if (color != 0) o.put("col", color);
            if (shape >= 0) o.put("sh", shape);
            o.put("k", new JSONArray(kids));
        }
        if (type == WIDGET) {
            o.put("wid", widgetId);
            if (comp != null && !comp.isEmpty()) o.put("c", comp);   // the provider, to rebind after a restore
        }
        return o;
    }

    static Item fromJson(JSONObject o) throws JSONException {
        Item it = new Item(o.getInt("t"));
        it.id = o.optLong("id");
        it.page = o.getInt("p");
        it.x = o.getInt("x");
        it.y = o.getInt("y");
        it.w = o.optInt("w", 1);
        it.h = o.optInt("h", 1);
        it.comp = o.optString("c", "");
        it.title = o.optString("n", "Папка");
        it.color = o.optInt("col", 0);
        it.shape = o.optInt("sh", -1);
        JSONArray k = o.optJSONArray("k");
        if (k != null) for (int i = 0; i < k.length(); i++) it.kids.add(k.getString(i));
        it.widgetId = o.optInt("wid");
        JSONObject op = o.optJSONObject("o");
        if (op != null) it.opts = op;
        return it;
    }
}
