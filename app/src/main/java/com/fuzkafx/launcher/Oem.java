package com.fuzkafx.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.util.Locale;

/**
 * What differs between the makers' Android skins (HyperOS, ColorOS, OxygenOS, realme UI, MagicOS,
 * EMUI/HarmonyOS, OriginOS/Funtouch, HiOS/XOS, MyUX, Pixel, One UI): where "default home app" and
 * "autostart / work in the background" live, and what the owner should know about the skin.
 * Every screen is opened by trying the known places in turn; a wrong guess only falls through.
 */
final class Oem {
    private Oem() {}

    static final int OTHER = 0, XIAOMI = 1, OPPO = 2, VIVO = 3, HUAWEI = 4, HONOR = 5, TRANSSION = 6, MOTOROLA = 7,
            SAMSUNG = 8, GOOGLE = 9;

    static int who() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return XIAOMI;
        if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) return OPPO;
        if (m.contains("vivo") || m.contains("iqoo")) return VIVO;
        if (m.contains("honor")) return HONOR;
        if (m.contains("huawei")) return HUAWEI;
        if (m.contains("tecno") || m.contains("infinix") || m.contains("itel") || m.contains("transsion")) return TRANSSION;
        if (m.contains("motorola") || m.contains("lenovo")) return MOTOROLA;
        if (m.contains("samsung")) return SAMSUNG;
        if (m.contains("google")) return GOOGLE;
        return OTHER;
    }

    /** The skin's name, for texts. */
    static String skin() {
        switch (who()) {
            case XIAOMI: return "HyperOS / MIUI";
            case OPPO: return "ColorOS / OxygenOS / realme UI";
            case VIVO: return "OriginOS / Funtouch OS";
            case HUAWEI: return "EMUI / HarmonyOS";
            case HONOR: return "MagicOS";
            case TRANSSION: return "HiOS / XOS";
            case MOTOROLA: return "MyUX / Hello UI";
            case SAMSUNG: return "One UI";
            case GOOGLE: return "Pixel UI";
            default: return "Android";
        }
    }

    /** What this skin does to a third-party launcher, in a sentence or two; null: nothing special. */
    static String note() {
        switch (who()) {
            case XIAOMI:
                return "Чтобы точки уведомлений и боковая панель не отключались, включите лаунчеру «Автозапуск» и "
                        + "снимите ограничения батареи. Для боковой панели нужно ещё разрешение «Отображать "
                        + "всплывающие окна в фоновом режиме». Жесты навигации система может отключить при "
                        + "стороннем лаунчере — тогда останутся кнопки.";
            case OPPO:
                return "Включите лаунчеру «Автозапуск» и «Работу в фоне» (Батарея → приложение), иначе система "
                        + "выгружает его службы: пропадают точки уведомлений и боковая панель.";
            case VIVO:
                return "Включите лаунчеру «Автозапуск» и высокое потребление в фоне. На части прошивок сменить "
                        + "лаунчер по умолчанию можно только в Настройки → Приложения → Приложения по умолчанию.";
            case HUAWEI:
            case HONOR:
                return "В «Запуске приложений» переведите лаунчер на ручное управление и включите все три "
                        + "переключателя. Лаунчер по умолчанию меняется в Настройки → Приложения → Приложения "
                        + "по умолчанию. Ленты Google на устройствах без сервисов Google нет.";
            case TRANSSION:
                return "Включите лаунчеру автозапуск в «Phone Master» → Управление автозапуском и снимите "
                        + "ограничения батареи.";
            case SAMSUNG:
                return "Чтобы службы лаунчера не усыплялись: Батарея → Ограничения в фоне → добавьте лаунчер в "
                        + "«Приложения, которые не переходят в спящий режим».";
            default:
                return null;
        }
    }

    private static boolean go(Context c, Intent i) {
        try {
            if (!(c instanceof android.app.Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(c.getPackageManager()) == null && i.getComponent() != null) return false;
            c.startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Intent cmp(String pkg, String cls) {
        return new Intent().setComponent(new ComponentName(pkg, cls));
    }

    /** The screen where the default home app is chosen. */
    static void openHomeSettings(Context c) {
        if (go(c, new Intent(Settings.ACTION_HOME_SETTINGS))) return;
        if (go(c, new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) return;
        openAppInfo(c);
    }

    static void openAppInfo(Context c) {
        go(c, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.getPackageName())));
    }

    /** The skin's "autostart / protected apps" screen, else battery settings for the launcher. */
    static void openBackground(Context c) {
        Intent[] tries;
        switch (who()) {
            case XIAOMI:
                tries = new Intent[]{
                        cmp("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                        new Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
                        new Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", c.getPackageName())};
                break;
            case OPPO:
                tries = new Intent[]{
                        cmp("com.oplus.battery", "com.oplus.startupapp.view.StartupAppListActivity"),
                        cmp("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                        cmp("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                        cmp("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
                        cmp("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity")};
                break;
            case VIVO:
                tries = new Intent[]{
                        cmp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                        cmp("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                        cmp("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")};
                break;
            case HUAWEI:
                tries = new Intent[]{
                        cmp("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                        cmp("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                        cmp("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")};
                break;
            case HONOR:
                tries = new Intent[]{
                        cmp("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                        cmp("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                        cmp("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")};
                break;
            case TRANSSION:
                tries = new Intent[]{
                        cmp("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
                        cmp("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity")};
                break;
            case SAMSUNG:
                tries = new Intent[]{
                        cmp("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                        cmp("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")};
                break;
            default:
                tries = new Intent[0];
        }
        for (Intent i : tries) if (go(c, i)) return;
        if (go(c, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return;
        openAppInfo(c);
    }
}
