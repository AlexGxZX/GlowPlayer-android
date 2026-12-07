# jaudiotagger: настольные классы (картинки, Swing) на Android не нужны.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
-dontwarn java.beans.**
-dontwarn javax.annotation.**
-dontwarn org.jcodec.**
-keep class org.jaudiotagger.** { *; }
# Chromecast: класс настроек указан в манифесте строкой — R8 его не видит.
-keep class com.glow.player.cast.CastOptions { *; }
