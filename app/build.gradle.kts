plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 릴리스 서명 키는 저장소에 넣지 않는다. GitHub Actions가 Secrets에서 꺼내 환경 변수로 넘겨준다.
val releaseKeystore: String? = System.getenv("CG_KEYSTORE")

android {
    namespace = "com.example.camguard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.camguard"
        minSdk = 29
        targetSdk = 35
        versionCode = 10
        versionName = "1.0"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("CG_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CG_KEY_ALIAS")
                keyPassword = System.getenv("CG_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 서명 키가 없으면 설치 가능한 디버그 키로 서명 (업데이트 때 서명이 바뀔 수 있음 → README 참고)
            signingConfig = if (releaseKeystore != null) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        // 경고성 lint 때문에 릴리스 빌드가 멈추지 않게 한다
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}
