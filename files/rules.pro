# Shizuku starts this by its name.
-keep class org.yiuos.files.HandService { <init>(); }
# Pictures in the JPEG 2000 format need a library that Files does not bring.
-dontwarn com.gemalto.jp2.**
