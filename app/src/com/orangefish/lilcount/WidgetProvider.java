package com.orangefish.lilcount;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

import org.json.JSONObject;

public class WidgetProvider extends AppWidgetProvider {

    public static void refresh(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        ComponentName cn = new ComponentName(ctx, WidgetProvider.class);
        int[] ids = mgr.getAppWidgetIds(cn);
        for (int id : ids) mgr.updateAppWidget(id, build(ctx));
    }

    private static RemoteViews build(Context ctx) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        String today = "¥0.00", month = "¥0.00";
        try {
            SharedPreferences sp = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE);
            String raw = sp.getString("data", null);
            if (raw != null) {
                JSONObject o = new JSONObject(raw);
                today = o.optString("today", today);
                month = o.optString("month", month);
            }
        } catch (Exception ignored) {}
        rv.setTextViewText(R.id.w_today, today);
        rv.setTextViewText(R.id.w_month, "本月 " + month);

        Intent i = new Intent(ctx, MainActivity.class);
        i.putExtra("open", "ledger");
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        rv.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(ctx, 0, i, flags));
        return rv;
    }

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) mgr.updateAppWidget(id, build(ctx));
    }
}
