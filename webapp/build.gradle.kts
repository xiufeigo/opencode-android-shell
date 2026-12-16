// W1 — WebView 宿主模块。
// 2026-10-07（第 3 次改）**全变体统一为正式包名 `com.xiufeigo.opencodeshell`**。
// 产品负责人拍板："包依旧是 `com.xiufeigo.opencodeshell` 这个哈。只有这个，
// 只有当前[构建]是 debug 时，才打 debug 包。" 定稿形态：
//   · debug / release / releaseR8 **都不带 `.debug` 后缀** ⇒ 设备上永远是同一个 App；
//   · CI 只发 **release 这一个**（`.github/workflows/build.yml`）；debug 包只在该构建
//     就是 debug 时产出（本地 `:webapp:assembleDebug`），**永不进 Release**；
//   · 签名沿用 secrets 里的 sharedDebug keystore —— **历史上的 GitHub Release 就是这么发的**：
//     老 CI 跑的是 `:app:assembleDebug`，而 `:app` 的 debug 变体没有后缀 ⇒ 包名同样是
//     `com.xiufeigo.opencodeshell`。所以"从 GitHub 装过包"的设备，这一版是**原地升级**。
//   · ⚠️ 本机自建的 APK 用本机 `~/.android/debug.keystore`（`220657df…`），与 CI 那把
//     （`760dc05f…`）**不是同一把** ⇒ 装到 CI 签名的设备上会 UPDATE_INCOMPATIBLE。
//     那是 keystore 的事、不是包名的事：要让两边互换，得让 `DEBUG_KEYSTORE_PATH`
//     指向同一份 keystore。
// 注意：namespace / Kotlin 包名仍是 `.web`（与 Android applicationId 无关，无需改代码）。
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.xiufeigo.opencodeshell.web"
    compileSdk = 35

    defaultConfig {
        // 全变体共用这一个包名（= 历史发版包的包名）。
        applicationId = "com.xiufeigo.opencodeshell.rune"
        minSdk = 26
        targetSdk = 35
        // 27 原生壳版本线（1.4.0/26）续号；28 幻影 4173；29 弹层键盘；30 窄屏终端列数；
        // 31 终端字号设置项；32 IME 视口兜底；33 应用名；34 终端触摸滚动+resize 合并；
        // 35 触摸防 IME 聚焦、稳定滚动目标及手机/平板统一字符度量；
        // 36 自有 xterm 终端、历史滚动及键盘隐藏时即时恢复布局。
        // 37 多服务器管理、官方右侧栏入口及平板触摸分隔线修复。
        // 46 手机端 xterm 滚动条滑块视觉宽度缩窄，保留触摸命中区与列宽计算。
        // 47 官方 UI 升到 2.0.29，补齐其新增中文文案，并修正终端拖动“只滚动、不抢焦点、也不关键盘”的焦点规则。
        // 48 系统深浅色跟随：宿主把 uiMode 真值转交给页面依赖的 `prefers-color-scheme`，修真机切深色不换肤。
        // 49 官方 UI 升到 2.1.2（回合变更文件、Voice 消息、标签未读/键盘导航、免费模型分组），补齐 13 条新中文。
        // 52 图片预览同时接入 Pointer 与 Touch 事件，覆盖只派发 touch 事件的 WebView。
        // 53 官方 UI 升到 2.1.4（Bun 1.4.4、Pierre 高亮、MCP 征询表单），补齐选项占位中文。
        // 54 官方 UI 升到 2.2.0（gui-extensions 更名 gui-plugins、SDK 迁到 @opencode/plugin/gui、
        //    官方自带竖排标签/侧栏收起与 peek），Android 侧栏在 2.2.0 的 shell 上重新接线。
        // 56 系统字体导入、MIUI 字体过滤、字体选择器对齐及后台活动遮挡修复。
        // 57 官方 UI 升到 2.2.5（服务端常驻 PTY、flat input、worktree 选择器、评论引用等），
        //    Android 侧改为跟随官方服务端终端模型，并重放/适配 upstream.patch 与 ui.patch。
        // 58 官方 UI 升到 2.2.6（侧边栏分组、标签页批量关闭、MCP 登录、插件加载、会话导入等），
        //    Android 侧在纯净 2.2.6 上重做 upstream.patch 与 ui.patch，并补齐 48 条新中文。
        // 59 平板/手机统一桌面输入框（关闭官方触屏操作栏，去掉底部多出的一行）；
        //    内置 UI 不再注册 service worker，并在文档开始清理旧包遗留的 worker 与预缓存。
        // 60 手势导航下只让出小白条所在的半条导航带，会话面板底边贴住手柄。
        // 61 曾把官方 composer dock 底内边距从 12px 收到 4px，输入区与会话区被挤在一起。
        // 62 撤回 dock 覆盖，只让白色会话底框对齐手势小白条上沿。
        // 63 手势导航首帧不再误判成 3 键：用 navigation_mode 立刻让位，避免点进会话先悬空再落下。
        // 64 用 WebView 实高钉死官方 h-dvh：Android WebView 的 100dvh 在父层压矮后要点击才更新。
        // 65 Pixel Tablet 实测：AppCompat content 冲掉 padding，WebView 仍整屏，官方 env(safe-area-inset-bottom)=32
        //    再垫一层；要点击才把 env 收掉。改成自有 viewportHost + 写死 WebView 高度，并把官方安全区变量钉 0。
        // 70 官方 UI 升到 2.3.2（跳过 2.3.1），重放 Android 补丁并补齐 23 条新中文。
        // 71 官方 UI 升到 2.4.1（跳过单独的 2.4.0），重放 Android 补丁并补齐 87 条新中文。
        // 72 官方 UI 升到 2.4.2，重放 Android 补丁并补齐 16 条新中文。
        // 74 官方 UI 升到 2.4.3，重放 Android 补丁并补齐 77 条新中文。
        // 75 手机 Home 改为常驻项目导航，项目内联展开会话并修复左上角重叠。
        // 76 修复 Shell 行内退出码在窄宽度被压缩成竖排的问题。
        // 77 修复终端 Ctrl+C、终端长按选择菜单、Android 输入框回车换行、新建会话服务器选择及输入区滑动误触侧栏。
        // 78 v2.0.49 的发布构建失败：ui.patch 重复改了 upstream.patch 已改过的 terminal convertEol。
        //    convertEol 只留在 upstream.patch，ui.patch 在其后仍能套上官方 v2.4.3。
        // 79 官方 UI 升到 2.4.4，重放 Android 补丁并补齐 161 条新中文。
        // 80 内置官方 rune web 包（upstream-rune.json 钉的提交），WebView 下限升到 137（JSPI）。
        // 81 rune web 包同步到上游最新提交；新增“上次意外退出”诊断，闪退后下次启动可复制退出原因。
        // 56200 按 0.0.0-dev-<N>（versionCode = N * 100）递增发版；包含 APK 静态资源瘦身（压缩 wasm、排除 *.br）。
        // 56300 修复手机端终端无法输入、Android Gboard 退格、断联横幅重连与 wasm 状态丢失，双端 E2E 验证通过。
        // 56400 跟进 opencode-rune 与 rune 上游优化并重新打包双端制品。
        // 56500 同步 Rune，优化静态资源加载和手机布局，修复原生启动与配对恢复。
        versionCode = 56600
        // 保持正式包名和原 CI 签名，允许从旧版原地升级。
        versionName = "0.0.0-dev-566"
    }

    signingConfigs {
        // 与 :app 用同一份 sharedDebug keystore，两个 APK 都能覆盖安装自己。
        create("sharedDebug") {
            val ksPath =
                System.getenv("DEBUG_KEYSTORE_PATH")
                    ?: "${System.getProperty("user.home")}/.android/debug.keystore"
            storeFile = File(ksPath)
            storePassword = System.getenv("DEBUG_KEYSTORE_PASSWORD") ?: "android"
            keyAlias = System.getenv("DEBUG_KEY_ALIAS") ?: "androiddebugkey"
            keyPassword = System.getenv("DEBUG_KEY_PASSWORD") ?: "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("sharedDebug")
            // 2026-10-22 追加要求：本机 debug 包需要与正式包并存试用，产品负责人明确
            // “包名最后需要加 .debug”。因此**只有 debug 变体**带后缀；release 与 CI
            // 分发物仍是 `com.xiufeigo.opencodeshell`，不受影响。
            applicationIdSuffix = ".debug"
        }
        // 正式发布变体：**无 `applicationIdSuffix`** ⇒ 包名 = `com.xiufeigo.opencodeshell`。
        //
        // 🔴 与 E1（`.debug` 后缀）的差别，逐条记账：
        //   · E1 的理由是"与官方壳互不覆盖，可并存"；产品负责人 2026-10-07 两次改判：
        //     ① 要正式包名（GitHub 下载件必须是被安装应用的一次更新，而不是又一个新 App）；
        //     ② "只有这个"⇒ debug 变体也不再带后缀，全仓一个包名。
        //   · 于是设备上只会有一个 OpenCode；从 GitHub 装的旧包（1.4.0 / versionCode 26，
        //     同一把 sharedDebug 签名）会被这一版**原地升级**，数据不丢。
        //   · 想并存做 A/B 的老做法（`.debug` 子包）已退役；要并存只能在本地临时改
        //     `applicationIdSuffix`，别把改动提交回来。
        //
        // 🔴 F11（R8 试产轮）**故意收紧了这一块**：删掉 E1 留下的
        // `-Pwebapp.r8=true` 开关，改为**无条件非 R8**。
        // 理由（硬要求："不能因为试产把已验收的交付物换掉"）：
        // 开关式的隐患是**同一个输出路径** `outputs/apk/release/webapp-release.apk`
        // 在带不带 `-P` 时**静默变成两份不同的包**——只要有人（或 CI）顺手带上那个
        // 开关，**已验收的分发物就被 R8 版顶替**了，而且从变体列表上看不出来。
        // 写成常量之后，这条路在**结构上**就不存在。
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("sharedDebug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }

        // F11：R8 试产变体，**独立 buildType**（不是开关）。
        // · 独立 ⇒ 输出路径 `outputs/apk/releaseR8/webapp-releaseR8.apk`，
        //   与 release 的产物**永不互相覆盖**，"哪份是发布件"在变体列表里也不会混淆。
        // · 继承 release ⇒ applicationId 同样**无后缀**（`com.xiufeigo.opencodeshell`），
        //   两版**互相覆盖安装**，这正是同机同轮 A/B 对比需要的。
        // · 真正的混淆规则在 `proguard-rules.pro`（F11 已按 12 项风险逐条落盘）。
        // ⚠️ 不加 `isDebuggable = true`：C1 契约（`DebugEvalChannelTest`）要求
        //   release 侧 debug 通道保持关闭，`releaseR8` 同样保持关闭。
        // ⚠️ R8 变体**不进 CI 发布**（只有 release 进）——它是本地 A/B 用的试产品。
        create("releaseR8") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            isShrinkResources = true
            matchingFallbacks += listOf("release")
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
        buildConfig = true
    }

    // woff/woff2 已自带压缩，继续保持不压缩避免二次 deflate；
    // wasm 由 LocalUiOriginServer 通过 assets.open() 流式读取，不走 openFd/mmap，允许 APK 正常 deflate 压缩。
    // *.br 预压缩副本仅用于独立 web 分发包（opencode-rune-web-*.zip），Android 端不读取，打包 APK 时排除。
    // 注意：设置 ignoreAssetsPatterns 会覆盖 AGP/AAPT 默认过滤规则，必须保留默认项。
    androidResources {
        noCompress += listOf("woff", "woff2")
        ignoreAssetsPatterns += listOf(
            "!.svn",
            "!.git",
            "!.ds_store",
            "!*.scc",
            ".*",
            "<dir>_*",
            "!CVS",
            "!thumbs.db",
            "!picasa.ini",
            "!*~",
            "!*.br",
        )
    }

    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/rune-host"))
}

val stageRuneBootstrap = tasks.register<Copy>("stageRuneBootstrap") {
    from(rootProject.file("frontend/rune-host/rune-bootstrap.js"))
    into(layout.buildDirectory.dir("generated/rune-host"))
}

tasks.named("preBuild").configure { dependsOn(stageRuneBootstrap) }

dependencies {
    // 全部与 :app 同版本 → 已在本地 Gradle 缓存里，不引入新的下载依赖。
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    // WebViewAssetLoader + WebViewCompat.addDocumentStartJavaScript
    implementation("androidx.webkit:webkit:1.12.1")
    // EncryptedSharedPreferences（宿主偏好不许明文落盘）
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // UX6：回环代理已删，OkHttp 不再是依赖（WebView 自己直连后端）。
    testImplementation("junit:junit:4.13.2")
}

// Contract tests read production source and generated assets as text. They also walk whole
// trees: DirectConnectAuthBoundaryTest scans all of src/main/java for forbidden credential/
// proxy residue, while notification/render/local-UI tests scan src/main/assets/www. The
// canonical invalidation rule is therefore the tree itself, not a hand-maintained list that
// drifts whenever a host file is added, renamed, or deleted.
//
// This matters because unit tests otherwise can be judged UP-TO-DATE when only a contract
// input changes. The tree inputs also make deletion safe: removing a retired source file
// cannot leave a stale explicit input that breaks task configuration.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    listOf(
        "src/main/java",
        "src/main/res",
        "src/main/assets/www",
    ).forEach { rel ->
        inputs.dir(layout.projectDirectory.dir(rel))
            .withPropertyName("contractTree_$rel")
            .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    }
    listOf(
        "src/main/AndroidManifest.xml",
        "build.gradle.kts",
        "frontend/rune-host/rune-bootstrap.js",
    ).forEach { rel ->
        val contractFile: Any = if (rel.startsWith("frontend/")) rootProject.file(rel) else layout.projectDirectory.file(rel)
        inputs.file(contractFile)
            .withPropertyName("contractFile_$rel")
            .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
    }
}
