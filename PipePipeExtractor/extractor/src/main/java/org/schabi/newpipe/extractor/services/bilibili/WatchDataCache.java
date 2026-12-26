package org.schabi.newpipe.extractor.services.bilibili;

import com.grack.nanojson.JsonObject;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class WatchDataCache {
    private long cid;
    private long roomId;
    private long startTime;
    private String bvid;

    // Fuck you auto-enqueueing
    private long lastCid;
    private String currentUrl;
    private String lastUrl;
    private final Map<String, Long> cidMap = new ConcurrentHashMap<>();
    private final Map<String, String> bvidMap = new ConcurrentHashMap<>();

    public long getCid(String id) {
        if (id == null) {
            return 0;
        }
        final Long cached = cidMap.get(id);
        // 0 = unknown; unboxing a missing entry used to NPE the danmaku fetch.
        return cached == null ? 0 : cached;
    }

    public void setCid(String id, long cid) {
        this.cid = cid;
        if (id != null) {
            cidMap.put(id, cid);
        }
    }

    public long getRoomId() {
        return roomId;
    }

    public void setRoomId(long roomId) {
        this.roomId = roomId;
    }

    public long getStartTime() {
        return startTime;
    }

    public void setStartTime(long startTime) {
        this.startTime = startTime;
    }

    public void setBvid(String id, String bvid) {
        this.bvid = bvid;
        if (id != null && bvid != null) {
            bvidMap.put(id, bvid);
        }
    }

    public String getBvid(String id) {
        return id == null ? null : bvidMap.get(id);
    }

    public void init(String url){
        if(Objects.equals(url, currentUrl)){
            return ;
        }
        lastCid = cid;
        lastUrl = currentUrl;
        currentUrl = url;
    }

    public long getLastCid() {
        return lastCid;
    }

    public String getLastUrl() {
        return lastUrl;
    }

    public String getCurrentUrl() {
        return currentUrl;
    }
}
