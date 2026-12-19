package com.joelau.notifyisland.charging;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.BatteryManager;
import android.provider.Settings;
import android.text.TextUtils;
import com.vos.iosbar.R;
import java.text.NumberFormat;
import org.json.JSONException;
import org.json.JSONObject;

/** Battery level / fast-charge detection shared by the compact pill and the expanded card. */
final class ChargingDetails {
    static final String LIMIT_KEY = "smart_charge_upper_value";
    static final String PREDICTION_KEY = "vivo_battery_predict_value_charging";
    final int limit;
    final String percent;
    final String remaining;
    final String target;

    static int icon(boolean fast) {
        return fast ? R.drawable.vivo_super_flash_charge : R.drawable.vivo_green_charge;
    }

    ChargingDetails(Context context, Context strings, int level) {
        BatteryManager batteryManager;
        JSONObject readPrediction = readPrediction(context);
        int limit0 = Settings.Secure.getInt(context.getContentResolver(), LIMIT_KEY, 100);
        limit0 = readPrediction != null ? readPrediction.optInt("chargingLimitValue", limit0) : limit0;
        limit0 = (limit0 < 80 || limit0 > 100 || level > limit0) ? 100 : limit0;
        this.limit = limit0;

        long full = readPrediction == null ? -1L : readPrediction.optLong("predictTimeLevel2", -1L);
        if (full <= 0 && readPrediction != null) full = readPrediction.optLong("predictTimeLevel1", -1L);
        if (full <= 0 && limit0 == 100 && (batteryManager = (BatteryManager) context.getSystemService(BatteryManager.class)) != null) {
            full = batteryManager.computeChargeTimeRemaining();
        }
        this.percent = level >= 0 ? percentText(level) : "—";
        this.target = percentText(limit0);
        long minutes = full > 0 ? ((full - 1) / 60000) + 1 : 0L;
        if (minutes >= 60) {
            this.remaining = strings.getString(R.string.charge_card_hours, minutes / 60, minutes % 60);
        } else if (minutes > 0) {
            this.remaining = strings.getString(R.string.charge_card_minutes, minutes);
        } else {
            this.remaining = "";
        }
    }

    static boolean isCharging(Intent intent) {
        if (intent == null) return false;
        int plugged = intent.getIntExtra("plugged", 0);
        int status = intent.getIntExtra("status", 1);
        return plugged != 0 && status == 2;
    }

    static int batteryLevel(Intent intent) {
        if (intent == null) return -1;
        int level = intent.getIntExtra("level", -1);
        int scale = intent.getIntExtra("scale", 0);
        if (level < 0 || scale <= 0) return -1;
        return Math.min(100, Math.round((level * 100.0f) / scale));
    }

    static String percentText(int level) {
        return NumberFormat.getPercentInstance().format(level / 100.0d);
    }

    static boolean isFastCharge(Resources resources, CharSequence text) {
        if (TextUtils.isEmpty(text)) return false;
        String[] keys = {
            "vivo_island_above_18W_flash_charge_des",
            "vivo_island_above_18W_flash_charge_des_overseas",
            "vivo_island_above_18W_super_flash_charge_des",
            "vivo_island_above_18W_super_flash_charge_des_overseas",
            "vivo_island_above_40w_wireless_charge_des",
            "vivo_island_max_200w_flash_charge_des",
            "vivo_island_max_200w_super_flash_charge_des"
        };
        for (String key : keys) {
            int identifier = resources.getIdentifier(key, "string", "com.vivo.systemuiplugin");
            if (identifier != 0 && TextUtils.equals(text, resources.getText(identifier))) return true;
        }
        return false;
    }

    static PendingIntent openBatteryPage(Context context) {
        return PendingIntent.getActivity(context, 0,
                new Intent("android.intent.action.MAIN")
                        .setClassName("com.iqoo.powersaving", "com.iqoo.powersaving.PowerSavingManagerActivity")
                        .addFlags(268435456),
                67108864);
    }

    private static JSONObject readPrediction(Context context) {
        String value = Settings.Secure.getString(context.getContentResolver(), PREDICTION_KEY);
        if (TextUtils.isEmpty(value)) return null;
        try {
            JSONObject json = new JSONObject(value);
            return json.optBoolean("charging", false) ? json : null;
        } catch (JSONException unused) {
            return null;
        }
    }
}
