plugins {
    id("com.android.application")
    id("kotlin-android")
    kotlin("kapt")
    id("kotlin-parcelize")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.sbdev.example.mywishlist"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sbdev.example.mywishlist"
        minSdk = 21
        targetSdk = 34
        versionCode = 6
        versionName = "1.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        viewBinding = true
    }
}

dependencies {

//    def room_version = "2.6.1"
//    def lifecycle_version = "2.8.3"
//    def kodein_version = "6.4.0"

    implementation(libs.kotlin.stdlib)
    implementation(libs.androidx.coreKtx)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso)

    implementation(libs.androidx.appCompat)
    implementation(libs.google.material)
    implementation(libs.androidx.constraintLayout)
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.recyclerview)

    implementation(libs.androidx.room.runtime)
    kapt(libs.androidx.room.compiler)
    implementation(libs.androidx.room.ktx)
//    androidTestImplementation "androidx.room:room-testing:$room_version"

//    implementation "androidx.lifecycle:lifecycle-extensions:$lifecycle_version"
    implementation(libs.lifecycle.livedata)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.common)
    implementation(libs.lifecycle.runtime)

    implementation(libs.kotlin.coroutines)
    implementation(libs.kotlin.coroutines.android)

    implementation(libs.jsoup)
//    implementation 'io.github.ponnamkarthik:richlinkpreview:1.0.9'
    implementation(project(":richlinkpreview"))

    implementation(libs.bumptech.glide)

    //Dagger - Hilt
    implementation(libs.hilt.android)
    kapt(libs.hilt.android.compiler)
//    implementation "androidx.hilt:hilt-lifecycle-viewmodel:1.0.0-alpha03"
    kapt(libs.androidx.hilt.compiler)

}