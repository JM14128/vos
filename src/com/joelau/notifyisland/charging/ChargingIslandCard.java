package com.joelau.notifyisland.charging;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.vos.iosbar.R;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/** Expanded charging card rendered inside the native big-card container. */
final class ChargingIslandCard {
    private static final String CHARGING_ID = "battery_charging";
    private static final int FOREGROUND = -1;
    private static final int GREEN = -9704539;
    private static final String MODULE_PACKAGE = "com.vos.iosbar";
    private static final int SECONDARY = -637534209;
    private static WeakReference<CardView> cardView = new WeakReference<>(null);
    private static Class<?> dataController, displayController, cardLoader;
    private static int dismissReason = 0;
    private static boolean installed = false;
    private static int level = -1;

    private static Method mDisplayInstance, mGetCardIsland, mDataInstance, mHandleClick;
    private static Method mLoaderInstance, mStartPendingIntent;
    private static Method mGetId, mGetLeftContent;

    private ChargingIslandCard() {}

    static void install(ClassLoader cl, com.joelau.notifyisland.ModuleMain module) throws Exception {
        Class<?> beanClass = Refl.cls(cl, "com.vivo.island.data.AtomIslandsBean");
        Class<?> capsuleClass = Refl.cls(cl, "com.vivo.island.view.CapsuleContentView");
        Refl.cls(cl, "com.vivo.island.utils.IslandUtils");
        Class<?> ambient = Refl.cls(cl, "com.vivo.island.state.IslandAmbientState");
        displayController = Refl.cls(cl, "com.vivo.island.data.AtomIslandDisplayController");
        dataController = Refl.cls(cl, "com.vivo.island.data.AtomIslandsDataController");
        cardLoader = Refl.cls(cl, "com.vivo.island.utils.BigCardLoadUtils");
        dismissReason = Refl.getInt(null, Refl.field(ambient, "REASON_CLICK_OUTSIDE"));

        mGetId = Refl.method(beanClass, "getId");
        mGetLeftContent = Refl.method(beanClass, "getLeftContent");
        mDisplayInstance = Refl.method(displayController, "getInstance");
        mGetCardIsland = Refl.method(displayController, "getCardIsland");
        mDataInstance = Refl.method(dataController, "getInstance");
        mHandleClick = Refl.method(dataController, "handleIslandClickEvent", int.class);
        mLoaderInstance = Refl.method(cardLoader, "getInstance");
        mStartPendingIntent = Refl.method(cardLoader, "startCardClickPendingIntent", android.app.PendingIntent.class);

        Method generate = Refl.method(beanClass, "generateCardView", capsuleClass);
        Method setContentView = Refl.method(capsuleClass, "setContentView", View.class);
        module.hook(generate).intercept(chain -> {
            Object bean = chain.getThisObject();
            Object capsule = chain.getArg(0);
            if (!enabledFor(bean)) return chain.proceed();
            CardView card = cardView.get();
            try {
                if (card == null || card.getParent() != capsule) card = new CardView(((View) capsule).getContext());
                card.bind(bean);
                Refl.invoke(capsule, setContentView, card);
                cardView = new WeakReference<>(card);
            } catch (Throwable t) {
                com.joelau.notifyisland.ModuleMain.logCharging("charging card content unavailable: " + t);
            }
            return null;
        });

        Method getClick = Refl.method(beanClass, "getIslandClick");
        module.hook(getClick).intercept(chain -> {
            Object result = chain.proceed();
            if (enabledFor(chain.getThisObject())) return 0;
            return result;
        });

        Class<?> islandUtils = Refl.cls(cl, "com.vivo.island.utils.IslandUtils");
        Method isClickable = Refl.method(islandUtils, "isClickable", beanClass);
        module.hook(isClickable).intercept(chain -> {
            Object result = chain.proceed();
            if (enabledFor(chain.getArg(0))) return true;
            return result;
        });

        installed = true;
    }

    private static boolean isChargingIsland(Object bean) {
        return bean != null && CHARGING_ID.equals(Refl.invoke(bean, mGetId));
    }

    private static boolean enabledFor(Object bean) {
        return installed && ChargingIsland.canExpand() && isChargingIsland(bean);
    }

    static void updateBattery(int level0, boolean chargingNow) {
        level = level0;
        CardView card = cardView.get();
        if (card != null && chargingNow && card.isAttachedToWindow()) card.refresh();
        if (!chargingNow) collapse();
    }

    static void refreshCapsuleText(final Object bean) {
        final CardView card = cardView.get();
        if (card != null && card.isAttachedToWindow() && card.isBoundTo(bean)) {
            card.post(() -> {
                if (card.isAttachedToWindow() && card.isBoundTo(bean)) card.refreshCapsuleText();
            });
        }
    }

    /** A tap on the squeezed round island opens the same card the main pill would open. */
    static void expandFromSide() {
        if (!installed || !ChargingIsland.canExpand()) return;
        try {
            Object data = Refl.invokeStatic(mDataInstance);
            Refl.invoke(data, mHandleClick, 5);
            com.joelau.notifyisland.ModuleMain.logCharging("charging card opened from the side island");
        } catch (Throwable t) {
            com.joelau.notifyisland.ModuleMain.logCharging("could not expand charging card from the side island: " + t);
        }
    }

    static void collapse() {
        CardView card = cardView.get();
        if (!installed || card == null || !card.isAttachedToWindow()) return;
        try {
            Object display = Refl.invokeStatic(mDisplayInstance);
            Object cardIsland = Refl.invoke(display, mGetCardIsland);
            if (isChargingIsland(cardIsland)) {
                Object data = Refl.invokeStatic(mDataInstance);
                Refl.invoke(data, mHandleClick, dismissReason);
            }
        } catch (Throwable t) {
            com.joelau.notifyisland.ModuleMain.logCharging("could not collapse charging card: " + t);
        }
    }

    private static void openBatteryPage(View view) {
        if (!ChargingIsland.canExpand()) return;
        try {
            Object loader = Refl.invokeStatic(mLoaderInstance);
            Refl.invoke(loader, mStartPendingIntent, ChargingDetails.openBatteryPage(view.getContext()));
        } catch (Throwable t) {
            com.joelau.notifyisland.ModuleMain.logCharging("could not launch battery settings: " + t);
        }
    }

    static final class CardView extends LinearLayout {
        private final ChargeBar bar;
        private final ImageView chargeIcon;
        private int displayedIcon;
        private Object island;
        private final TextView percent;
        private final Runnable refreshTimer;
        private final TextView remaining;
        private final TextView status;
        private final Context strings;
        private final TextView target;

        CardView(Context context) throws android.content.pm.PackageManager.NameNotFoundException {
            super(context);
            this.refreshTimer = new Runnable() {
                @Override public void run() {
                    if (CardView.this.isShown() && ChargingIsland.canExpand()) {
                        CardView.this.refresh();
                        CardView.this.postDelayed(this, 30000L);
                    }
                }
            };
            this.strings = context.createPackageContext(MODULE_PACKAGE, 0);
            setOrientation(1);
            setPadding(dp(context, 16), dp(context, 18), dp(context, 16), dp(context, 20));
            setLayoutParams(new FrameLayout.LayoutParams(-1, -2));
            setOnClickListener(v -> ChargingIslandCard.openBatteryPage(v));
            setImportantForAccessibility(1);

            LinearLayout header = new LinearLayout(context);
            header.setGravity(16);
            TextView label = label(context, 36, FOREGROUND, true);
            this.percent = label;
            header.addView(label, new LinearLayout.LayoutParams(0, -2, 1.0f));
            TextView label2 = label(context, 12, SECONDARY, false);
            this.target = label2;
            header.addView(label2);
            addView(header, new LinearLayout.LayoutParams(-1, -2));

            ChargeBar chargeBar = new ChargeBar(context);
            this.bar = chargeBar;
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, dp(context, 6));
            barParams.topMargin = dp(context, 8);
            barParams.bottomMargin = dp(context, 12);
            addView(chargeBar, barParams);

            LinearLayout footer = new LinearLayout(context);
            footer.setGravity(16);
            ImageView imageView = new ImageView(context);
            this.chargeIcon = imageView;
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            imageView.setImportantForAccessibility(2);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(context, 16), dp(context, 16));
            iconParams.setMarginEnd(dp(context, 5));
            footer.addView(imageView, iconParams);
            TextView label3 = label(context, 13, FOREGROUND, true);
            this.status = label3;
            label3.setEllipsize(TextUtils.TruncateAt.END);
            footer.addView(label3, new LinearLayout.LayoutParams(0, -2, 1.0f));
            TextView label4 = label(context, 12, SECONDARY, false);
            this.remaining = label4;
            label4.setGravity(8388613);
            footer.addView(label4);
            addView(footer, new LinearLayout.LayoutParams(-1, -2));
        }

        void bind(Object bean) {
            this.island = bean;
            refresh();
        }

        boolean isBoundTo(Object bean) {
            return this.island == bean;
        }

        void refresh() {
            ChargingDetails details = new ChargingDetails(getContext(), strings, ChargingIslandCard.level);
            this.percent.setText(details.percent);
            this.target.setText(details.target);
            this.remaining.setVisibility(details.remaining.isEmpty() ? 8 : 0);
            this.remaining.setText(details.remaining);
            refreshCapsuleText();
            this.bar.setProgress(ChargingIslandCard.level < 0 ? 0f : Math.min(1f, ChargingIslandCard.level / (float) details.limit));
        }

        void refreshCapsuleText() {
            CharSequence left = (CharSequence) Refl.invoke(this.island, mGetLeftContent);
            if (!TextUtils.equals(this.status.getText(), left)) this.status.setText(left);
            int icon = ChargingDetails.icon(ChargingDetails.isFastCharge(getResources(), left));
            if (this.displayedIcon != icon) {
                this.chargeIcon.setImageDrawable(this.strings.getDrawable(icon));
                this.displayedIcon = icon;
            }
            String targetText = this.strings.getString(R.string.charge_card_target, this.target.getText());
            StringBuilder sb = new StringBuilder(this.percent.getText());
            sb.append((char) 65292).append(targetText);
            if (!TextUtils.isEmpty(left)) { sb.append((char) 65292).append(left); }
            if (this.remaining.getVisibility() == 0) { sb.append((char) 65292).append(this.remaining.getText()); }
            setContentDescription(sb);
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            removeCallbacks(this.refreshTimer);
            if (visible) post(this.refreshTimer);
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(this.refreshTimer);
            super.onDetachedFromWindow();
        }
    }

    private static TextView label(Context context, int size, int color, boolean bold) {
        TextView textView = new TextView(context);
        textView.setTextSize(size);
        textView.setTextColor(color);
        textView.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0));
        textView.setIncludeFontPadding(false);
        textView.setSingleLine(true);
        return textView;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static final class ChargeBar extends View {
        private final Paint paint;
        private float phase;
        private float progress;
        private final ValueAnimator sweep;

        ChargeBar(Context context) {
            super(context);
            this.paint = new Paint(1);
            ValueAnimator ofFloat = ValueAnimator.ofFloat(0f, 1f);
            this.sweep = ofFloat;
            ofFloat.setDuration(1900L);
            ofFloat.setRepeatCount(-1);
            ofFloat.setInterpolator(new LinearInterpolator());
            ofFloat.addUpdateListener(animator -> {
                this.phase = (Float) animator.getAnimatedValue();
                invalidate();
            });
            setImportantForAccessibility(2);
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            if (visible && ValueAnimator.areAnimatorsEnabled()) this.sweep.start();
            else this.sweep.cancel();
        }

        @Override protected void onDetachedFromWindow() {
            this.sweep.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            float radius = height / 2f;
            this.paint.setColor(1090519039);
            canvas.drawRoundRect(0, 0, width, height, radius, radius, this.paint);
            float filled = width * this.progress;
            if (filled <= 0) return;
            float wave = width * 0.23f;
            float center = this.phase * (filled + wave) - wave;
            this.paint.setColor(GREEN);
            if (wave > 0 && this.sweep.isRunning()) {
                this.paint.setShader(new LinearGradient(center, 0, center + wave, 0,
                        new int[]{GREEN, -3604518, GREEN}, (float[]) null, Shader.TileMode.CLAMP));
            }
            canvas.drawRoundRect(0, 0, filled, height, radius, radius, this.paint);
            this.paint.setShader(null);
        }
    }
}
