-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
# The model engine is native code that looks these classes up by name
-keep class com.google.ai.edge.litertlm.** { *; }
