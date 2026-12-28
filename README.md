# Qahwa Account SDK（Android 原生 · 门面版）

对标 Web 安全版 `QahwaSDK` 的 API 形态，纯 Kotlin 原生实现，零 Flutter 依赖。

- 对外只暴露简单契约：登录返回 `{userId, token}`，第三方拿 token 去自己后端校验。
- 第三方只传 `appId/appKey`；端点/广告位等内部实现不暴露。保留可配置直连地址（`apiBaseUrl`）。
- 不做签名（按当前决策）。
- 默认自带登录页 + 悬浮菜单，可通过 `uiProvider` 整体替换。
- 覆盖：登录（游客/邮箱/Google/TikTok）、用户、充值、广告、悬浮菜单。

## 产物

- 仓库：`repo/com/qahwatv/account-sdk/0.2.0/`（AAR + POM + sources）
- 坐标：`com.qahwatv:account-sdk:0.2.0`
- 宿主 Demo：`demoapp/`（已验证一行依赖编译 + 真实后端 guestLogin 跑通）

## 接入（一行依赖）

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google(); mavenCentral()
        maven { url = uri("https://your-maven-server/repository/releases/") } // 或本地 repo 目录
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.qahwatv:account-sdk:0.2.0")
}
```

> AdMob App ID 默认用 Google 官方测试 ID（`ca-app-pub-3940256099942544~3347511713`），
> 接入方务必在自己的 AndroidManifest 里覆盖成自己的真实 App ID，否则上架包广告无法初始化。

## 初始化

```kotlin
QahwaSDK.init(this, QahwaOptions(
    appId = "第三方分配的AppId",
    appKey = "第三方分配的AppKey",
    apiBaseUrl = "https://tvapi.qahwatv.com/",  // 可选，默认线上
    showMenu = true,                             // 悬浮菜单（默认开）
    callbacks = object : QahwaCallbacks {
        override fun onLogin(result: LoginResult) { /* result.userId / result.token */ }
        override fun onLogout() {}
        override fun onError(error: QahwaError) { /* token_expired / api_error / network_error */ }
        override fun onRechargeSuccess(order: OrderResult) {}
        override fun onAdCompleted(result: AdResult) {}
    },
))
```

## API（对齐 Web 版）

| 方法 | 说明 | 返回 |
|---|---|---|
| `QahwaSDK.login()` | 弹登录 UI（游客/邮箱/Google/TikTok） | `LoginResult{userId, token}` |
| `QahwaSDK.guestLogin()` | 游客快速登录 | `LoginResult` |
| `QahwaSDK.loginWithEmail(email, password)` | 邮箱密码（静默） | `LoginResult` |
| `QahwaSDK.loginWithGoogle(credential)` | 用宿主 OAuth 拿到的 idToken 换登录态 | `LoginResult` |
| `QahwaSDK.loginWithTikTok(credential)` | 用宿主 OAuth 凭证换登录态 | `LoginResult` |
| `QahwaSDK.getUserInfo()` | 当前 `{userId, token}` | `LoginResult?` |
| `QahwaSDK.isLoggedIn()` | 是否已登录（游客不算） | `Boolean` |
| `QahwaSDK.refreshUser()` | 刷新用户态 | `LoginResult` |
| `QahwaSDK.logout()` / `deleteAccount()` | 登出 / 注销 | — |
| `QahwaSDK.showMenu()` / `hideMenu()` | 悬浮菜单 | — |
| `QahwaSDK.getRechargeProducts()` | 商品列表 | `List<ProductInfo>` |
| `QahwaSDK.showRechargeList()` | 商品弹窗 → 选商品 → 支付 | `OrderResult` |
| `QahwaSDK.recharge(productId, amount, desc, extend)` | 充值 | `OrderResult` |
| `QahwaSDK.showAd(extend)` / `showRewardedAd(extend)` | 插屏 / 激励广告 | `AdResult` |
| `QahwaSDK.isRewardedAdReady()` | 激励广告是否就绪 | `Boolean` |

所有 suspend 方法内部会等待初始化完成（无需担心 init 竞态）。

## 自定义登录 / 替换 UI

- Google / TikTok 的 OAuth 拿凭证步骤由宿主完成，通过 `QahwaOptions.googleLoginHandler / tiktokLoginHandler` 注入，SDK 只做凭证→后端 token 交换。
- 传 `QahwaOptions.uiProvider` 实现 `QahwaUiProvider`，可替换登录页、悬浮菜单、商品弹窗、用户中心、支付页、广告 UI。

## 充值链路

`userRechange` 建单 → `initPay` 拿 payUrl → 支付页 → 轮询 `getOrderIsPay` → `onRechargeSuccess`。
商品列表端点 `api/app/rechargeGoods`（可配）。

## 验证记录

- `:account-sdk:assembleRelease` / `:demoapp:assembleDebug`：BUILD SUCCESSFUL
- `:account-sdk:testReleaseUnitTest`：通过
- 真实后端 `tvapi.qahwatv.com`：guestLogin 返回 `userId=522` + 真实 JWT，`onLogin` 回调触发
- 一行 Maven 依赖（`0.2.0`）编译通过
