plugins {
    id("com.android.application")
}

android {
    namespace = "com.scooterdiagnostic"
    compileSdk = 35
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "com.scooterdiagnostic"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
}
