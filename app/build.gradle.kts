plugins { id("com.android.application") }
android {
    namespace = "com.motoairbag.fastlockaccelerazione"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.motoairbag.fastlockaccelerazione"
        minSdk = 26
        targetSdk = 32
        versionCode = 2
        versionName = "1.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
