# Everything extensions use, whole and under its own name. Without allowoptimization, unlike in Mihon: it lets R8 make
# functions final that nothing in the app overrides, and an extension that does override one then can't be loaded.
-keepattributes Signature
# Some extensions reach for private fields too, by name, and Mihon itself renames nothing.
-keep class eu.kanade.tachiyomi.** { *; }
-keep class mihon.core.common.extensions.** { public protected *; }
-keep class tachiyomi.core.common.** { public protected *; }
-keep,allowshrinking class * extends uy.kohesive.injekt.api.FullTypeReference
-keep class androidx.preference.** { public protected *; }
-keep class kotlin.** { public protected *; }
-keep class kotlinx.coroutines.** { public protected *; }
-keep class kotlinx.serialization.** { public protected *; }
-keep class kotlinx.datetime.** { public protected *; }
-keep class okhttp3.** { public protected *; }
-keep class okio.** { public protected *; }
-keep class com.squareup.zstd.** { public protected *; }
-keep class org.jsoup.** { public protected *; }
-keep class rx.** { public protected *; }
-keep class app.cash.quickjs.** { public protected *; }
-keep class uy.kohesive.injekt.** { public protected *; }
-keep class nl.adaptivity.xmlutil.** { public protected *; }
-keepclassmembernames class mihon.core.common.extensions.**,tachiyomi.core.common.**,androidx.preference.**,kotlin.**,kotlinx.coroutines.**,kotlinx.serialization.**,kotlinx.datetime.**,okhttp3.**,okio.**,com.squareup.zstd.**,org.jsoup.**,rx.**,app.cash.quickjs.**,uy.kohesive.injekt.**,nl.adaptivity.xmlutil.** { *; }
-dontwarn nl.adaptivity.xmlutil.**

# RxJava 1 finds these by name.
-dontwarn sun.misc.**
-keepclassmembers class rx.internal.util.unsafe.*ArrayQueue*Field* { long producerIndex; long consumerIndex; }
-keepclassmembers class rx.internal.util.unsafe.BaseLinkedQueueProducerNodeRef { rx.internal.util.atomic.LinkedQueueNode producerNode; }
-keepclassmembers class rx.internal.util.unsafe.BaseLinkedQueueConsumerNodeRef { rx.internal.util.atomic.LinkedQueueNode consumerNode; }
