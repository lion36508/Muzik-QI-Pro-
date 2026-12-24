package org.schabi.newpipe.player.helper;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;

import org.schabi.newpipe.player.Player;
import org.schabi.newpipe.player.PlayerBinderInterface;
import org.schabi.newpipe.player.PlayerIntentConstants;
import org.schabi.newpipe.util.DeviceUtils;

/**
 * A passive, read-only binding to a PlayerService that is already running.
 *
 * <p>This observer intentionally has its own ServiceConnection. It never calls startService,
 * never uses BIND_AUTO_CREATE, and never attaches to or replaces PlayerHolder's legacy fragment
 * listener. The owner must call {@link #unbind()} when its UI is paused or disposed.</p>
 */
public final class ReadOnlyPlayerServiceObserver {

    private static final String TAG = ReadOnlyPlayerServiceObserver.class.getSimpleName();

    public interface Listener {
        void onPlayerChanged(@Nullable Player player);
    }

    private final Context context;
    private final Listener listener;

    @Nullable
    private Player player;
    @Nullable
    private PlayerBinderInterface binder;
    private boolean bound;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(final ComponentName name, final IBinder service) {
            if (!(service instanceof PlayerBinderInterface)) {
                Log.w(TAG, "Player service returned an unexpected binder type");
                notifyPlayerChanged(null);
                return;
            }

            binder = (PlayerBinderInterface) service;
            final Player observed = binder.getPlayer();
            if (observed == null) {
                Log.d(TAG, "Existing PlayerService has no active Player");
            }
            notifyPlayerChanged(observed);
        }

        @Override
        public void onServiceDisconnected(final ComponentName name) {
            binder = null;
            notifyPlayerChanged(null);
        }

        @Override
        public void onBindingDied(final ComponentName name) {
            releaseDeadConnection();
        }

        @Override
        public void onNullBinding(final ComponentName name) {
            releaseDeadConnection();
        }
    };

    public ReadOnlyPlayerServiceObserver(
            final Context context,
            final Listener listener
    ) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    /**
     * Bind to an already-running player service without creating one.
     *
     * @return true if already bound or Android accepted the existing-service binding
     */
    public boolean bind() {
        if (bound) {
            return true;
        }

        final Intent intent = new Intent(context, DeviceUtils.getPlayerServiceClass());
        intent.setAction(PlayerIntentConstants.BIND_PLAYER_HOLDER_ACTION);
        try {
            // No BIND_AUTO_CREATE: observing playback must not create an idle ExoPlayer.
            bound = context.bindService(intent, connection, 0);
            if (!bound) {
                notifyPlayerChanged(null);
            }
            return bound;
        } catch (final RuntimeException e) {
            Log.w(TAG, "Could not bind to an existing player service", e);
            bound = false;
            notifyPlayerChanged(null);
            return false;
        }
    }

    /**
     * Refresh the Player reference from the bound service. A service can be connected
     * before its Player view/model is created, so the binder must be queried again later.
     */
    public void refresh() {
        if (bound && binder != null) {
            notifyPlayerChanged(binder.getPlayer());
        }
    }

    /**
     * Release only this observer's connection. Playback and PlayerHolder remain untouched.
     */
    public void unbind() {
        if (bound) {
            try {
                context.unbindService(connection);
            } catch (final IllegalArgumentException e) {
                Log.d(TAG, "Observer connection was already unbound", e);
            }
        }
        bound = false;
        binder = null;
        notifyPlayerChanged(null);
    }

    private void releaseDeadConnection() {
        if (bound) {
            try {
                context.unbindService(connection);
            } catch (final IllegalArgumentException e) {
                Log.d(TAG, "Dead observer connection was already unbound", e);
            }
        }
        bound = false;
        binder = null;
        notifyPlayerChanged(null);
    }

    private void notifyPlayerChanged(@Nullable final Player newPlayer) {
        if (player == newPlayer) {
            return;
        }
        player = newPlayer;
        listener.onPlayerChanged(newPlayer);
    }
}
