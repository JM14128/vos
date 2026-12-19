package com.vos.iosbar;

/** SuperLyric 数据源的占位实现：直接用我们自己的歌词引擎，其余接口保持为空。 */
final class SuperLyricSource {
    private SuperLyricSource() {}

    static void install() {}

    static boolean active() {
        String raw = IslandLyrics.rawLrc;
        return raw != null && !raw.isEmpty();
    }

    static PortLrc cachedLrc() {
        try {
            return PortLrc.parse(IslandLyrics.rawLrc, null);
        } catch (Throwable t) {
            return null;
        }
    }

    static void onTrackChanged() {}
}
