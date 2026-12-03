# Modern entry loaded by name from META-INF/xposed/java_init.list.
-keep class io.github.focusweave.hook.FocusModule { public <init>(); *; }
-keep class io.github.focusweave.hook.** { *; }
-keep class io.github.focusweave.policy.** { *; }
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
