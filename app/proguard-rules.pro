-keep class com.directgames.play.Screen { *; }
-keep class com.github.luben.zstd.** { *; }
-dontobfuscate
-keep class com.winlator.star.inputcontrols.BannerinWriter { *; }
# Called by name from Rust and from a page.
-keep class com.directgames.stores.Engine { *; }
-keep class com.directgames.stores.Engine$Door { *; }
# Their names are looked up from C.
-keep class com.winlator.star.widget.gpu.** { *; }
-keep class com.winlator.star.widget.MaliGpuCounters { *; }
# Run on its own before an install (docs: nothing may delete through a link).
-keep class com.directgames.core.WipeCheck { *; }
-keep class com.directgames.core.MacSpeed { *; }
-keep class com.directgames.core.Wipe { *; }
# WebRTC's part in C looks them up by name.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
# Machlator's library finds them by name.
-keep class com.K1rAQu.Machlator.MachlatorJni { *; }
-keep class com.K1rAQu.Machlator.SteamHostJni { *; }
-keep class com.K1rAQu.Machlator.HostNet { *; }
-keep class com.K1rAQu.Machlator.HostNet$* { *; }
-keep class com.K1rAQu.Machlator.HostTls { *; }
-keep class com.K1rAQu.Machlator.HostTls$* { *; }
