package org.schabi.newpipe;

import android.app.Activity;
import android.app.Application;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.car.app.connection.CarConnection;
import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.multidex.MultiDexApplication;
import androidx.preference.PreferenceManager;

import com.jakewharton.processphoenix.ProcessPhoenix;


import org.acra.ACRA;
import org.acra.config.CoreConfigurationBuilder;
import org.schabi.newpipe.error.ChallengeCookies;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.ktx.ExceptionUtils;
import org.schabi.newpipe.plugin.PluginManager;
import org.schabi.newpipe.security.CrashReporter;
import org.schabi.newpipe.settings.NewPipeSettings;
import org.schabi.newpipe.settings.ScheduledBackupWorker;
import org.schabi.newpipe.sync.DebugSync;
import org.schabi.newpipe.util.*;
import org.schabi.newpipe.util.dearrow.DeArrowImages;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.reactivex.rxjava3.exceptions.CompositeException;
import io.reactivex.rxjava3.exceptions.MissingBackpressureException;
import io.reactivex.rxjava3.exceptions.OnErrorNotImplementedException;
import io.reactivex.rxjava3.exceptions.UndeliverableException;
import io.reactivex.rxjava3.functions.Consumer;
import io.reactivex.rxjava3.plugins.RxJavaPlugins;
import io.reactivex.rxjava3.schedulers.Schedulers;

import static org.schabi.newpipe.MainActivity.DEBUG;

/*
 * Copyright (C) Hans-Christoph Steiner 2016 <hans@eds.org>
 * App.java is part of NewPipe.
 *
 * NewPipe is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * NewPipe is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with NewPipe.  If not, see <http://www.gnu.org/licenses/>.
 */

public class App extends MultiDexApplication {
    public static final String PACKAGE_NAME = BuildConfig.APPLICATION_ID;
    private static final String TAG = App.class.toString();
    private static App app;

    // Written on the deferred-init thread, read in onTerminate().
    private volatile CarConnectionStateReceiver carConnectionReceiver;

    @NonNull
    public static App getApp() {
        return app;
    }

    @Override
    protected void attachBaseContext(final Context base) {
        super.attachBaseContext(base);
        initACRA();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        app = this;

        if (ACRA.isACRASenderServiceProcess()) {
            Log.i(TAG, "This is the ACRA sender process! "
                    + "Aborting initialization of App[onCreate]");
            return;
        }

        CrashReporter.INSTANCE.install(this);
        EdgeToEdgeWorkaround.apply();

        if (ProcessPhoenix.isPhoenixProcess(this)) {
            Log.i(TAG, "This is a phoenix process! "
                    + "Aborting initialization of App[onCreate]");
            return;
        }

        QPlayNetworkMonitor.start(this);
        QPlayNetworkRecovery.start(this);

        // Initialize settings first because others inits can use its values
        NewPipeSettings.initSettings(this);
        // Set this before any activity is created so AppCompat can apply the selected night mode
        // while attaching the activity's base context.
        ThemeHelper.setDayNightMode(this);

        NewPipe.init(getDownloader(),
            Localization.getPreferredLocalization(this),
            Localization.getPreferredContentCountry(this));

        Localization.initPrettyTime(Localization.resolvePrettyTime(getApplicationContext()));

        StateSaver.init(this);

        // Built-in services get their settings synchronously (cheap preference reads;
        // loading timeout / filters must be right for the first extraction). Plugin
        // services are registered by the deferred init below, which re-runs this so
        // they get the same settings.
        ServiceHelper.initServices(this);

        // Initialize image loader
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        reconcileYoutubePlayerClient(this);
        PicassoHelper.init(this);
        // Lets the system reclaim DeArrow's decoded images under pressure; without it they are
        // process-lifetime and the only way to get the memory back is to kill the app.
        DeArrowImages.registerTrimCallback(this);
        PicassoHelper.setShouldLoadImages(
                prefs.getBoolean(getString(R.string.download_thumbnail_key), true));
        PicassoHelper.setIndicatorsEnabled(DEBUG
                && prefs.getBoolean(getString(R.string.show_image_indicators_key), false));

        configureRxJavaErrorHandler();

        deferNonEssentialInit();
    }

    /**
     * Everything that used to block the first frame but is not needed to draw it:
     * notification channels (system IPC), CarConnection, plugin dex loading,
     * WorkManager scheduling (database), legacy cleanup and the Android Auto
     * component toggle (PackageManager IPC). Posted to the main looper so it runs
     * after onCreate returns, then executed on a single background thread; each step
     * is isolated so one failure cannot skip the rest.
     *
     * <p>Kept synchronous above: settings, theme, NewPipe.init/downloader, built-in
     * service settings, the YouTube client reconciliation, Picasso (its instance is
     * dereferenced without null checks by ~48 call sites, including first-list binds,
     * so deferring it would trade startup time for NPEs) and the RxJava error handler.
     *
     * <p>Visible trade-off: plugin services appear in {@code ServiceList} a moment
     * after launch instead of before the first frame (the list is copy-on-write, so
     * concurrent readers are safe), and a notification posted in that window would
     * create its channel on demand / be dropped by the system until channels exist.
     * CarConnection's initial-state check runs whenever the deferred init lands, so
     * a car connected before then is still detected.</p>
     */
    private void deferNonEssentialInit() {
        new Handler(Looper.getMainLooper()).post(() -> {
            final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
                final Thread thread = new Thread(runnable, "QPlay-DeferredInit");
                thread.setDaemon(true);
                return thread;
            });
            executor.execute(() -> {
                runDeferredStep("notification channels", this::initNotificationChannels);
                runDeferredStep("car connection", this::initCarConnection);
                runDeferredStep("plugins", () -> {
                    PluginManager.loadInstalledPlugins(this);
                    // Apply the same settings to the just-registered plugin services.
                    ServiceHelper.initServices(this);
                });
                runDeferredStep("scheduled backup", () -> ScheduledBackupWorker.schedule(this));
                // not gated on DEBUG: only the settings entry is debug-only
                runDeferredStep("debug sync", () -> DebugSync.schedule(this, false));
                // Remove credentials saved by the retired, non-functional VPN prototype.
                runDeferredStep("legacy VPN cleanup", this::clearLegacyVpnData);
                runDeferredStep("Android Auto component",
                        () -> DeviceUtils.updateAndroidAutoComponentState(this));
            });
            executor.shutdown();
        });
    }

    private void runDeferredStep(final String name, final Runnable step) {
        try {
            step.run();
        } catch (final Throwable throwable) {
            // Deferred init must never crash startup; log and continue with the rest.
            Log.e(TAG, "Deferred init step failed: " + name, throwable);
        }
    }

    private void initCarConnection() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            registerCarConnectionReceiver();
            final CarConnection carConnection = new CarConnection(this);
            carConnection.getType().observeForever(new androidx.lifecycle.Observer<Integer>() {
                @Override
                public void onChanged(final Integer connectionState) {
                    final boolean isConnected = connectionState != null
                            && connectionState != CarConnection.CONNECTION_TYPE_NOT_CONNECTED;
                    Log.d(TAG, "Initial check: Is car connected? " + isConnected);
                    CarConnectionStateReceiver.setCarConnectionState(isConnected);
                    carConnection.getType().removeObserver(this);
                }
            });
        }
    }

    /**
     * Respect the user's YouTube player-client choice; default to VISIONOS.
     *
     * <p>VISIONOS is the browser-free default (anonymous, no PoToken/cookies). TVHTML5
     * (tv_samsung) is a fully supported primary in the extractor. MWEB in this app is
     * token-less (no PoToken resolver is installed), so it can hit sign-in-to-confirm /
     * SABR-only responses on some videos; that is now covered by the extractor's
     * ANDROID/TVHTML5/Reel fallback chain instead of silently reverting the user's
     * setting to VISIONOS on every start. Only a missing/invalid value is corrected
     * (to the VISIONOS default) and persisted.</p>
     */
    public static void reconcileYoutubePlayerClient(@NonNull final Context context) {
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final String playerClientKey = context.getString(R.string.youtube_player_client_key);
        final String selectedClient = prefs.getString(playerClientKey, null);
        final String client;
        if ("visionos".equals(selectedClient)
                || "tv_samsung".equals(selectedClient)
                || "mweb".equals(selectedClient)) {
            client = selectedClient;
        } else {
            client = "visionos";
            if (selectedClient != null) {
                Log.w(TAG, "Invalid YouTube player client '" + selectedClient
                        + "', resetting to visionos");
            }
            prefs.edit().putString(playerClientKey, client).apply();
        }
        if ("mweb".equals(client)) {
            Log.w(TAG, "YouTube player client is mweb without PoToken attestation;"
                    + " sign-in-to-confirm failures will use the extractor fallback chain");
        }
        Log.i(TAG, "YouTube player client: " + client);
        NewPipe.setYoutubePlayerClient(client);
    }

    /**
     * One-time compatibility cleanup for the retired VPN prototype. Older builds
     * stored an encrypted WireGuard profile in private preferences and its AES
     * key in Android Keystore. Neither is used by QPlay now, so discard both.
     */
    private void clearLegacyVpnData() {
        getSharedPreferences("qplay_vpn", MODE_PRIVATE)
                .edit()
                .clear()
                .apply();
        try {
            final java.security.KeyStore keyStore =
                    java.security.KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias("qplay_vpn_profile_key")) {
                keyStore.deleteEntry("qplay_vpn_profile_key");
            }
        } catch (final Exception exception) {
            Log.w(TAG, "Could not remove legacy VPN encryption key", exception);
        }
    }

    @Override
    public void onTerminate() {
        super.onTerminate();
        PicassoHelper.terminate();
        if (carConnectionReceiver != null) {
            unregisterReceiver(carConnectionReceiver);
        }
    }

    private void registerCarConnectionReceiver() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            carConnectionReceiver = new CarConnectionStateReceiver();
            IntentFilter filter = new IntentFilter(
                    "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
            );
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Android 13+ requires explicit export flag
                registerReceiver(carConnectionReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(carConnectionReceiver, filter);
            }
            Log.d("CarConnectionReceiver", "Receiver registered dynamically");
        }
    }


    protected Downloader getDownloader() {
        final DownloaderImpl downloader = DownloaderImpl.init(null);
        setCookiesToDownloader(downloader);
        return downloader;
    }

    protected void setCookiesToDownloader(final DownloaderImpl downloader) {
        ChallengeCookies.init(getApplicationContext());
        downloader.updateYoutubeRestrictedModeCookies(getApplicationContext());
    }

    private void configureRxJavaErrorHandler() {
        // https://github.com/ReactiveX/RxJava/wiki/What's-different-in-2.0#error-handling
        RxJavaPlugins.setErrorHandler(new Consumer<Throwable>() {
            @Override
            public void accept(@NonNull final Throwable throwable) {
                Log.e(TAG, "RxJavaPlugins.ErrorHandler called with -> : "
                        + "throwable = [" + throwable.getClass().getName() + "]");

                final Throwable actualThrowable;
                if (throwable instanceof UndeliverableException) {
                    // As UndeliverableException is a wrapper,
                    // get the cause of it to get the "real" exception
                    actualThrowable = throwable.getCause();
                } else {
                    actualThrowable = throwable;
                }

                if (actualThrowable == null) {
                    Log.w(TAG, "RxJava delivered an undeliverable exception without a cause");
                    return;
                }

                final List<Throwable> errors;
                if (actualThrowable instanceof CompositeException) {
                    errors = ((CompositeException) actualThrowable).getExceptions();
                } else {
                    errors = Collections.singletonList(actualThrowable);
                }

                boolean onlyExpectedNetworkOrCancellationErrors = !errors.isEmpty();
                for (final Throwable error : errors) {
                    if (error == null) {
                        onlyExpectedNetworkOrCancellationErrors = false;
                        continue;
                    }
                    if (isThrowableIgnored(error)) {
                        if (DEBUG && ExceptionUtils.hasAssignableCause(error,
                                IOException.class, SocketException.class,
                                InterruptedException.class, InterruptedIOException.class)) {
                            Log.w(TAG, "Ignoring an undeliverable network or cancellation error", error);
                        }
                        continue;
                    }
                    onlyExpectedNetworkOrCancellationErrors = false;
                    if (isThrowableCritical(error)) {
                        reportException(error);
                        return;
                    }
                }

                // A CompositeException can contain several disposed network calls and a real
                // programming error. Ignore it only when every cause is a known transient or
                // cancellation condition, never just because the first cause happened to be one.
                if (onlyExpectedNetworkOrCancellationErrors) {
                    return;
                }

                // Out-of-lifecycle exceptions should only be reported if a debug user wishes so,
                // When exception is not reported, log it
                if (isDisposedRxExceptionsReported()) {
                    reportException(actualThrowable);
                } else {
                    Log.e(TAG, "Undeliverable RxJava error was received outside an active subscriber",
                            actualThrowable);
                }
            }

            private boolean isThrowableIgnored(@NonNull final Throwable throwable) {
                // Don't crash the application over a simple network problem
                return ExceptionUtils.hasAssignableCause(throwable,
                        // network api cancellation
                        IOException.class, SocketException.class,
                        // blocking code disposed
                        InterruptedException.class, InterruptedIOException.class);
            }

            private boolean isThrowableCritical(@NonNull final Throwable throwable) {
                // Though these exceptions cannot be ignored
                return ExceptionUtils.hasAssignableCause(throwable,
                        NullPointerException.class, IllegalArgumentException.class, // bug in app
                        OnErrorNotImplementedException.class, MissingBackpressureException.class,
                        IllegalStateException.class); // bug in operator
            }

            private void reportException(@NonNull final Throwable throwable) {
                // Throw uncaught exception that will trigger the report system
                Thread.currentThread().getUncaughtExceptionHandler()
                        .uncaughtException(Thread.currentThread(), throwable);
            }
        });
    }

    /**
     * Called in {@link #attachBaseContext(Context)} after calling the {@code super} method.
     * Should be overridden if MultiDex is enabled, since it has to be initialized before ACRA.
     */
    protected void initACRA() {
        if (ACRA.isACRASenderServiceProcess()) {
            return;
        }

        final CoreConfigurationBuilder acraConfig = new CoreConfigurationBuilder()
                .withBuildConfigClass(BuildConfig.class);

        if (isJobSenderServiceAvailable(this)) {
            ACRA.init(this, acraConfig);
        }
    }

    public static boolean isJobSenderServiceAvailable(Context context) {
        Intent intent = new Intent(context, org.acra.sender.JobSenderService.class);
        ResolveInfo resolveInfo = context.getPackageManager().resolveService(intent, 0);
        return resolveInfo != null;
    }


    private void initNotificationChannels() {
        // Keep the importance below DEFAULT to avoid making noise on every notification update for
        // the main and update channels
        final List<NotificationChannelCompat> notificationChannelCompats = new ArrayList<>();
        notificationChannelCompats.add(new NotificationChannelCompat
                .Builder(getString(R.string.notification_channel_id),
                        NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.notification_channel_name))
                .setDescription(getString(R.string.notification_channel_description))
                .build());

        notificationChannelCompats.add(new NotificationChannelCompat
                .Builder(getString(R.string.app_update_notification_channel_id),
                        NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.app_update_notification_channel_name))
                .setDescription(getString(R.string.app_update_notification_channel_description_new))
                .build());

        notificationChannelCompats.add(new NotificationChannelCompat
                .Builder(getString(R.string.hash_channel_id),
                        NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(getString(R.string.hash_channel_name))
                .setDescription(getString(R.string.hash_channel_description))
                .build());

        notificationChannelCompats.add(new NotificationChannelCompat
                .Builder(getString(R.string.error_report_channel_id),
                        NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.error_report_channel_name))
                .setDescription(getString(R.string.error_report_channel_description))
                .build());

        notificationChannelCompats.add(new NotificationChannelCompat
                .Builder(getString(R.string.streams_notification_channel_id),
                    NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(getString(R.string.streams_notification_channel_name))
                .setDescription(getString(R.string.streams_notification_channel_description))
                .build());

        notificationChannelCompats.add(new NotificationChannelCompat
                .Builder(getString(R.string.sabr_backoff_notification_channel_id),
                        NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(getString(R.string.sabr_backoff_notification_channel_name))
                .setDescription(getString(
                        R.string.sabr_backoff_notification_channel_description))
                .setSound(null, null)
                .setVibrationEnabled(false)
                .setShowBadge(false)
                .build());

        final NotificationManagerCompat notificationManager = NotificationManagerCompat.from(this);
        notificationManager.createNotificationChannelsCompat(notificationChannelCompats);
    }

    protected boolean isDisposedRxExceptionsReported() {
        return false;
    }

}
