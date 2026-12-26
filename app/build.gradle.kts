import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    // 源码 package 保持 com.engcamera；applicationId 用旧包名 com.sy.camera 才能覆盖安装。
    // 两者不可同时设为 com.sy.camera，否则 Manifest 相对类名会解析到不存在的 com.sy.camera.EngCameraApp。
    // 测试共存版：./gradlew assembleRelease -Pcoexist=true（独立包名、独立应用名、独立数据目录，
    // 与手机上已安装的原版 com.sy.camera 同时存在，不会覆盖原版）。
    val coexist = findProperty("coexist")?.toString() == "true"
    namespace = "com.engcamera"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = if (coexist) "com.sy.camera.test" else "com.sy.camera"
        minSdk = 24
        targetSdk = 36
        versionCode = 107
        versionName = if (coexist) "1.0.7-test" else "1.0.7"
        manifestPlaceholders["appLabel"] =
            if (coexist) "工程水印相机·测试版" else "@string/app_name"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 签名：优先 app/keystore.properties，兼容旧项目的 root local.properties（均不入库）。
    // 沿用旧签名 certificate 才能保证后台发布时直接覆盖安装旧版 com.sy.camera。
    val keystoreProps = Properties().apply {
        val f = file("keystore.properties")
        if (f.exists()) f.inputStream().use { this.load(it) }
    }
    val localProps = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) f.inputStream().use { this.load(it) }
    }
    val releaseStoreFile: String? = when {
        keystoreProps.getProperty("storeFile").orEmpty().isNotBlank() ->
            "app/" + keystoreProps.getProperty("storeFile")
        localProps.getProperty("KEYSTORE_PATH").orEmpty().isNotBlank() ->
            localProps.getProperty("KEYSTORE_PATH")
        else -> null
    }
    val releaseStorePassword = keystoreProps.getProperty("storePassword")
        ?: localProps.getProperty("KEYSTORE_PASSWORD")
    val releaseKeyAlias = keystoreProps.getProperty("keyAlias")
        ?: localProps.getProperty("KEY_ALIAS")
    val releaseKeyPassword = keystoreProps.getProperty("keyPassword")
        ?: localProps.getProperty("KEY_PASSWORD")
    val hasReleaseSigning = releaseStoreFile != null && !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    // 相机与录像（OverlayEffect 需 camera-video 1.4+）
    val camerax = "1.6.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("androidx.camera:camera-effects:$camerax")

    // 导航二维码离线编码
    implementation("com.google.zxing:core:3.5.4")
    // 定位
    implementation("com.google.android.gms:play-services-location:21.4.0")

    // 视频水印后处理合成（录像结束后离线转码烧入）
    val media3 = "1.11.1"
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")

    // 持久化
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    // 相册缩略图加载
    implementation("io.coil-kt:coil-compose:2.7.0")
    // 液态玻璃效果（MIT，github.com/QmDeve/AndroidLiquidGlassView）：预览用其 LiquidGlassView 实时渲染，
    // 成片烧录用同款 AGSL 着色器的 CPU 移植（WatermarkRenderer.renderGlassCard）保证所见即所得
    implementation("com.qmdeve.liquidglass:core:1.1.0")

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
