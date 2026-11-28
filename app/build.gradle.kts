plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.glumon"
    compileSdk = 36

    flavorDimensions += "app"

    defaultConfig {
        // Matches the phone companion app (c:\Rich\glumon) so Wear OS Data Layer APIs can communicate.
        applicationId = "com.example.glumon"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    productFlavors {
        create("dev") {
            dimension = "app"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            manifestPlaceholders["appName"] = "GluMon Dev"
            buildConfigField("String", "appFlavor", "\"dev\"")
        }
        create("prod") {
            dimension = "app"
            applicationIdSuffix = ""
            manifestPlaceholders["appName"] = "GluMon"
            buildConfigField("String", "appFlavor", "\"prod\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)

    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.ui.tooling)
    implementation(libs.wear)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.expression)
    implementation(libs.guava)

    implementation(libs.activity.compose)
    implementation(libs.core.splashscreen)
    implementation(libs.play.services.wearable)

    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
