# Nepal Tip-to-Toe ProGuard / R8 Keep Rules
-keep class org.maplibre.android.** { *; }
-keep class org.maplibre.geojson.** { *; }
-dontwarn org.maplibre.**
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class np.org.nepaltiptotoe.data.model.** { *; }
-keep class np.org.nepaltiptotoe.data.db.** { *; }
-keep class np.org.nepaltiptotoe.geo.** { *; }
