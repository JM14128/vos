-keep class com.vos.iosbar.** { *; }
-keep class io.github.libxposed.** { *; }
-dontwarn io.github.libxposed.**

# 通知岛（Apache-2.0，com.joelau.notifyisland）：类名/清单引用多，整体保留
-keep class com.joelau.notifyisland.** { *; }
-dontwarn io.github.libxposed.annotation.**
# 入口类由 keep 保证不改名；万一以后允许混淆，让 java_init.list 跟着改写
-adaptresourcefilecontents META-INF/xposed/java_init.list
