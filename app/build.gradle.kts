plugins { id("com.android.application") }
android {
    namespace = "com.motoairbag.fastlockaccelerazione"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.motoairbag.fastlockaccelerazione"
        minSdk = 26
        targetSdk = 32
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
