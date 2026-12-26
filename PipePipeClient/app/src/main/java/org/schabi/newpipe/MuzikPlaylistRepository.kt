package org.schabi.newpipe

import android.content.Context
import org.schabi.newpipe.database.AppDatabase
import org.schabi.newpipe.database.playlist.PlaylistMetadataEntry
import org.schabi.newpipe.database.playlist.model.PlaylistEntity
import org.schabi.newpipe.database.playlist.model.PlaylistStreamEntity
import org.schabi.newpipe.database.stream.model.StreamEntity
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.local.playlist.LocalPlaylistManager
import java.util.Locale

data class MuzikPlaylistSummary(
    val id: Long,
    val name: String,
    val thumbnailUrl: String?,
    val itemCount: Long,
    val isFavorites: Boolean
)

/**
 * Uses PipePipe's existing Room playlist tables. "Favorites" is a reserved local playlist,
 * not a parallel preference-only list, so liked streams survive restarts and can be played
 * through the same StreamEntity/PlaylistStreamEntity machinery as user-created playlists.
 */
object MuzikPlaylistRepository {
    const val FAVORITES_NAME = "Favorites"

    // Per-card isFavorite() used to load every playlist join for every card
    // (N+1 on scroll). Cache the favourite URL set once; toggle/append/delete
    // invalidate it. Synchronized: cards query from IO threads in parallel.
    @Volatile private var favoriteUrlsCache: Set<String>? = null

    @Synchronized
    private fun favoriteUrls(context: Context): Set<String> {
        favoriteUrlsCache?.let { return it }
        val db = database(context)
        val playlistId = findFavorites(db)?.uid ?: return emptySet<String>().also {
            favoriteUrlsCache = it
        }
        val urls = db.playlistStreamDAO().getOrderedStreamsOf(playlistId)
            .firstOrError().blockingGet().orEmpty()
            .map { it.streamEntity.url }.toSet()
        favoriteUrlsCache = urls
        return urls
    }

    @Synchronized
    private fun invalidateFavoriteCache() { favoriteUrlsCache = null }

    private fun database(context: Context): AppDatabase =
        NewPipeDatabase.getInstance(context.applicationContext)

    fun playlists(context: Context): List<MuzikPlaylistSummary> {
        val db = database(context)
        return db.playlistStreamDAO().getPlaylistMetadata()
            .firstOrError()
            .blockingGet()
            .orEmpty()
            .map { it.toSummary() }
            .sortedWith(
                compareBy<MuzikPlaylistSummary> { !it.isFavorites }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
    }

    fun ensureFavoritesPlaylist(context: Context): Long {
        val db = database(context)
        val existing = findFavorites(db)
        if (existing != null) return existing.uid
        val id = db.playlistDAO().insert(PlaylistEntity(FAVORITES_NAME, null, -1L))
        if (id <= 0L) {
            return findFavorites(db)?.uid
                ?: throw IllegalStateException("Could not create the Favorites playlist.")
        }
        return id
    }

    fun isFavorite(context: Context, item: StreamInfoItem): Boolean =
        item.url in favoriteUrls(context)

    /** Returns the new favourite state after the Room transaction-like DAO sequence. */
    fun toggleFavorite(context: Context, item: StreamInfoItem): Boolean {
        val db = database(context)
        val playlistId = ensureFavoritesPlaylist(context)
        val streamId = db.streamDAO().upsert(StreamEntity(item))
        if (streamId <= 0L) throw IllegalStateException("Could not save this stream in Room.")

        val joins = db.playlistStreamDAO().getAll().firstOrError().blockingGet().orEmpty()
        val existing = joins.firstOrNull {
            it.playlistUid == playlistId && it.streamUid == streamId
        }
        if (existing != null) {
            db.playlistStreamDAO().delete(existing)
            invalidateFavoriteCache()
            return false
        }

        val maxIndex = db.playlistStreamDAO().getMaximumIndexOf(playlistId)
            .firstOrError()
            .blockingGet()
            ?: -1
        db.playlistStreamDAO().insert(
            PlaylistStreamEntity(playlistId, streamId, maxIndex + 1)
        )
        invalidateFavoriteCache()
        return true
    }

    fun createPlaylist(context: Context, rawName: String): Long {
        val name = rawName.trim()
        require(name.isNotEmpty()) { "Enter a playlist name." }
        require(!name.equals(FAVORITES_NAME, ignoreCase = true)) {
            "Favorites is a reserved playlist name."
        }
        val existing = playlists(context)
        require(existing.none { it.name.equals(name, ignoreCase = true) }) {
            "A playlist with that name already exists."
        }
        return database(context).playlistDAO().insert(PlaylistEntity(name, null, -1L))
            .takeIf { it > 0L }
            ?: throw IllegalStateException("Could not create the playlist.")
    }

    fun renamePlaylist(context: Context, playlistId: Long, rawName: String) {
        val name = rawName.trim()
        require(name.isNotEmpty()) { "Enter a playlist name." }
        require(!name.equals(FAVORITES_NAME, ignoreCase = true)) {
            "Favorites is a reserved playlist name."
        }
        val db = database(context)
        val existingNames = playlists(context).filterNot { it.id == playlistId }
        require(existingNames.none { it.name.equals(name, ignoreCase = true) }) {
            "A playlist with that name already exists."
        }
        val playlist = db.playlistDAO().getPlaylist(playlistId)
            .firstOrError()
            .blockingGet()
            .firstOrNull()
            ?: throw IllegalStateException("This playlist no longer exists.")
        playlist.name = name
        db.playlistDAO().update(playlist)
    }

    fun deletePlaylist(context: Context, playlistId: Long) {
        invalidateFavoriteCache()
        val db = database(context)
        val playlist = db.playlistDAO().getPlaylist(playlistId)
            .firstOrError()
            .blockingGet()
            .firstOrNull() ?: return
        require(!playlist.name.equals(FAVORITES_NAME, ignoreCase = true)) {
            "The Favorites playlist cannot be deleted."
        }
        db.playlistDAO().deletePlaylist(playlistId)
    }

    fun appendToPlaylist(context: Context, playlistId: Long, item: StreamInfoItem) {
        invalidateFavoriteCache()
        require(playlistId != 0L)
        val db = database(context)
        val existing = db.playlistStreamDAO().getPlaylistDuplicatesMetadata(item.url)
            .firstOrError()
            .blockingGet()
            .firstOrNull { it.uid == playlistId }
        if (existing != null && existing.timesStreamIsContained > 0L) return

        LocalPlaylistManager(db)
            .appendToPlaylist(playlistId, listOf(StreamEntity(item)))
            .blockingGet()
    }

    fun playlistItems(context: Context, playlistId: Long): List<StreamInfoItem> =
        database(context).playlistStreamDAO().getOrderedStreamsOf(playlistId)
            .firstOrError()
            .blockingGet()
            .orEmpty()
            .map { it.toStreamInfoItem() }

    private fun findFavorites(db: AppDatabase): PlaylistMetadataEntry? =
        db.playlistStreamDAO().getPlaylistMetadata()
            .firstOrError()
            .blockingGet()
            .orEmpty()
            .firstOrNull { it.name.equals(FAVORITES_NAME, ignoreCase = true) }

    private fun findStreamId(db: AppDatabase, item: StreamInfoItem): Long? =
        db.streamDAO().getStream(item.serviceId.toLong(), item.url)
            .firstOrError()
            .blockingGet()
            .firstOrNull()
            ?.uid

    private fun PlaylistMetadataEntry.toSummary() = MuzikPlaylistSummary(
        id = uid,
        name = name,
        thumbnailUrl = thumbnailUrl,
        itemCount = streamCount,
        isFavorites = name.equals(FAVORITES_NAME, ignoreCase = true)
    )
}
