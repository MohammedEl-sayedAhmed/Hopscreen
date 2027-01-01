package io.github.mohammedelsayedahmed.hopscreen.carscreen;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.RemoteViews;

import io.github.mohammedelsayedahmed.hopscreen.test.R;

/**
 * A made-up weather widget for the section "widget" of the car screen checks (#262). Its place is 2:1, and its ground
 * is light by day and by night, so a picture shows the dark layer of the night.
 *
 * It is Java and uses nothing of the app: Android runs a widget in a process of the check program alone, and that
 * process has no Kotlin library. The checks talk to it with broadcasts. Its state is in a file, because Android can end
 * the process between two of them.
 */
public class MadeUpWeatherWidget extends AppWidgetProvider {
    /** Draws every widget of this class again, in the look that {@link #LOOK} names. */
    public static final String DRAW = "io.github.mohammedelsayedahmed.hopscreen.carscreen.DRAW";

    /** A click that reached the widget. No tap in the car may cause one. */
    public static final String TAPPED = "io.github.mohammedelsayedahmed.hopscreen.carscreen.TAPPED";

    public static final String LOOK = "look";
    public static final String SUN = "sun";

    /** Another town on another ground: a new drawing that a picture can tell from the first one. */
    public static final String RAIN = "rain";

    /** A drawing that Android cannot build, so a home screen would show Android's error text. */
    public static final String BROKEN = "broken";

    /** What the widget shows. No log and no file of the app may have these. */
    public static final String TOWN = "Sampletown";
    public static final String OTHER_TOWN = "Otherville";

    public static final int LIGHT = 0xFFF2F5FA;
    public static final int LIGHT_RAIN = 0xFFC4D2E6;
    public static final int DARK = 0xFF16202C;
    public static final int DARK_RAIN = 0xFF2E3C4E;

    /** The ground after a click. */
    public static final int CLICKED = 0xFFD00000;

    /** The small bar at the top, from the colours of day and of night in the resources. */
    public static final int MARK_DAY = 0xFF00A040;
    public static final int MARK_NIGHT = 0xFF2060FF;

    private static final String CLICKED_KEY = "clicked";

    /** True for the widget with the dark ground. */
    protected boolean dark() {
        return false;
    }

    public static int ground(boolean dark, String look) {
        if (RAIN.equals(look)) return dark ? DARK_RAIN : LIGHT_RAIN;
        return dark ? DARK : LIGHT;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (DRAW.equals(action)) {
            String look = intent.getStringExtra(LOOK);
            state(context).edit().putString(LOOK, look == null ? SUN : look).putBoolean(CLICKED_KEY, false).commit();
            drawAll(context);
        } else if (TAPPED.equals(action)) {
            state(context).edit().putBoolean(CLICKED_KEY, true).commit();
            drawAll(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) draw(context, manager, id);
    }

    /** The host told a new size. */
    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        draw(context, manager, id);
    }

    private SharedPreferences state(Context context) {
        return context.getSharedPreferences("made_up_" + getClass().getSimpleName(), Context.MODE_PRIVATE);
    }

    private void drawAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        onUpdate(context, manager, manager.getAppWidgetIds(new ComponentName(context, getClass())));
    }

    private void draw(Context context, AppWidgetManager manager, int id) {
        SharedPreferences state = state(context);
        String look = state.getString(LOOK, SUN);
        if (BROKEN.equals(look)) {
            manager.updateAppWidget(id, new RemoteViews(context.getPackageName(), R.layout.made_up_broken));
            return;
        }
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.made_up_weather);
        int ink = dark() ? 0xFFFFFFFF : 0xFF101820;
        views.setInt(R.id.made_up_ground, "setBackgroundColor", state.getBoolean(CLICKED_KEY, false) ? CLICKED : ground(dark(), look));
        views.setTextColor(R.id.made_up_degrees, ink);
        views.setTextColor(R.id.made_up_town, ink);
        views.setTextColor(R.id.made_up_size, ink);
        views.setTextViewText(R.id.made_up_degrees, RAIN.equals(look) ? "14°" : "21°");
        views.setTextViewText(R.id.made_up_town, RAIN.equals(look) ? OTHER_TOWN : TOWN);
        // The size that the host told, so that a person sees it in the picture.
        Bundle options = manager.getAppWidgetOptions(id);
        views.setTextViewText(
                R.id.made_up_size,
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) + " x " + options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) + " dp");
        Intent click = new Intent(context, getClass()).setAction(TAPPED);
        views.setOnClickPendingIntent(
                R.id.made_up_ground, PendingIntent.getBroadcast(context, 0, click, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        manager.updateAppWidget(id, views);
    }
}
