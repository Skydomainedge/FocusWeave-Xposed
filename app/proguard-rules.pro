# Modern entry loaded by name from META-INF/xposed/java_init.list.
# Keep only production hook/policy classes; FocusTelemetry (release stub) must be stripped by R8.
-keep class io.github.skydomainedge.focusweave.hook.FocusModule { public <init>(); *; }
-keep class io.github.skydomainedge.focusweave.hook.FocusModule$* { *; }
-keep class io.github.skydomainedge.focusweave.hook.FocusAccess { *; }
-keep class io.github.skydomainedge.focusweave.hook.PolicyRuntime { *; }
-keep class io.github.skydomainedge.focusweave.hook.PolicyRuntime$* { *; }
-keep class io.github.skydomainedge.focusweave.hook.FinalDiagnostics { *; }
-keep class io.github.skydomainedge.focusweave.hook.FinalDiagnostics$* { *; }
-keep class io.github.skydomainedge.focusweave.policy.** { *; }
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
