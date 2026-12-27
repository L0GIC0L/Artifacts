# Only for the test on a watch: what the test itself calls has to stay. The libraries behind it are shrunk as always.
-dontobfuscate
-keep class io.github.l0gic0l.artifacts.watch.** { *; }
-keep class io.github.l0gic0l.artifacts.install.** { *; }
-keep class io.github.l0gic0l.artifacts.data.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.tracing.** { *; }
-dontwarn **
# The test and what runs it.
-keep class **Test { *; }
-keep class org.junit.** { *; }
-keep class junit.** { *; }
-keep class androidx.test.** { *; }
