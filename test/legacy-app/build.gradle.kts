plugins { id("com.android.application") }
android {
    namespace = "com.example.keyboard"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.keyboard"
        minSdk = 24
        targetSdk = 36
        versionCode = 3
        versionName = "legacy-test-fixture"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
