// Top-level build file
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.google.gms.google.services) apply false
    alias(libs.plugins.google.firebase.crashlytics) apply false
    // Agar kapt/compose plugin aliases ho to unko bhi yahin apply false kar sakte ho:
    // alias(libs.plugins.kotlin.kapt) apply false
    // alias(libs.plugins.kotlin.compose) apply false
}
