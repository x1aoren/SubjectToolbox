# 学科工具箱 · R8 规则
#
# release 从 1.1.0 起就开着 R8（isMinifyEnabled / isShrinkResources 均为 true）。
# 这行注释以前写着「当前 release 未开启混淆」，是漏改的——照它推断会漏掉下面这些真实依赖。
#
# 本来就不需要保留的：
# - 工具 Provider 由编译期列表直接引用，不靠反射
# - 内容解析使用 org.json，无反射
#
# 需要显式保留的只有一处：交互图的 JS 桥（DiagramGallery.DiagramBridge）。
# WebView 用 `addJavascriptInterface` 注册对象，再按**方法名字符串**从页面里调用，
# R8 看不到这个调用点。默认规则集里确实包含 `@android.webkit.JavascriptInterface <methods>`，
# 但一旦换规则集就会静默失效，表现是页面永远不通知 ready、加载遮罩一直盖着、
# 25 秒后报「没能打开」——这类问题在 release 包上很难查，所以这里钉死。

-keepattributes *Annotation*
-keepattributes JavascriptInterface

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# 桥本身也保留：类名/方法名都不能改，字段也不能优化掉
-keep class cn.stb.core.designsystem.DiagramBridge { *; }
-keep class cn.stb.feature.jiangshan.JiangshanBridge { *; }
