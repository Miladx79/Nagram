package tw.nekomimi.nekogram.helpers;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Process;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.List;

/**
 * Fully stops the app, like Android's "Force stop" button: finishes every activity,
 * stops every service of the package (push / keep-alive / music / call services included,
 * so sticky services are not restarted by the system), kills the app's other processes
 * (":nagram", ":widgets") and finally the main process. Nothing is relaunched.
 * <p>
 * Note: unlike the system "Force stop", an app cannot put itself into the "stopped" state,
 * so a later push message (FCM / UnifiedPush) may still start it again.
 */
public final class AppForceStopHelper {

    private AppForceStopHelper() {
    }

    public static void forceStop(Activity activity) {
        final Context context = ApplicationLoader.applicationContext != null
                ? ApplicationLoader.applicationContext
                : activity.getApplicationContext();

        stopAllServices(context);

        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancelAll();
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }

        if (activity != null) {
            try {
                activity.finishAndRemoveTask();
            } catch (Throwable e) {
                try {
                    activity.finishAffinity();
                } catch (Throwable ignore) {
                }
            }
        }

        killOtherProcesses(context);

        Process.killProcess(Process.myPid());
        System.exit(0);
    }

    private static void stopAllServices(Context context) {
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SERVICES);
            if (info.services == null) {
                return;
            }
            for (ServiceInfo service : info.services) {
                try {
                    Intent intent = new Intent();
                    intent.setComponent(new ComponentName(context.getPackageName(), service.name));
                    context.stopService(intent);
                } catch (Throwable ignore) {
                    // not running / not stoppable from here
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static void killOtherProcesses(Context context) {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return;
            }
            List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
            if (processes == null) {
                return;
            }
            final int myPid = Process.myPid();
            final int myUid = Process.myUid();
            for (ActivityManager.RunningAppProcessInfo process : processes) {
                if (process.pid != myPid && process.uid == myUid) {
                    Process.killProcess(process.pid);
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }
}
