# The reader of scans is called from C++ by name.
-keep class com.googlecode.** { *; }
# Pictures in the JPEG 2000 format need a library that Documents does not bring.
-dontwarn com.gemalto.jp2.**
