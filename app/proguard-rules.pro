# 🔒 Obfuscation (Name badalna aur security badhana)
-dontusemixedcaseclassnames  # Mixed case class names ko avoid karein
-dontpreverify  # Pre-verification ko disable karein
-optimizationpasses 5  # Code ko optimize karne ke liye 5 passes
-overloadaggressively  # Aggressively method overload karne ki strategy
-flattenpackagehierarchy  # Package hierarchy ko flatten karein
# -repackageclasses obfuscated  # Classes ko obfuscate karke repack karein (Optional, based on preference)

# 🚀 Debugging Info ko hata dein
-dontoptimize  # Optimization ko disable karein
-dontwarn android.support.**  # Android Support Library ki warnings ko hata dein
-dontwarn kotlinx.**  # Kotlinx ki warnings ko hata dein
-dontwarn kotlin.**  # Kotlin ki warnings ko hata dein

# 🔹 Native Code ko secure karein
-keepclasseswithmembers class * {
    native <methods>;  # Native methods ko secure karein
}

# 🔹 Reflection-based attacks se bachne ke liye
-keepattributes *Annotation*  # Reflection se bachne ke liye annotations ko preserve karein
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;  # Parcelable implementations ko preserve karein
}

# 🔹 ProGuard ko secure banane ke liye
-keep public class * extends android.app.Application  # Application class ko preserve karein
-keep public class * extends androidx.lifecycle.ViewModel  # ViewModel class ko preserve karein

# ✅ Retrofit aur OkHttp ko preserve karein (Backend connectivity ke liye)
-keep class retrofit2.** { *; }  # Retrofit ki classes ko preserve karein
-keep class okhttp3.** { *; }  # OkHttp ki classes ko preserve karein
-keep class okhttp3.logging.** { *; }  # OkHttp logging classes ko preserve karein

# ✅ Gson JSON parsing ko preserve karein
-keep class com.google.gson.** { *; }  # Gson ki classes ko preserve karein
-keep class com.google.gson.reflect.TypeToken { *; }  # TypeToken ko preserve karein

# ✅ Model classes ko secure karein (Data classes)
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;  # SerializedName annotations ko preserve karein
}

# ✅ Interface methods ko preserve karein (API calls ke liye)
-keep interface retrofit2.** { *; }  # Retrofit ke interface methods ko preserve karein

# ✅ Kotlin Coroutines aur Flow ko preserve karein
-keep class kotlinx.coroutines.** { *; }  # Kotlin Coroutines ko preserve karein

# ✅ JSON keys ko CamelCase mein preserve karein
-keepattributes RuntimeVisibleAnnotations  # Runtime visible annotations ko preserve karein

# 🔹 Logs ko remove karein (Production mein debugging off)
-assumenosideeffects class android.util.Log {
    public static *** d(...);  # Debug logs ko remove karein
    public static *** v(...);  # Verbose logs ko remove karein
    public static *** i(...);  # Info logs ko remove karein
    public static *** w(...);  # Warning logs ko remove karein
    public static *** e(...);  # Error logs ko remove karein
}

# ✅ Retrofit and API Classes ko preserve karein (API connections ke liye)
-keep class com.example.admin.network.ApiClient { *; }  # ApiClient ko preserve karein
-keep class com.example.admin.network.ApiInterface { *; }  # ApiInterface ko preserve karein

# ✅ Agar aapke aur bhi API classes hain to unhe bhi preserve karein
-keep class com.yourapp.network.** { *; }  # Replace with your actual package name for network classes

# Preserve your SMS service class and its methods
-keep class com.example.admin.services.SmsService { *; }

# Preserve Retrofit API interface
-keep interface com.example.admin.network.ApiClient { *; }

# Preserve data models used in Retrofit
-keep class com.example.admin.models.** { *; }

# Preserve native methods if used
-keepclasseswithmembers class * {
    native <methods>;
}

# Prevent obfuscation of important Android framework classes
-keep class android.** { *; }
-dontwarn android.**
