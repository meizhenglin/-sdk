pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // 本地发布的 SDK 仓库；接入方换成自己的 Maven 私服地址即可
        maven { url = uri("${rootDir}/repo") }
    }
}

rootProject.name = "AccountSdkNative"
include(":account-sdk")
include(":demoapp")
