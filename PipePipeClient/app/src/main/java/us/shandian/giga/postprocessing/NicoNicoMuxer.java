package us.shandian.giga.postprocessing;

import android.content.Context;
import android.net.Uri;
import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.FFmpegKitConfig;
import com.arthenica.ffmpegkit.FFmpegSession;
import com.arthenica.ffmpegkit.ReturnCode;
import com.arthenica.ffmpegkit.Statistics;
import com.arthenica.ffmpegkit.StatisticsCallback;
import org.schabi.newpipe.streams.io.SharpStream;
import us.shandian.giga.get.DownloadMission;
import us.shandian.giga.io.CircularFileWriter;

import static us.shandian.giga.get.DownloadMission.ERROR_POSTPROCESSING;

import java.io.IOException;
import java.net.URLDecoder;

public class NicoNicoMuxer extends Postprocessing{
    NicoNicoMuxer() {
        super(true, true, NICONICO_MUXER);
    }

    @Override
    int process(String source, Context context, SharpStream out, SharpStream... sources) throws IOException {
        if (out instanceof CircularFileWriter) {
            ((CircularFileWriter) out).finalizeFile();
        }
        return OK_RESULT;
    }
    int download(String source, Context context, String[] urls, DownloadMission mission) {
        if (source == null || context == null || urls == null || urls.length == 0
                || urls[0] == null || urls[0].isEmpty()) {
            return ERROR_POSTPROCESSING;
        }
        String stream = FFmpegKitConfig.getSafParameter(context, Uri.parse(source), "w");
        if (stream == null) {
            return ERROR_POSTPROCESSING;
        }
        // The "#cookie=...&length=..." fragment is appended by the extractor;
        // tolerate its absence instead of crashing with AIOOBE.
        String url = urls[0].split("#cookie=")[0];
        String cookie = "";
        final String[] cookieParts = urls[0].split("cookie=", 2);
        if (cookieParts.length > 1) {
            try {
                cookie = URLDecoder.decode(cookieParts[1], "UTF-8").split("&length=")[0];
            } catch (final Exception ignored) {
                cookie = cookieParts[1].split("&length=")[0];
            }
        }
        String audioUrl = urls.length > 1 && urls[1] != null
                ? urls[1].split("#cookie=")[0] : "";
        String filter = "";
        if (url.contains("audio")) {
            filter = "-bsf:a aac_adtstoasc";
        }
        if (mission != null) {
            FFmpegKitConfig.enableStatisticsCallback(new StatisticsCallback() {
                @Override
                public void apply(Statistics statistics) {
                    mission.done += 1;
                }
            });
        }
        String audioString = audioUrl.isEmpty() ? "" : String.format(" -headers \"Cookie: %s\" -i \"%s\"", cookie, audioUrl);
        final FFmpegSession session = FFmpegKit.execute(String.format("-headers \"Cookie: %s\" -protocol_whitelist \"file,http,https,tcp,tls,httpproxy,crypto\"  -i \"%s\" %s -c copy %s %s", cookie, url, audioString, filter, stream));
        // A failed ffmpeg run (expired cookie, 403, ...) used to be reported
        // as success, leaving a corrupt/empty file marked downloaded.
        if (session == null || !ReturnCode.isSuccess(session.getReturnCode())) {
            return ERROR_POSTPROCESSING;
        }
        return OK_RESULT;
    }
}
