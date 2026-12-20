# Xposed 模块入口类由 java_init.list 以字符串形式反射加载，必须保留。
-keep class io.github.haperwu.appstartconfirm.entry.AppStartConfirmModule { *; }

# libxposed API
-keep class io.github.libxposed.api.** { *; }
-dontwarn io.github.libxposed.**
