package com.vos.iosbar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 岛模板注入（思路来自 Origin AtomicLyric，GPL-3.0）：
 * 钩 AtomMainIslandLeft/RightTemplate 的 onFinishInflate + updateView，
 * 在模板里插一行自绘歌词，并用 DisplayCutout / mCenterCutout 给摄像头让位。
 */
final class IslandTemplate {
    IslandTemplate() {}

    static void install(XposedModule m, ClassLoader cl) {
        hook(m, cl, "com.vivo.island.template.AtomMainIslandLeftTemplate", true);
        hook(m, cl, "com.vivo.island.template.AtomMainIslandRightTemplate", false);
    }

    private static void hook(XposedModule m, ClassLoader cl, String cls, boolean left) {
        try {
            Class<?> tpl = Class.forName(cls, false, cl);
            Method fi = tpl.getDeclaredMethod("onFinishInflate");
            m.hook(fi).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object r = chain.proceed();
                inject(chain.getThisObject(), left);
                return r;
            });
        } catch (Throwable t) {
            IslandGlass.note("template inflate hook absent " + cls + " " + t);
        }
        try {
            Class<?> tpl = Class.forName(cls, false, cl);
            Method uv = null;
            for (Method x : tpl.getDeclaredMethods()) {
                if (x.getName().equals("updateView") && x.getParameterCount() == 1) {
                    uv = x;
                    break;
                }
            }
            if (uv == null) return;
            Method f = uv;
            m.hook(f).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object r = chain.proceed();
                inject(chain.getThisObject(), left);
                return r;
            });
        } catch (Throwable t) {
            IslandGlass.note("template update hook absent " + cls + " " + t);
        }
    }

    private static void inject(Object self, boolean left) {
        try {
            if (!(self instanceof LinearLayout)) return;
            LinearLayout g = (LinearLayout) self;
            Slot slot = findSlot(g);
            if (slot != null) slot.attach(g);
            if (slot == null) {
                slot = new Slot(g.getContext(), left);
                slot.setTag("vos-lyric-slot");
                slot.attach(g);
                g.addView(slot);
                IslandGlass.note("lyric slot added " + (left ? "left" : "right"));
            }
            applyMargins(g, slot, left);
            hideWave(g);
        } catch (Throwable t) {
            IslandGlass.note("lyric slot failed: " + t);
        }
    }

    private static Slot findSlot(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof Slot) return (Slot) c;
        }
        return null;
    }

    private static void hideWave(ViewGroup g) {
        boolean hide = Conf.flag("island_tpl_wave", false);
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            String n = c.getClass().getName();
            if (!(n.endsWith("IslandMusicWaveView") || n.endsWith("MusicWaveView"))) continue;
            int want = hide ? View.INVISIBLE : View.VISIBLE;
            if (c.getVisibility() != want) c.setVisibility(want);
        }
    }

    private static void applyMargins(LinearLayout g, Slot slot, boolean left) {
        int lm = IslandGlass.dp(g, 2 + Conf.number("island_tpl_inset_l", 0, 0, 20));
        int rm = IslandGlass.dp(g, 2 + Conf.number("island_tpl_inset_r", 0, 0, 20));
        try {
            int[] loc = new int[2];
            g.getLocationOnScreen(loc);
            int gLeft = loc[0];
            int gRight = loc[0] + g.getWidth();
            int holeLeft = 0, holeRight = 0;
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
                int cx = holeRight > holeLeft ? (holeLeft + holeRight) / 2
                        : g.getResources().getDisplayMetrics().widthPixels / 2;
                int sqLeft = cx - cut / 2;
                int sqRight = cx + cut / 2;
                if (holeLeft > 0) sqLeft = Math.min(sqLeft, holeLeft);
                if (holeRight > holeLeft) sqRight = Math.max(sqRight, holeRight);
                if (left) rm = Math.max(rm, gRight - sqLeft + IslandGlass.dp(g, 2));
                else lm = Math.max(lm, sqRight - gLeft + IslandGlass.dp(g, 2));
            }
        } catch (Throwable ignored) {
        }
        if (!left) {
            lm += IslandGlass.dp(g, Conf.number("island_tpl_first_dp", 0, 0, 120));
        }
        ViewGroup.LayoutParams p = slot.getLayoutParams();
        if (!(p instanceof LinearLayout.LayoutParams)) {
            p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) p;
        lp.leftMargin = lm;
        lp.rightMargin = rm;
        // 用 wrap_content：没有歌词时宽度为 0，系统胶囊才会保持原来的长度
        int avail = Math.max(0, g.getWidth() - lm - rm);
        slot.setAvail(avail);
        try {
            g.setClipChildren(true);
            g.setClipToPadding(true);
            slot.setClipChildren(true);
            slot.setClipToPadding(true);
        } catch (Throwable ignored) {
        }
        lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
        slot.setLayoutParams(lp);
    }

    private static int centerCutout(View v) {
        try {
            Field f = null;
            Class<?> c = v.getClass();
            while (c != null && f == null) {
                try {
                    f = c.getDeclaredField("mCenterCutout");
                } catch (Throwable ignored) {
                }
                c = c.getSuperclass();
            }
            if (f == null) return 0;
            f.setAccessible(true);
            Object o = f.get(v);
            return o instanceof Integer ? (Integer) o : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 双行歌词行：上=当前句（可逐字），下=下一句；超出宽度用位移动画滚动。 */
    static final class Slot extends android.widget.LinearLayout {
        private final boolean left;
        private final android.widget.TextView top;
        private final android.widget.TextView bottom;
        private LinearLayout parent;
        private int availW;

        void setAvail(int w) { availW = w; }
        private long lastLog, lastApply;
        private String shownTop = "", shownBot = "";
        private android.animation.ObjectAnimator scroll;
        private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());

        void attach(LinearLayout p) { this.parent = p; }

        Slot(Context c, boolean left) {
            super(c);
            this.left = left;
            setOrientation(VERTICAL);
            setGravity(android.view.Gravity.CENTER_VERTICAL);
            top = make();
            bottom = make();
            addView(top, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 0, 1f));
            addView(bottom, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, 0, 1f));
            bottom.setVisibility(GONE);
            h.post(poll);
        }

        private android.widget.TextView make() {
            android.widget.TextView t = new android.widget.TextView(getContext());
            t.setSingleLine(true);
            t.setIncludeFontPadding(false);
            t.setEllipsize(null);
            return t;
        }

        private String line() {
            String b = IslandLyrics.bLine;
            return b != null && !b.isEmpty() ? b : IslandLyrics.lineText;
        }

        private String next() {
            String b = IslandLyrics.bNext;
            return b != null && !b.isEmpty() ? b : IslandLyrics.nextText;
        }

        /** 0 空 · 1 标题 · 2 歌手 · 3 专辑 · 4 标题-歌手 · 5 标题+歌手 · 6 标题+歌手·专辑 · 7 歌词(+下一句) */
        private String[] lines(int mode, String title, String artist, String line, String next) {
            switch (mode) {
                case 1: return new String[]{title, ""};
                case 2: return new String[]{artist, ""};
                case 3: return new String[]{"", ""};
                case 4: return new String[]{join(title, artist, " - "), ""};
                case 5: return new String[]{title, artist};
                case 6: return new String[]{title, join(artist, "", " - ")};
                case 7: return new String[]{line, next};
                default: return new String[]{"", ""};
            }
        }

        private static String join(String a, String b, String sep) {
            if (a == null) a = "";
            if (b == null) b = "";
            if (a.isEmpty()) return b;
            if (b.isEmpty()) return a;
            return a + sep + b;
        }

        private void style(android.widget.TextView t, float sizeDp) {
            float d = getResources().getDisplayMetrics().density;
            int weight = Conf.number("island_tpl_weight", 1, 0, 2);
            int style = (weight == 0 ? android.graphics.Typeface.NORMAL : android.graphics.Typeface.BOLD)
                    | (Conf.flag("island_tpl_italic", false) ? android.graphics.Typeface.ITALIC
                    : android.graphics.Typeface.NORMAL);
            t.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, style));
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, sizeDp);
            int mode = Conf.number("island_tpl_color", 0, 0, 2);
            int base;
            if (mode == 1) base = 0xFFD0D0D0;
            else if (mode == 2) base = 0xFFFFFFFF;
            else base = IslandGlass.lightBackground() ? 0xFF0B0B0C : 0xFFFFFFFF;
            int alpha = Math.round(255f * Conf.number("island_tpl_alpha", 100, 40, 100) / 100f);
            t.setTextColor((base & 0x00FFFFFF) | (alpha << 24));
            t.setTextScaleX(Conf.flag("island_tpl_narrow", false) ? 0.94f : 1f);
        }

        private static CharSequence karaoke(String text, float ratio, int base) {
            if (ratio < 0f || ratio >= 1f || text.isEmpty()) return text;
            int n = Math.round(text.length() * Math.max(0f, Math.min(1f, ratio)));
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(text);
            if (n > 0) {
                b.setSpan(new android.text.style.ForegroundColorSpan(base), 0, n,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (n < text.length()) {
                int dim = (base & 0x00FFFFFF) | 0x59000000;
                b.setSpan(new android.text.style.ForegroundColorSpan(dim), n, text.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return b;
        }

        private final Runnable poll = new Runnable() {
            @Override public void run() {
                refresh();
                h.postDelayed(this, 300);
            }
        };

        private void refresh() {
            Conf.refresh();
            boolean on = Conf.flag("island_tpl_show", true);
            String title = IslandLyrics.titleText == null ? "" : IslandLyrics.titleText;
            String artist = IslandLyrics.artistText == null ? "" : IslandLyrics.artistText;
            String l = on ? line() : "";
            String n = on ? next() : "";
            String lMode = Conf.get("island_tpl_left", "title");
            String rMode = Conf.get("island_tpl_right", "lyric");
            int lm = Conf.number("island_tpl_left_mode", 1, 0, 7);
            int rm = Conf.number("island_tpl_right_mode", 7, 0, 7);
            String[] pair = lines(left ? lm : rm, title, artist, l, n);
            String t = pair[0];
            String b = pair[1];
            if (!Conf.flag("island_tpl_next", false) && !left) b = "";
            if (t == null) t = "";
            if (b == null) b = "";

            if (t.isEmpty() && b.isEmpty()) {
                if (getVisibility() != GONE) setVisibility(GONE);
            } else {
                if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
                float size = Conf.number("island_tpl_size", 12, 9, 20);
                style(top, size);
                style(bottom, size * Conf.number("island_tpl_scale", 80, 50, 100) / 100f);
                int base = top.getCurrentTextColor();
                boolean kara = Conf.flag("island_tpl_karaoke", false) && !left;
                CharSequence tc = kara
                        ? karaoke(t, IslandLyrics.ratioText, base) : t;
                if (!t.equals(shownTop)) {
                    shownTop = t;
                    top.setText(tc);
                    animateIn(top);
                } else if (kara && top.length() > 0) {
                    top.setText(tc);
                }
                if (b.isEmpty()) {
                    bottom.setVisibility(GONE);
                } else {
                    bottom.setVisibility(VISIBLE);
                    if (!b.equals(shownBot)) {
                        shownBot = b;
                        bottom.setText(b);
                    }
                }
                startScroll();
            }
            if (parent != null && android.os.SystemClock.uptimeMillis() - lastApply > 1000) {
                lastApply = android.os.SystemClock.uptimeMillis();
                try {
                    applyMargins(parent, Slot.this, left);
                    hideWave(parent);
                } catch (Throwable ignored) {
                }
            }
        }

        /** 换句动画：按设置做淡入/上移。 */
        private void animateIn(android.view.View v) {
            int anim = Conf.number("island_tpl_anim", 1, 0, 2);
            if (anim == 0) return;
            float d = getResources().getDisplayMetrics().density;
            v.setAlpha(0f);
            if (anim == 2) v.setTranslationY(4f * d);
            v.animate().alpha(1f).translationY(0f)
                    .setDuration(Conf.number("island_tpl_anim_ms", 180, 60, 600))
                    .start();
        }

        /** 太长就按设定速度来回滚；不动系统 TextView 的跑马灯。 */
        private void startScroll() {
            if (scroll != null && scroll.isRunning()) return;
            if (top.getWidth() == 0) return;
            float textW = top.getPaint().measureText(shownTop);
            float box = getWidth();
            float over = textW - box;
            if (over <= 4f) return;
            if (!Conf.flag("island_tpl_scroll", false)) return;
            float speed = 40f;
            int delay = Conf.number("island_tpl_delay", 300, 0, 2000);
            long dur = (long) (over / (speed * getResources().getDisplayMetrics().density) * 1000f);
            scroll = android.animation.ObjectAnimator.ofFloat(top, "translationX", 0f, -over);
            scroll.setDuration(Math.max(600, dur));
            scroll.setStartDelay(delay);
            scroll.setInterpolator(new android.view.animation.LinearInterpolator());
            boolean loop = false;
            boolean stopEnd = true;
            int gap = 0;
            if (loop) {
                scroll.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                scroll.setRepeatMode(android.animation.ValueAnimator.RESTART);
            } else if (!stopEnd && gap > 0) {
                final android.widget.TextView target = top;
                final float travel = over;
                final long durMs = Math.max(600, dur);
                scroll.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(android.animation.Animator a) {
                        target.postDelayed(() -> {
                            target.setTranslationX(0f);
                            startScroll();
                        }, gap);
                    }
                });
            }
            scroll.start();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int parentW = parent == null ? 0 : parent.getWidth();
            int cap = Math.round(Conf.number("island_tpl_maxw", 150, 60, 260)
                    * getResources().getDisplayMetrics().density);
            if (availW > 0) cap = Math.min(cap, availW);
            if (parentW > 0) cap = Math.min(cap, parentW);
            boolean any = getVisibility() == VISIBLE;
            int w = 0;
            if (any) {
                // 宽度贴着文字走：短句不会顶出一块空胶囊
                String t = top.getText() == null ? "" : top.getText().toString();
                String b = bottom.getVisibility() == VISIBLE && bottom.getText() != null
                        ? bottom.getText().toString() : "";
                float tw = Math.max(top.getPaint().measureText(t), bottom.getPaint().measureText(b));
                w = (int) Math.ceil(tw + 6f * getResources().getDisplayMetrics().density);
                w = Math.min(w, cap);
            }
            int h = View.MeasureSpec.getSize(hSpec);
            if (h <= 0) h = Math.round(34f * getResources().getDisplayMetrics().density);
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        }
}}
