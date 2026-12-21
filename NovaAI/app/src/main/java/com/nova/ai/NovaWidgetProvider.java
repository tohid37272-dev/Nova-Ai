package com.nova.ai;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

/** v3.2: home-screen widget — orb + "Ask NOVA" + mic button. */
public class NovaWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context ctx, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget_nova);
            views.setOnClickPendingIntent(R.id.widgetOrb, actionIntent(ctx, "chat", 7201));
            views.setOnClickPendingIntent(R.id.widgetAsk, actionIntent(ctx, "chat", 7202));
            views.setOnClickPendingIntent(R.id.widgetMic, actionIntent(ctx, "voice", 7203));
            manager.updateAppWidget(id, views);
        }
    }

    private PendingIntent actionIntent(Context ctx, String action, int code) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setAction("com.nova.ai.action." + action.toUpperCase());
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("nova_action", action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(ctx, code, i, flags);
    }
}
