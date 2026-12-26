import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "app.tessera.launcher"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.tessera.launcher"
        minSdk = 31
        targetSdk = 35
        versionCode = 3
        versionName = "1.2"
    }
    signingConfigs {
        if (signing.containsKey("storeFile")) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // "standard" asks for no special access, so phones that block such apps still install it.
    flavorDimensions += "access"
    productFlavors {
        create("standard") { dimension = "access"; buildConfigField("boolean", "FULL", "false") }
        create("full") { dimension = "access"; buildConfigField("boolean", "FULL", "true") }
    }
    buildFeatures { buildConfig = true }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.viewpager:viewpager:1.0.0")
    testImplementation("junit:junit:4.13.2")
}
