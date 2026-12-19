package com.vos.iosbar;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 全局唯一的 LSPosed 服务注册点。
 *
 * <p>框架的 {@link XposedServiceHelper} 只有一个监听器槽：再次
 * {@code registerListener} 会覆盖上一个监听器（并把缓存的 service 重放给新监听器），
 * 不是多播。因此本模块的 app 进程只允许在这里调用一次 {@code registerListener}，
 * 所有需要 service 的组件（我们的设置页、通知岛设置页等）都通过本类加/删监听器。</p>
 *
 * <p>{@link #add(Listener)} 会立刻用当前 service 回放一次（可能为 null），
 * 等价于原来 {@code registerListener} 的“缓存重放”语义；service 死亡时回调 null。</p>
 */
public final class ServiceHub {
    public interface Listener {
        void changed(XposedService s);
    }

    private static final Set<Listener> LISTENERS = ConcurrentHashMap.newKeySet();
    private static volatile XposedService service;
    private static volatile boolean registered;

    private ServiceHub() {
    }

    /** 注册监听器并立即回放当前 service（可能为 null）。重复 add 同一个实例只会保留一份。 */
    public static void add(Listener l) {
        if (l == null) {
            return;
        }
        ensureRegistered();
        LISTENERS.add(l);
        l.changed(service);
    }

    public static void remove(Listener l) {
        if (l != null) {
            LISTENERS.remove(l);
        }
    }

    /** 当前绑定的 LSPosed service；未连接时为 null。 */
    public static XposedService current() {
        return service;
    }

    private static synchronized void ensureRegistered() {
        if (registered) {
            return;
        }
        registered = true;
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override public void onServiceBind(XposedService s) {
                    service = s;
                    dispatch(s);
                }

                @Override public void onServiceDied(XposedService s) {
                    service = null;
                    dispatch(null);
                }
            });
        } catch (Throwable t) {
            // 允许下次 add 再试
            registered = false;
        }
    }

    private static void dispatch(XposedService s) {
        for (Listener l : LISTENERS) {
            try {
                l.changed(s);
            } catch (Throwable ignored) {
            }
        }
    }
}
