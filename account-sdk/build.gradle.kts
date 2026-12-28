import org.gradle.api.publish.maven.MavenPublication

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21"
    id("maven-publish")
}

group = "com.qahwatv"
version = "0.2.0"

android {
    namespace = "com.qahwatv.accountsdk"
    compileSdk = 35

    defaultConfig {
        minSdk = 21
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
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

    // 让 maven-publish 发布 release 变体（含 sources/javadoc 可选）
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")

    // 网络：OkHttp（稳定、体积小、无注解生成）
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // JSON：JsonObject 出现在公开 API（ApiReply.data），必须用 api 暴露给接入方
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.1")

    // 安全存储：token 用 EncryptedSharedPreferences
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // 协程：对外 suspend API
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // UI：自带登录页/悬浮菜单/弹窗
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // 广告：Google Mobile Ads（激励/插屏）
    implementation("com.google.android.gms:play-services-ads:23.6.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}

// 发布配置：POM 自动携带 implementation 依赖（runtime scope），
// 接入方只需一行 implementation("com.qahwatv:account-sdk:0.1.0")。
afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                groupId = "com.qahwatv"
                artifactId = "account-sdk"
                version = "0.2.0"

                pom {
                    name.set("Account SDK")
                    description.set("Pure Kotlin Android account SDK for short-drama apps")
                    licenses {
                        license {
                            name.set("Proprietary")
                        }
                    }
                }
            }
        }
        repositories {
            maven {
                name = "localRepo"
                // 发布到工程根目录下的 repo/，可直接整个目录交付给接入方
                url = uri("${rootProject.projectDir}/repo")
            }
        }
    }
}
