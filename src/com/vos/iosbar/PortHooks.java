package com.vos.iosbar;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.graphics.Rect;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedModule;

public final class PortHooks {
    private static final String WALKMAN = "BUSINESS_WALKMAN";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<ViewGroup, Slot> LEFT = new WeakHashMap<>();
    private static final Map<ViewGroup, Slot> RIGHT = new WeakHashMap<>();
    private static final Map<View, Float> HIDDEN = new WeakHashMap<>();

    private static boolean installed;
    private static volatile XposedModule MODULE;
    private static volatile MediaController controller;
    private static volatile long lastPosLog;
    private static volatile long lrcStamp = -1L;
    private static volatile boolean refreshPosted;

    /** 上次检测到的挖孔位置（屏幕坐标）与直径；窗口重新挂载后 Insets 可能短暂为空，用旧值兜底。 */
    private static int holeL;
    private static int holeR;
    private static int holeCut;
    /** 每个「岛宽 + 右内边距 + 左右栏」组合下锚定过的边距（px），避免被动画中间态带跑。 */
    private static final Map<Long, Integer> ANCHOR_L = new HashMap<>();
    private static final Map<Long, Integer> ANCHOR_R = new HashMap<>();

    private static final class Slot {
        final LinearLayout box;
        final TextView top;
        final TextView bottom;
        int width;
        /** 刚重新挂到窗口上的那几帧，宿主还没量好兄弟视图；等一次布局完成再显示。 */
        boolean awaitLayout;
        long attachAt;
        /** 几何缓存：尺寸/设置变化或超过 2s 才重新反射读挖孔。 */
        int geoGw = -1;
        int geoRi = -1;
        long geoAt;
        int geoMiss;
        int geoLm;
        int geoRm;
        int geoPending = -1;
        int geoStable;
        int logW = -1;
        int logLm = -1;
        /** 宿主文本隐藏状态缓存，避免每轮递归遍历。 */
        int hideChildCount = -1;
        long hideAt;
        final int[] loc = new int[2];

        Slot(LinearLayout box, TextView top, TextView bottom) {
            this.box = box;
            this.top = top;
            this.bottom = bottom;
        }
    }

    private PortHooks() {
    }

    static synchronized void install(XposedModule m, ClassLoader cl) {
        if (installed) {
            return;
        }
        installed = true;
        MODULE = m;
        PortLogx.i("installing island process hooks");
        hookMedia(m, cl);
        hookWidth(m, cl);
        hookTemplate(m, cl, "com.vivo.island.template.AtomMainIslandLeftTemplate", true);
        hookTemplate(m, cl, "com.vivo.island.template.AtomMainIslandRightTemplate", false);
        hookAttachTemplates(m, cl);
        SuperLyricSource.install();
        MAIN.postDelayed(PortHooks::tick, 500);
    }

    private static void hookMedia(XposedModule m, ClassLoader cl) {
        try {
            Class<?> mc = Class.forName("android.media.session.MediaController", false, cl);
            Method getMetadata = mc.getDeclaredMethod("getMetadata");
            m.hook(getMetadata).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof MediaController) {
                        adopt((MediaController) self);
                    }
                    if (r instanceof MediaMetadata) {
                        onMetadata((MediaMetadata) r);
                    }
                } catch (Throwable t) {
                    PortLogx.e("island metadata", t);
                }
                return r;
            });
            Method getState = mc.getDeclaredMethod("getPlaybackState");
            m.hook(getState).intercept(chain -> {
                Object r = chain.proceed();
                if (r instanceof PlaybackState) {
                    PortNowPlaying.state((PlaybackState) r);
                }
                return r;
            });
            PortLogx.i("island media hooks ok");
        } catch (Throwable t) {
            PortLogx.e("island media hooks failed", t);
        }
    }

    private static void adopt(MediaController c) {
        if (c == controller) {
            return;
        }
        controller = c;
        try {
            c.registerCallback(new MediaController.Callback() {
                @Override
                public void onMetadataChanged(MediaMetadata md) {
                    onMetadata(md);
                }

                @Override
                public void onPlaybackStateChanged(PlaybackState ps) {
                    PortNowPlaying.state(ps);
                }

                @Override
                public void onSessionDestroyed() {
                    controller = null;
                }
            }, MAIN);
        } catch (Throwable t) {
            PortLogx.e("island callback failed", t);
        }
    }

    private static void onMetadata(MediaMetadata md) {
        if (md == null) {
            return;
        }
        PortNowPlaying.metadata(md, controller == null ? null : controller.getPackageName());
    }

    private static void hookWidth(XposedModule m, ClassLoader cl) {
        try {
            Class<?> ccv = Class.forName("com.vivo.island.view.CapsuleContentView", false, cl);
            Method sm = ccv.getDeclaredMethod("setMaxSize", int.class, int.class);
            m.hook(sm).intercept(chain -> {
                int px = widthPx();
                if (px <= 0) {
                    return chain.proceed();
                }
                Object[] a = chain.getArgs().toArray();
                int w = ((Integer) a[1]).intValue();
                if (w > 0 && w != Integer.MAX_VALUE && w < px) {
                    a[1] = px;
                }
                return chain.proceed(a);
            });
            PortLogx.i("width hook ok");
        } catch (Throwable t) {
            PortLogx.w("width hook absent " + t);
        }
    }

    private static void hookTemplate(XposedModule m, ClassLoader cl, String cls, boolean left) {
        boolean inflate = false;
        try {
            Class<?> tpl = Class.forName(cls, false, cl);
            Method fi = tpl.getDeclaredMethod("onFinishInflate");
            m.hook(fi).intercept(chain -> {
                Object r = chain.proceed();
                tryInject(chain.getThisObject(), left);
                requestRefresh();
                return r;
            });
            inflate = true;
        } catch (Throwable t) {
            PortLogx.w("inflate hook absent " + cls + " " + t);
        }
        boolean update = false;
        try {
            Class<?> tpl = Class.forName(cls, false, cl);
            Class<?> bean = Class.forName("com.vivo.island.data.AtomIslandsBean", false, cl);
            Method uv = tpl.getDeclaredMethod("updateView", bean);
            m.hook(uv).intercept(chain -> {
                Object r = chain.proceed();
                tryInject(chain.getThisObject(), left);
                requestRefresh();
                return r;
            });
            update = true;
        } catch (Throwable t) {
            PortLogx.w("updateView hook absent " + cls + " " + t);
        }
        PortLogx.i("template hook " + (left ? "left" : "right")
                + " inflate=" + inflate + " update=" + update);
    }

    private static void tryInject(Object self, boolean left) {
        try {
            if (self instanceof ViewGroup) {
                // 左模板的钩子可能也会在右模板实例上触发；只在标志与运行时类名一致时注入
                String n = self.getClass().getName();
                if (n.contains("Left") != left) {
                    return;
                }
                inject((ViewGroup) self, left);
            }
        } catch (Throwable t) {
            PortLogx.e("inject failed", t);
        }
    }

    /** 主动扫树补注入：不依赖 onFinishInflate 的时机（收起态右模板常常不触发）。 */
    static void scanAndInject(android.view.View root) {
        try {
            walk(root, 0);
        } catch (Throwable t) {
            PortLogx.w("scan inject failed " + t);
        }
    }

    private static void walk(android.view.View v, int depth) {
        if (v == null || depth > 12) return;
        String cn = v.getClass().getName();
        if (v instanceof android.view.ViewGroup) {
            if (cn.contains("Template")) {
                PortLogx.i("tree " + cn + " w=" + v.getWidth() + " vis=" + v.getVisibility());
            }
            if (cn.endsWith("AtomMainIslandLeftTemplate")) {
                inject((ViewGroup) v, true);
            } else if (cn.endsWith("AtomMainIslandRightTemplate")) {
                inject((ViewGroup) v, false);
            } else if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), depth + 1);
            }
        }
    }

    private static void inject(ViewGroup g, boolean left) {
        Map<ViewGroup, Slot> map = left ? LEFT : RIGHT;
        // 同一模板不能同时登记进左右两栏：一旦进了 LEFT，layoutBox 会按左栏算边距，
        // 右栏歌词就会以摄像头左边界为界、压在摄像头上。
        if (LEFT.containsKey(g) || RIGHT.containsKey(g)) {
            return;
        }
        Context ctx = g.getContext();
        if (ctx == null || !(g instanceof LinearLayout)) {
            return;
        }
        try {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setVisibility(View.GONE);
            TextView top = makeText(ctx);
            TextView bottom = makeText(ctx);
            box.addView(top, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(ctx, 1);
            box.addView(bottom, blp);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            rlp.gravity = Gravity.CENTER_VERTICAL;
            rlp.leftMargin = dp(ctx, 4);
            rlp.rightMargin = dp(ctx, 6);
            box.setClipChildren(false);
            box.setClipToPadding(false);
            g.addView(box, rlp);
            map.put(g, new Slot(box, top, bottom));
            PortLogx.i("inject text into " + g.getClass().getSimpleName() + (left ? " left" : " right"));
        } catch (Throwable t) {
            PortLogx.e("inject text", t);
        }
    }

    private static TextView makeText(Context ctx) {
        TextView tv = new TextView(ctx);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, PortConfig.fontDp());
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        tv.setVisibility(View.GONE);
        return tv;
    }

    private static void fitText(TextView tv, int avail) {
        if (tv.getWidth() > 0) {
            avail = tv.getWidth();
        }
        if (avail <= 0) {
            return;
        }
        CharSequence cs = tv.getText();
        if (cs == null || cs.length() == 0) {
            return;
        }
        float density = tv.getResources().getDisplayMetrics().density;
        float min = 6f * density;
        float size = tv.getTextSize();
        for (int i = 0; i < 40 && size > min; i++) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
            if (tv.getPaint().measureText(cs.toString()) <= avail) {
                return;
            }
            size -= density * 0.5f;
        }
    }

    private static void styleText(TextView tv, float sizeDp, boolean marquee) {
        int w = PortConfig.weight();
        int style = PortConfig.italic() ? Typeface.ITALIC : Typeface.NORMAL;
        String family = w == 2 ? "sans-serif-black" : w == 1 ? "sans-serif-medium" : "sans-serif";
        Typeface tf = Typeface.create(family, style);
        if (!tf.equals(tv.getTypeface())) {
            tv.setTypeface(tf);
        }
        float sx = Conf.flag("island_tpl_narrow", false) ? 0.94f : 1f;
        if (Math.abs(tv.getTextScaleX() - sx) > 0.001f) tv.setTextScaleX(sx);
        int color = PortConfig.color() == 1 ? 0xFFD0D0D0 : 0xFFFFFFFF;
        if (tv.getCurrentTextColor() != color) {
            tv.setTextColor(color);
        }
        float px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, sizeDp,
                tv.getResources().getDisplayMetrics());
        if (Math.abs(tv.getTextSize() - px) > 0.5f) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        }
        if (marquee) {
            if (tv.getEllipsize() != TextUtils.TruncateAt.MARQUEE) {
                tv.setEllipsize(TextUtils.TruncateAt.MARQUEE);
                tv.setMarqueeRepeatLimit(-1);
                tv.setHorizontallyScrolling(true);
                tv.setText(tv.getText());
            }
            if (!tv.isSelected()) {
                tv.setSelected(true);
            }
        } else {
            if (tv.getEllipsize() != TextUtils.TruncateAt.END) {
                tv.setEllipsize(null);
                tv.setHorizontallyScrolling(false);
                tv.setSelected(false);
                tv.setText(tv.getText());
            }
        }
        // 滚动边缘淡出：用 View 自带的 horizontal fading edge（上游做法，不是渐变也不是 clip）
        if (marquee && PortConfig.fadeEdge()) {
            if (!tv.isHorizontalFadingEdgeEnabled()) {
                tv.setHorizontalFadingEdgeEnabled(true);
            }
            int fade = dp(tv.getContext(), PortConfig.fadeLen());
            if (tv.getHorizontalFadingEdgeLength() != fade) {
                tv.setFadingEdgeLength(fade);
            }
            tv.setHorizontalScrollBarEnabled(false);
        } else if (tv.isHorizontalFadingEdgeEnabled()) {
            // 关滚动时必须关掉，否则静态文字边缘发灰
            tv.setHorizontalFadingEdgeEnabled(false);
        }
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    private static String beanKeyOf(ViewGroup g) {
        try {
            Field f = null;
            Class<?> c = g.getClass();
            while (c != null && f == null) {
                try {
                    f = c.getDeclaredField("mAtomIslandMainBean");
                } catch (Throwable ignored) {
                }
                c = c.getSuperclass();
            }
            if (f == null) {
                return "";
            }
            f.setAccessible(true);
            Object bean = f.get(g);
            if (bean == null) {
                return "";
            }
            Object k = bean.getClass().getMethod("getBusinessKey").invoke(bean);
            return k == null ? "" : k.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String join(String a, String b, String sep) {
        if (a == null) {
            a = "";
        }
        if (b == null) {
            b = "";
        }
        if (a.isEmpty()) {
            return b;
        }
        if (b.isEmpty()) {
            return a;
        }
        return a + sep + b;
    }

    private static String[] texts(int mode, String title, String artist, String album,
                                  String line, String next) {
        switch (mode) {
            case 1:
                return new String[]{title, ""};
            case 2:
                return new String[]{artist, ""};
            case 3:
                return new String[]{album, ""};
            case 4:
                return new String[]{join(title, artist, " - "), ""};
            case 5:
                return new String[]{title, artist};
            case 6:
                return new String[]{title, join(artist, album, " - ")};
            case 7:
                String main = line;
                if (main.isEmpty()) {
                    main = artist;
                }
                if (main.isEmpty()) {
                    main = title;
                }
                if (PortConfig.nextLine() && !next.isEmpty()) {
                    return new String[]{main, next};
                }
                return new String[]{main, ""};
            default:
                return new String[]{"", ""};
        }
    }

    private static boolean walkmanOf(ViewGroup g) {
        return WALKMAN.equals(beanKeyOf(g));
    }

    private static void refresh() {
        String title = songTitle();
        String artist = songArtist();
        String album = PortNowPlaying.album == null ? "" : PortNowPlaying.album;
        // 切歌瞬间先清空歌词行（上游 lineStale 1.5 秒），避免右栏继续滚上一首
        boolean blank = IslandLyrics.trackChangedAt > 0
                && android.os.SystemClock.elapsedRealtime() - IslandLyrics.trackChangedAt < 1500L;
        String line = blank ? "" : currentLine();
        String next = blank ? "" : nextLine();
        boolean on = PortConfig.enabled() && (!line.isEmpty() || !title.isEmpty());
        String[] l;
        if (PortConfig.mode() == 1) {
            l = new String[]{line, next};
        } else {
            l = texts(PortConfig.leftMode(), title, artist, album, line, next);
        }
        String[] r = texts(PortConfig.rightMode(), title, artist, album, line, next);
        apply(LEFT, l[0], l[1], on, true, true);
        apply(RIGHT, r[0], r[1], on, false, false);
        long now = System.currentTimeMillis();
        if (now - lastPosLog > 5000L) {
            lastPosLog = now;
            PortLogx.d("pos line=" + shortOf(line) + " next=" + shortOf(next)
                    + " title=" + shortOf(title) + " on=" + on
                    + " l=" + LEFT.size() + " r=" + RIGHT.size());
        }
    }

    private static void apply(Map<ViewGroup, Slot> map, String top, String bottom, boolean on, boolean fit, boolean left) {
        for (Map.Entry<ViewGroup, Slot> e : map.entrySet()) {
            ViewGroup g = e.getKey();
            Slot s = e.getValue();
            if (g == null || s == null) {
                continue;
            }
            try {
                // 收起/展开会换掉整棵视图树：旧树上的槽已不在窗口上，再排版只会读到
                // gLeft=0 之类的垃圾几何，还可能把旧盒子留在那里。
                if (!g.isAttachedToWindow()) {
                    continue;
                }
                boolean show = on && walkmanOf(g) && !(top.isEmpty() && bottom.isEmpty());
                if (!show) {
                    if (s.box.getVisibility() != View.GONE) {
                        s.box.setVisibility(View.GONE);
                    }
                    s.hideChildCount = -1;
                    s.hideAt = 0L;
                    restoreVendorText(g, s);
                    continue;
                }
                long now = android.os.SystemClock.elapsedRealtime();
                if (s.box.getParent() == null) {
                    // 宿主重新挂载模板后 box 会脱离父容器，必须重挂；此时兄弟视图还没量好，
                    // 先隐藏、等宿主完成布局再显示，否则会按错误宽度/位置先闪一帧。
                    attach(g, s);
                    s.awaitLayout = true;
                    s.attachAt = now;
                    s.box.setVisibility(View.INVISIBLE);
                }
                if (s.awaitLayout) {
                    if ((g.isLaidOut() && g.getWidth() > 0 && now - s.attachAt > 30L)
                            || now - s.attachAt > 1500L) {
                        s.awaitLayout = false;
                        s.box.setVisibility(View.VISIBLE);
                    } else {
                        requestRefresh();
                        continue;
                    }
                }
                layoutBox(g, s, left);
                styleText(s.top, PortConfig.fontDp(), PortConfig.scroll() && top.equals(currentLine()));
                styleText(s.bottom, PortConfig.fontDp() * PortConfig.lineScale(), false);
                if (!TextUtils.equals(String.valueOf(s.top.getText()), top)) {
                    s.top.setText(top);
                    s.top.setSelected(false);
                    animate(s.top);
                }
                if (!TextUtils.equals(String.valueOf(s.bottom.getText()), bottom)) {
                    s.bottom.setText(bottom);
                    s.bottom.setSelected(false);
                    animate(s.bottom);
                }
                if (fit) {
                    fitText(s.bottom, s.width);
                }
                s.top.setVisibility(top.isEmpty() ? View.GONE : View.VISIBLE);
                s.bottom.setVisibility(bottom.isEmpty() ? View.GONE : View.VISIBLE);
                if (s.box.getVisibility() != View.VISIBLE) {
                    s.box.setVisibility(View.VISIBLE);
                }
                hideVendorText(g, s);
                ensureOnTop(g, s);
                placeWave(g, s);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void layoutBox(ViewGroup g, Slot s, boolean left) {
        ViewGroup.LayoutParams raw = s.box.getLayoutParams();
        if (!(raw instanceof LinearLayout.LayoutParams)) {
            return;
        }
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
        Context ctx = g.getContext();
        int lm = dp(ctx, 4);
        int rm = dp(ctx, 6);
        try {
            int[] loc = new int[2];
            g.getLocationOnScreen(loc);
            int gLeft = loc[0];
            int gRight = loc[0] + g.getWidth();
            int holeLeft = 0;
            int holeRight = 0;
            WindowInsets wi = g.getRootWindowInsets();
            DisplayCutout dc = wi == null ? null : wi.getDisplayCutout();
            if (dc != null && !dc.getBoundingRects().isEmpty()) {
                Rect r = dc.getBoundingRects().get(0);
                if (r.right > r.left) {
                    holeLeft = r.left;
                    holeRight = r.right;
                }
            }
            int cut = centerCutout(g);
            if (cut > 0 || holeRight > holeLeft) {
                int cx = holeRight > holeLeft
                        ? (holeLeft + holeRight) / 2
                        : g.getResources().getDisplayMetrics().widthPixels / 2;
                int squareLeft = cx - cut / 2;
                int squareRight = cx + cut / 2;
                if (holeLeft > 0) {
                    squareLeft = Math.min(squareLeft, holeLeft);
                }
                if (holeRight > holeLeft) {
                    squareRight = Math.max(squareRight, holeRight);
                }
                if (left) {
                    rm = Math.max(dp(ctx, 2), gRight - squareLeft + dp(ctx, 2));
                } else {
                    // 盒子在 LinearLayout 里是顺序排的：x = 前面兄弟的宽度 + leftMargin。
                    // 波形开/关会改变盒子的前后顺序，扣掉这部分才能让屏幕上的 x 不动。
                    lm = Math.max(dp(ctx, 2), squareRight - gLeft + dp(ctx, PortConfig.rightInset())
                            - usedBefore(g, s));
                }
            }
        } catch (Throwable ignored) {
        }
        boolean wrap = left && !PortConfig.scroll();
        int boxW = wrap ? ViewGroup.LayoutParams.WRAP_CONTENT : boxWidthPx(g, s, lm, rm);
        s.width = boxW > 0 ? boxW : Math.max(0, g.getWidth() - lm - rm);
        boolean widthChanged = boxW > 0 && lp.width != boxW;
        if (lp.leftMargin != lm || lp.rightMargin != rm || widthChanged) {
            lp.leftMargin = lm;
            lp.rightMargin = rm;
            if (boxW > 0) {
                lp.width = boxW;
            }
            s.box.setLayoutParams(lp);
        }
    }

    private static int centerCutout(ViewGroup g) {
        try {
            Field f = null;
            Class<?> c = g.getClass();
            while (c != null && f == null) {
                try {
                    f = c.getDeclaredField("mCenterCutout");
                } catch (Throwable ignored) {
                }
                c = c.getSuperclass();
            }
            if (f == null) {
                return 0;
            }
            f.setAccessible(true);
            Object v = f.get(g);
            return v instanceof Integer ? (Integer) v : 0;
        } catch (Throwable t) {
            return 0;
        }
    }


    private static boolean isLeft(ViewGroup g) {
        return LEFT.containsKey(g);
    }

    /** 盒子前面那些兄弟占掉的宽度（含它们的左右边距）。 */
    private static int usedBefore(ViewGroup g, Slot s) {
        int idx = g.indexOfChild(s.box);
        int used = 0;
        for (int i = 0; i < idx; i++) {
            View c = g.getChildAt(i);
            if (c == null || c.getVisibility() == View.GONE) {
                continue;
            }
            used += c.getWidth();
            ViewGroup.LayoutParams p = c.getLayoutParams();
            if (p instanceof LinearLayout.LayoutParams) {
                used += ((LinearLayout.LayoutParams) p).leftMargin
                        + ((LinearLayout.LayoutParams) p).rightMargin;
            }
        }
        return used;
    }

    private static int boxWidthPx(ViewGroup g, Slot s, int lm, int rm) {
        int gw = g.getWidth();
        if (gw <= 0) {
            return 0;
        }
        int used = 0;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            // 宿主歌词文本只是 alpha=0（看不见但仍占宽度），和我们的盒按 weight 互相挤占；
            // 某帧把它算宽，盒就被永久挤窄，所以隐藏文本不计入占位。
            if (c == null || c == s.box || c.getVisibility() == View.GONE || c.getAlpha() == 0f) {
                continue;
            }
            used += c.getWidth();
            ViewGroup.LayoutParams p = c.getLayoutParams();
            if (p instanceof LinearLayout.LayoutParams) {
                used += ((LinearLayout.LayoutParams) p).leftMargin
                        + ((LinearLayout.LayoutParams) p).rightMargin;
            }
        }
        int w = gw - used - lm - rm;
        return Math.max(dp(g.getContext(), 32), w);
    }

    private static void animate(TextView tv) {
        int anim = PortConfig.anim();
        tv.animate().cancel();
        if (anim == 0) {
            tv.setAlpha(1f);
            tv.setTranslationY(0f);
            tv.setScaleX(1f);
            tv.setScaleY(1f);
            return;
        }
        float dy = 0f;
        float scale = 1f;
        long dur;
        if (anim == 1) {
            dy = 6f;
            dur = 110L;
        } else if (anim == 2) {
            dy = 12f;
            dur = 180L;
        } else {
            scale = 0.94f;
            dur = 280L;
        }
        tv.setAlpha(0f);
        tv.setTranslationY(dy);
        tv.setScaleX(scale);
        tv.setScaleY(scale);
        tv.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(dur).start();
    }

    private static void hideVendorText(ViewGroup g, Slot mine) {
        long now = android.os.SystemClock.elapsedRealtime();
        int count = g.getChildCount();
        // 视图树没变就不重复递归遍历；新挂载/换树时再藏一次。
        if (mine.hideChildCount == count && now - mine.hideAt < 2000L) {
            return;
        }
        mine.hideChildCount = count;
        mine.hideAt = now;
        for (int i = 0; i < count; i++) {
            View c = g.getChildAt(i);
            if (c == null || c == mine.box) {
                continue;
            }
            hideTextDeep(c, mine);
        }
    }

    /**
     * 递归隐藏宿主原生文本：vivo 会把标题/歌手嵌在容器里，只处理直接子级会漏掉歌手行。
     * 用 alpha=0 而不是 GONE：GONE 会触发 requestLayout、改变宿主胶囊排版。
     */
    private static void hideTextDeep(View c, Slot mine) {
        if (c == null || c == mine.box) {
            return;
        }
        String n = c.getClass().getSimpleName();
        if (n.contains("TextView") || n.contains("TextSwitcher")) {
            if (c.getAlpha() != 0f) {
                HIDDEN.put(c, c.getAlpha());
                c.setAlpha(0f);
            }
            return;
        }
        if (n.contains("MusicWaveView")) {
            // 波形关掉要真的不占位置：用 GONE（alpha=0 仍会占宽度，把歌词往右挤）
            if (PortConfig.wave()) {
                Float old = HIDDEN.remove(c);
                if (old != null && c.getAlpha() == 0f) {
                    c.setAlpha(old);
                }
                if (c.getVisibility() != View.VISIBLE) {
                    c.setVisibility(View.VISIBLE);
                }
            } else if (c.getVisibility() != View.GONE) {
                c.setVisibility(View.GONE);
            }
            return;
        }
        if (c instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) c;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                hideTextDeep(vg.getChildAt(i), mine);
            }
        }
    }

    private static void restoreVendorText(ViewGroup g, Slot mine) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c == null || c == mine.box) {
                continue;
            }
            restoreTextDeep(c);
        }
    }

    private static void restoreTextDeep(View c) {
        if (c == null) {
            return;
        }
        Float old = HIDDEN.remove(c);
        if (old != null && c.getAlpha() == 0f) {
            c.setAlpha(old);
        }
        if (c.getClass().getSimpleName().contains("MusicWaveView") && PortConfig.wave()
                && c.getVisibility() != View.VISIBLE) {
            c.setVisibility(View.VISIBLE);
        }
        if (c instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) c;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                restoreTextDeep(vg.getChildAt(i));
            }
        }
    }

    /** 同一「岛宽 + 右内边距 + 左右栏」组合的锚点键。 */
    private static long anchorKey(int gw, int ri, int side) {
        return ((long) gw << 20) | ((long) (ri & 0xFF) << 4) | (side & 0xF);
    }

    /** 把 box 重新挂回模板（box 脱离父容器时用）；沿用注入时的边距，随后 layoutBox 会重算。 */
    private static void attach(ViewGroup g, Slot s) {
        try {
            Context ctx = g.getContext();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.gravity = Gravity.CENTER_VERTICAL;
            lp.leftMargin = dp(ctx, 4);
            lp.rightMargin = dp(ctx, 6);
            s.box.setClipChildren(false);
            s.box.setClipToPadding(false);
            g.addView(s.box, lp);
            PortLogx.i("reattach text " + g.getClass().getSimpleName());
        } catch (Throwable t) {
            PortLogx.e("reattach text failed", t);
        }
    }

    /** 合并投递一次刷新（等宿主布局期间每 48ms 追一帧）。 */
    private static void requestRefresh() {
        if (refreshPosted) {
            return;
        }
        refreshPosted = true;
        MAIN.post(() -> {
            refreshPosted = false;
            refresh();
        });
    }

    /**
     * 模板重新挂到窗口时补注入并立刻刷新。IslandGlass 也 hook 了同一个方法，
     * 执行顺序不保证，所以整段包 try/catch，且只做类名前缀判断。
     */
    private static void hookAttachTemplates(XposedModule m, ClassLoader cl) {
        try {
            Method attach = android.view.View.class.getDeclaredMethod("onAttachedToWindow");
            m.hook(attach).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof ViewGroup) {
                        String n = self.getClass().getName();
                        if (n.startsWith("com.vivo.island.template.AtomMainIsland")) {
                            tryInject(self, n.contains("Left"));
                            requestRefresh();
                        }
                    }
                } catch (Throwable ignored) {
                }
                return r;
            });
            PortLogx.i("attach template hook ok");
        } catch (Throwable t) {
            PortLogx.w("attach template hook absent " + t);
        }
    }

    private static boolean isWave(View v) {
        return v != null && v.getClass().getSimpleName().contains("MusicWaveView");
    }

    private static View findWave(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (isWave(c)) {
                return c;
            }
        }
        return null;
    }

    /** 波形固定在宿主子视图的最右端，歌词盒紧挨其左侧。 */
    private static void ensureOnTop(ViewGroup g, Slot s) {
        try {
            int n = g.getChildCount();
            if (n <= 0) {
                return;
            }
            if (g.getChildAt(n - 1) == s.box) {
                return;
            }
            if (n >= 2 && g.getChildAt(n - 2) == s.box && isWave(g.getChildAt(n - 1))) {
                return;
            }
            // 必须复用现有 LayoutParams：attach() 会新建一份（4dp/6dp），把 layoutBox 刚算好的
            // 摄像头避让边距冲掉，歌词就会回到模板最左边、压在摄像头上。
            ViewGroup.LayoutParams lp = s.box.getLayoutParams();
            g.removeView(s.box);
            if (lp != null) {
                g.addView(s.box, lp);
            } else {
                attach(g, s);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void placeWave(ViewGroup g, Slot s) {
        try {
            if (!PortConfig.wave()) {
                return;
            }
            View wave = findWave(g);
            if (wave == null) {
                return;
            }
            int n = g.getChildCount();
            if (g.getChildAt(n - 1) != wave) {
                ViewGroup.LayoutParams lp = wave.getLayoutParams();
                g.removeView(wave);
                if (lp != null) {
                    g.addView(wave, lp);
                } else {
                    g.addView(wave);
                }
            }
            int wi = g.indexOfChild(wave);
            if (wi > 0 && g.getChildAt(wi - 1) != s.box) {
                ViewGroup.LayoutParams blp = s.box.getLayoutParams();
                g.removeView(s.box);
                if (blp != null) {
                    g.addView(s.box, wi, blp);
                } else {
                    g.addView(s.box, wi);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 确保歌词盒是最后一个子视图、或倒数第二（后面是波形），不被宿主其它视图盖住。 */

    /** 诊断用：列出宿主子视图的宽/透明度/weight，定位盒宽被谁挤掉。 */
    private static String kidsSummary(ViewGroup g, Slot s) {
        StringBuilder b = new StringBuilder();
        int n = Math.min(g.getChildCount(), 6);
        for (int i = 0; i < n; i++) {
            View c = g.getChildAt(i);
            if (c == null) {
                continue;
            }
            if (b.length() > 0) {
                b.append(',');
            }
            if (c == s.box) {
                b.append("BOX:");
            } else {
                b.append(c.getClass().getSimpleName().replace("Island", "").replace("View", ""));
            }
            b.append(c.getWidth()).append('/').append(c.getAlpha() == 0f ? 0 : 1);
            ViewGroup.LayoutParams p = c.getLayoutParams();
            if (p instanceof LinearLayout.LayoutParams) {
                float wt = ((LinearLayout.LayoutParams) p).weight;
                if (wt > 0) {
                    b.append("w").append(wt);
                }
            }
        }
        return b.toString();
    }

    private static int widthPx() {
        int dp = PortConfig.width();
        if (dp <= 0) {
            return 0;
        }
        try {
            return Math.round(dp * Resources.getSystem().getDisplayMetrics().density);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String songTitle() {
        if (PortNowPlaying.title != null && !PortNowPlaying.title.isEmpty()) {
            return PortNowPlaying.title;
        }
        String t = PortBridge.read(PortBridge.K_W_TITLE);
        return t == null ? "" : t;
    }

    private static String songArtist() {
        if (PortNowPlaying.artist != null && !PortNowPlaying.artist.isEmpty()) {
            return PortNowPlaying.artist;
        }
        String a = PortBridge.read(PortBridge.K_W_ARTIST);
        return a == null ? "" : a;
    }

    private static long widgetPosition() {
        long pos = PortBridge.readLong(PortBridge.K_W_POS);
        long at = PortBridge.readLong(PortBridge.K_W_POS_AT);
        boolean playing = PortBridge.readLong(PortBridge.K_W_PLAYING) == 1L;
        if (pos < 0 || at <= 0) {
            return -1L;
        }
        long age = System.currentTimeMillis() - at;
        if (age < 0 || age > 15000L) {
            return -1L;
        }
        return playing ? pos + age : pos;
    }

    private static long linePosition() {
        long pos = widgetPosition();
        if (pos < 0) {
            pos = PortNowPlaying.position();
        }
        return pos;
    }

    private static String currentLine() {
        // 我们的引擎先给一句（桥接/在线都算），拿不到再走原逻辑
        String mine = IslandLyrics.bLine != null && !IslandLyrics.bLine.isEmpty()
                ? IslandLyrics.bLine : IslandLyrics.lineText;
        if (mine != null && !mine.isEmpty()) {
            return mine;
        }
        PortLrc lrc = PortNowPlaying.lrc;
        long pos = linePosition();
        if (lrc != null && pos > 0) {
            PortLrc.Line line = lrc.at(pos);
            if (line != null && line.text != null && !line.text.isEmpty()) {
                return line.text;
            }
        }
        String live = PortWidgetLrc.line();
        if (!live.isEmpty()) {
            return live;
        }
        long at = PortBridge.readLong(PortBridge.K_WLINE_STAMP);
        if (at > 0 && System.currentTimeMillis() - at < 8000L) {
            String v = PortBridge.read(PortBridge.K_WLINE);
            return v == null ? "" : v;
        }
        return "";
    }

    private static String nextLine() {
        String mineNext = IslandLyrics.bNext != null && !IslandLyrics.bNext.isEmpty()
                ? IslandLyrics.bNext : IslandLyrics.nextText;
        if (mineNext != null && !mineNext.isEmpty()) return mineNext;
        PortLrc lrc = PortNowPlaying.lrc;
        long pos = linePosition();
        if (lrc == null || pos <= 0) {
            return "";
        }
        int i = lrc.indexAt(pos);
        if (i < 0 || i + 1 >= lrc.lines.length) {
            return "";
        }
        String s = lrc.lines[i + 1].text;
        return s == null ? "" : s;
    }

    private static void tick() {
        try {
            MediaController c = controller;
            if (c != null) {
                try {
                    c.getPlaybackState();
                } catch (Throwable ignored) {
                }
            }
            boolean superLyric = SuperLyricSource.active();
            if (superLyric && PortNowPlaying.lrc == null) {
                PortLrc cached = SuperLyricSource.cachedLrc();
                if (cached != null) {
                    PortNowPlaying.lrc = cached;
                }
            }
            if (!superLyric) {
                long stamp = PortBridge.readLong(PortBridge.K_LRC_STAMP);
                long mtime = PortBridge.lrcFileTime();
                if (mtime > lrcStamp) {
                    stamp = Math.max(stamp, mtime);
                }
                if (PortNowPlaying.lrc == null || stamp > lrcStamp) {
                    String raw = PortBridge.read(PortBridge.K_LRC);
                    if (raw.isEmpty()) {
                        raw = PortBridge.readLrcFile();
                    }
                    if (!raw.isEmpty()) {
                        PortLrc l = PortWidgetLrc.parse(raw);
                        if (l != null) {
                            PortNowPlaying.lrc = l;
                            lrcStamp = stamp;
                        }
                    }
                }
            }
            refresh();
            PortLogx.flush();
        } catch (Throwable t) {
            PortLogx.e("island tick failed", t);
        }
        MAIN.postDelayed(PortHooks::tick, 500);
    }

    private static String shortOf(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 32 ? s.substring(0, 32) : s;
    }
}
