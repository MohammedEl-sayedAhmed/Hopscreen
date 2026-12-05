plugins {
    id("com.android.library")
}

android {
    namespace = "io.github.mohammedelsayedahmed.hopscreen.protocol"
    compileSdk = 34

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
