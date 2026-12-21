package org.telegram.nanocloud;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.MediaStore;

/**
 * Kill-proof OS JobScheduler entry point that survives app swipes and device reboots.
 * Uses MediaStore TriggerContentUri (API 24+) so new photos/videos/audio wake NanoCloud
 * even when the UI process is dead, plus a 15-minute periodic safety-net job.
 */
public class NanoCloudBackupJobService extends JobService {

    private static final int JOB_ID_CONTENT = 9411;
    private static final int JOB_ID_PERIODIC = 9412;
    private static final long PERIODIC_INTERVAL_MS = 15L * 60L * 1000L;

    public static void scheduleAll(Context context, boolean wifiOnly) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) {
            return;
        }
        ComponentName component = new ComponentName(context, NanoCloudBackupJobService.class);
        int netType = wifiOnly ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY;

        // Content-URI trigger job cannot combine with setPersisted(true); it re-registers after firing.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                JobInfo contentJob = new JobInfo.Builder(JOB_ID_CONTENT, component)
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(
                                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .addTriggerContentUri(new JobInfo.TriggerContentUri(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                        .setTriggerContentUpdateDelay(2_500L)
                        .setTriggerContentMaxDelay(12_000L)
                        .setRequiredNetworkType(netType)
                        .build();
                scheduler.schedule(contentJob);
            } catch (Exception ignored) {
            }
        }

        // Periodic safety-net job survives reboot and catches any missed MediaStore changes.
        try {
            JobInfo periodicJob = new JobInfo.Builder(JOB_ID_PERIODIC, component)
                    .setPeriodic(PERIODIC_INTERVAL_MS)
                    .setPersisted(true)
                    .setRequiredNetworkType(netType)
                    .build();
            scheduler.schedule(periodicJob);
        } catch (Exception ignored) {
        }
    }

    public static void cancelAll(Context context) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) {
            return;
        }
        try {
            scheduler.cancel(JOB_ID_CONTENT);
            scheduler.cancel(JOB_ID_PERIODIC);
        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Context appCtx = getApplicationContext();
        SharedPreferences prefs = appCtx.getSharedPreferences(NanoCloudBackupService.PREFS_NAME, Context.MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(NanoCloudBackupService.PREF_AUTO_BACKUP_ENABLED, false);
        boolean wifiOnly = prefs.getBoolean(NanoCloudBackupService.PREF_WIFI_ONLY, false);
        if (!enabled) {
            cancelAll(appCtx);
            return false;
        }
        // Re-arm TriggerContentUri immediately so subsequent captures always wake us.
        if (params != null && params.getJobId() == JOB_ID_CONTENT) {
            scheduleAll(appCtx, wifiOnly);
        }
        NanoCloudBackupService.triggerJobWakeup(appCtx);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
