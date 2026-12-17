plugins { id("com.android.application") }
android {
    namespace = "com.example.keyboard.receiver"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.keyboard.receiver"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "content-test-fixture"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies { implementation("androidx.core:core:1.17.0") }
