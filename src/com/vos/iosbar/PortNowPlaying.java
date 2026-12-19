package com.vos.iosbar;

import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.os.SystemClock;

public final class PortNowPlaying {
    public static volatile String title = "";
    public static volatile String artist = "";
    public static volatile String album = "";
    public static volatile String pkg = "";
    public static volatile String mediaId = "";
    public static volatile long duration;
    public static volatile PortLrc lrc;

    private static volatile long basePosition;
    private static volatile long baseRealtime = SystemClock.elapsedRealtime();
    private static volatile float speed = 1f;
    private static volatile int state = PlaybackState.STATE_NONE;

    private PortNowPlaying() {
    }

    public static void metadata(MediaMetadata md, String packageName) {
        if (md == null) {
            return;
        }
        String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
        String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
        String al = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
        String nt = t == null ? "" : t;
        String id = md.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
        boolean changed = false;
        if (id != null && !id.isEmpty()) {
            changed = !id.equals(mediaId);
            mediaId = id;
        }
        // 没有稳定 mediaId 的播放器会反复改写标题（歌名 ↔ 歌词行），按标题清空歌词会让歌词
        // 忽隐忽现；所以只有 mediaId 真的变了才清。没有 mediaId 时这里不动 lrc，换歌由
        // IslandLyrics 的标题兜底判定负责清。
        if (changed) {
            lrc = null;
            SuperLyricSource.onTrackChanged();
        }
        title = nt;
        artist = a == null ? "" : a;
        album = al == null ? "" : al;
        pkg = packageName == null ? pkg : packageName;
        duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }

    public static void state(PlaybackState ps) {
        if (ps == null) {
            return;
        }
        state = ps.getState();
        basePosition = ps.getPosition();
        baseRealtime = ps.getLastPositionUpdateTime() > 0
                ? ps.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();
        speed = ps.getPlaybackSpeed() <= 0f ? 1f : ps.getPlaybackSpeed();
    }

    /** 我们的歌词引擎直接喂位置（没有 MediaController 的进程里用）。 */
    public static void feed(long pos, boolean isPlaying, float spd) {
        basePosition = Math.max(0, pos);
        baseRealtime = SystemClock.elapsedRealtime();
        speed = spd <= 0f ? 1f : spd;
        state = isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
    }

    public static void setLrc(PortLrc l) {
        lrc = l;
    }

    public static boolean playing() {
        return state == PlaybackState.STATE_PLAYING;
    }

    public static long position() {
        long p = basePosition;
        if (state == PlaybackState.STATE_PLAYING) {
            p += (long) ((SystemClock.elapsedRealtime() - baseRealtime) * speed);
        }
        return p < 0 ? 0 : p;
    }
}
