plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
//    id("activityGuard")
}


//actGuard {
//    //是否开启
//    isEnable = true
//    //不需要混淆的类
//    whiteClassList = hashSetOf(
//        "com.activityGuard.model.Bean",
//    )
//    //额外需要混淆的类
//    otherClassList = hashSetOf(
////        "com.activityGuard.*",
//        "com.activityGuard.vm.*",
//        )
//    //需要修改包名的类
//    changePackageList = hashSetOf(
//        "com.activityGuard.vm.*",
//    )
//    //类名混淆字符串
//     classNameCharPool = "abcdefghijklmnopqrstuvwxyz0123456789"
//
//    //包名混淆字符串
//     dirNameCharPool = "abcdefghijklmnopqrstuvwxyz"
//
//}

//actGuard {
//    //是否开启
//    isEnable = true
//}

android {

    splits {
        density {
            this.isEnable = true
            reset()
            include("hdpi", "xhdpi")

        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("../apk.jks")
            storePassword = "123456789"
            keyAlias = "name"
            keyPassword = "123456789"
        }
    }
    namespace = "com.activityGuard.confuseapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.activityGuard.confuseapp"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }


    buildTypes {
        release {
            isShrinkResources = false
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }
    flavorDimensions += "version"
    productFlavors {
        create("demo") {
            dimension = "version"
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
        }
        create("full") {
            dimension = "version"
            applicationIdSuffix = ".full"
            versionNameSuffix = "-full"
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
        compose = true
        dataBinding = true
    }
//    packaging {
//        resources {
//            excludes += "/META-INF/{AL2.0,LGPL2.1}"
//        }
//    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)


    implementation(project(":model1"))

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)


}
