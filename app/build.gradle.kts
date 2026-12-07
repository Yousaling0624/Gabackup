import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hiddenApi)
}

// ==================== AList（OpenList）内核版本 ====================

// 预编译包：https://github.com/OpenListTeam/OpenList/releases/tag/v$openListVersion
// 内核不在构建期下载、不打进 APK：应用第一次启用 AList 时按需下载并校验 MD5，
// 见 OpenListInstaller；升级这里只是换应用要拉取的版本。
// 为什么用预编译而不是源码构建：源码构建要先编前端 dist，CI 时间和维护成本都高；
// 预编译包与官方发布一致，版本和校验值都钉死，升级是有意识的一步。
val openListVersion = "4.2.10"

// ==================== 备份引擎依赖版本 ====================

// 直接读 app/native/go.mod，编译期写进 BuildConfig，设置页用来展示。
// 不在 Gradle 里再维护一份版本号。
val nativeGoModText = providers.fileContents(
    rootProject.layout.projectDirectory.file("app/native/go.mod")
).asText

fun goModuleVersion(text: String, module: String): String {
    val escaped = Regex.escape(module)
    // 单行 require 和 require (...) 块两种写法都要认
    return Regex("""(?m)^\s*(?:require\s+)?$escaped\s+(v[^\s]+)""")
        .find(text)?.groupValues?.get(1) ?: "unknown"
}

val resticVersion = goModuleVersion(nativeGoModText.getOrElse(""), "github.com/restic/restic")
val rcloneVersion = goModuleVersion(nativeGoModText.getOrElse(""), "github.com/rclone/rclone")

// ==================== 版本号 ====================

// CI 用 -PversionName / -PversionCode 覆盖；本地构建从最新的 v0.1.* tag 推导，
// 不把某个已发布版本号写死在仓库里（与 claudroid 的做法一致）。
// versionCode 基线取 1000000：历史版本最高到 1.7.3（10703），这样新版本号
// 0.1.* 仍能覆盖安装旧版，不会触发 Android 的降级拒绝。
val versionCodeBase = 1_000_000

/**
 * 直接读 .git 下的 tag 引用，不启动 git 进程。
 * gradle.properties 开了 configuration-cache，配置阶段启动外部进程会构建失败。
 */
fun gitTags(): List<String> {
    val dotGit = File(rootProject.projectDir, ".git")
    val gitDir = if (dotGit.isDirectory) {
        dotGit
    } else {
        val line = runCatching {
            dotGit.readLines().firstOrNull { it.startsWith("gitdir:") }
        }.getOrNull() ?: return emptyList()
        val path = line.removePrefix("gitdir:").trim()
        val dir = File(path)
        if (dir.isAbsolute) dir else File(rootProject.projectDir, path)
    }

    val tags = mutableSetOf<String>()
    File(gitDir, "refs/tags").walkTopDown()
        .filter { it.isFile }
        .forEach { file ->
            tags += file.relativeTo(File(gitDir, "refs/tags")).invariantSeparatorsPath
        }
    val packed = File(gitDir, "packed-refs")
    if (packed.isFile) {
        packed.readLines().forEach { line ->
            if (line.isNotBlank() && !line.startsWith("#") && !line.startsWith("^")) {
                val parts = line.split(' ', limit = 2)
                if (parts.size == 2) {
                    tags += parts[1].removePrefix("refs/tags/")
                }
            }
        }
    }
    return tags.toList()
}

fun latestLocalTagRun(): Int? = gitTags()
    .filter { it.matches(Regex("v0\\.1\\.\\d+")) }
    .mapNotNull { it.substringAfterLast('.').toIntOrNull() }
    .maxOrNull()

fun localVersionName(): String = latestLocalTagRun()?.let { "0.1.$it-dev" } ?: "0.1.0-dev"

fun localVersionCode(): Int = versionCodeBase + (latestLocalTagRun() ?: 0) + 1

// 更新检查要比对的版本号，和 versionName 同一个来源（CI 用 -PversionName 覆盖）
val appVersionName = providers.gradleProperty("versionName").orNull
    ?.takeIf { it.isNotBlank() } ?: localVersionName()

android {
    namespace = "com.cc.libackupnext"
    compileSdk {
        version = release(37)
    }
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.cc.libackupnext"
        minSdk = 31
        targetSdk = 37
        // CI 用 -PversionName / -PversionCode 覆盖；本地从最新的 v0.1.* tag 推导
        versionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull()
            ?: localVersionCode()
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 设置页展示用（值来自 app/native/go.mod）
        buildConfigField("String", "RESTIC_VERSION", "\"$resticVersion\"")
        buildConfigField("String", "RCLONE_VERSION", "\"$rcloneVersion\"")
        // 启动时检查更新用：GitHub release 的 tag_name 就是这个值
        buildConfigField("String", "APP_VERSION", "\"$appVersionName\"")
        // AList 页展示内置 OpenList 的版本
        buildConfigField("String", "OPENLIST_VERSION", "\"$openListVersion\"")
    }

    buildTypes {
        debug {
            // 调试包同时带 x86_64，方便模拟器跑
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
        release {
            // 正式包只打 arm64-v8a
            ndk {
                abiFilters += "arm64-v8a"
            }
            // 只裁剪 + 优化，不混淆（混淆 androidx 会导致正式包启动闪退，见 proguard-rules.pro）
            isMinifyEnabled = true
            isShrinkResources = true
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
    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    // 纯逻辑单测（Retention / OperationPlan / usecase）跑在 JVM 上，
    // 它们间接调用的 android.util.Log 需要返回默认值而不是抛「not mocked」
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        jniLibs {
            // go build -o xxx.so 会顺带生成 xxx.h，别打进 APK
            excludes += "**/*.h"
            // libackupnext_native.so 是 Go 的 c-shared 库；压缩 APK 里的 .so
            //（安装时解压），能省一大截体积。
            useLegacyPackaging = true
        }
        dex {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.materialKolor)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.material3.icons)

    implementation(libs.libsu.core)
    implementation(libs.libsu.service)
    implementation(libs.rikkax.parcelablelist)


    implementation(platform(libs.kotlinx.serialization.bom))
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.hiddenApi.runtime)
    compileOnly(project(":hidden-api"))

}

// ==================== native JNI 库（Go） ====================

val nativeDir = rootProject.layout.projectDirectory.dir("app/native")

/** 从 local.properties 的 sdk.dir 推出 NDK 路径，给 cgo 的 CC 用。 */
val ndkHome: String? = run {
    System.getenv("ANDROID_NDK_HOME")?.takeIf { it.isNotBlank() }?.let { return@run it }

    val localProperties = rootProject.file("local.properties")
    if (!localProperties.exists()) return@run null

    val sdkDir = Properties().apply {
        localProperties.inputStream().use { load(it) }
    }.getProperty("sdk.dir") ?: return@run null

    val ndkRoot = file("$sdkDir/ndk")
    ndkRoot.listFiles()
        ?.filter { it.isDirectory }
        ?.maxByOrNull { it.name }
        ?.absolutePath
}

/** 允许用环境变量 GO 指定 go 可执行文件，否则交给 PATH 解析。 */
val goCmd: String = System.getenv("GO")?.takeIf { it.isNotBlank() } ?: "go"

// ==================== rclone SMB 连接池补丁 ====================

/**
 * rclone v1.76.0 的 SMB 连接池在 DirMove / List 里写了 `defer f.putConnection(&cn, err)`，
 * defer 参数在注册时求值、err 恒为 nil，坏会话跳过 Echo 检查被塞回池子且复用不探活，
 * 表现为列目录永久 500。上游 master 已修，v1.76.0 是最新发布版。
 *
 * 不能用 `go build -overlay`（Go 禁止替换 GOMODCACHE 下的文件），所以把整个 rclone
 * 复制到 build 目录、摘掉 backend/smb/smb.go 由补丁文件顶上，再用带 `replace` 的
 * 替代 go.mod（`-modfile`）编译。
 */
val rclonePatchSrc = nativeDir.file("rclone-patch/smb.go")

/** Go 自己的判断最准；拿不到就按默认布局拼。 */
val goModCache: String = runCatching {
    providers.exec {
        commandLine(goCmd, "env", "GOMODCACHE")
    }.standardOutput.asText.get().trim()
}.getOrDefault("").ifEmpty {
    File(System.getProperty("user.home"), "go/pkg/mod").absolutePath
}

if (!rcloneVersion.startsWith("v")) {
    error("app/native/go.mod 里找不到 rclone 版本，SMB 补丁副本无法定位")
}
val rcloneCacheDir = File(goModCache, "github.com/rclone/rclone@$rcloneVersion")
val rclonePatchedSrc = layout.buildDirectory.dir("rclone-patched/src")
val rcloneAltModFile = layout.buildDirectory.file("rclone-patched/native.mod")
val rcloneAltSumFile = layout.buildDirectory.file("rclone-patched/native.sum")

/**
 * 生成 `-modfile` 用的替代 go.mod / go.sum。
 *
 * 不按上游那样在配置阶段直接写文件：本项目开了 configuration cache，配置阶段写
 * 构建产物会在缓存命中时被跳过。做成任务后输入输出都由 Gradle 跟踪。
 */
abstract class GenerateGoModFile : DefaultTask() {
    @get:InputFile
    abstract val sourceMod: RegularFileProperty

    @get:InputFile
    abstract val sourceSum: RegularFileProperty

    @get:OutputFile
    abstract val outputMod: RegularFileProperty

    @get:OutputFile
    abstract val outputSum: RegularFileProperty

    @get:Input
    abstract val replaceTarget: Property<String>

    @TaskAction
    fun generate() {
        val mod = outputMod.get().asFile
        mod.parentFile.mkdirs()
        mod.writeText(
            sourceMod.get().asFile.readText() +
                "\n// 本地补丁副本：SMB 连接池修复（见 app/native/rclone-patch/smb.go）\n" +
                "replace github.com/rclone/rclone => ${replaceTarget.get()}\n"
        )
        // -modfile 要求配套的 go.sum 叫 <名字>.sum
        sourceSum.get().asFile.copyTo(outputSum.get().asFile, overwrite = true)
    }
}

/** module cache 为空时（首次 clone / 换机器）先把它拉下来。 */
val downloadRcloneModule = tasks.register<Exec>("downloadRcloneModule") {
    group = "build"
    description = "确保 module cache 里有 rclone $rcloneVersion（补丁副本的来源）"

    workingDir = nativeDir.asFile
    inputs.file(nativeDir.file("go.mod"))
    // 不要声明 outputs.dir(rcloneCacheDir)：CI 的 Go 缓存命中时目录存在但可能不完整，
    // Gradle 会误判 up-to-date 跳过下载，导致补丁副本缺少 go.mod。
    environment("GOTOOLCHAIN", "auto")
    environment(
        "GOPROXY",
        System.getenv("GOPROXY").takeUnless { it.isNullOrBlank() } ?: "https://goproxy.cn,direct"
    )
    commandLine(goCmd, "mod", "download", "github.com/rclone/rclone")
}

/** 把 rclone 源码复制到 build 目录，并用补丁文件替换 SMB 后端。 */
val prepareRcloneSrc = tasks.register<Sync>("prepareRcloneSrc") {
    group = "build"
    description = "把 rclone $rcloneVersion 复制到 build 目录并覆盖 SMB 连接池补丁文件"

    from(rcloneCacheDir) {
        // 摘掉这份，让补丁文件成为唯一来源（不依赖同名覆盖的处理顺序）
        exclude("backend/smb/smb.go")
        // module cache 里是 0444 / 0555，原样复制会让目标目录只读、后续文件写不进去
        filePermissions {
            unix("rw-r--r--")
        }
        dirPermissions {
            unix("rwxr-xr-x")
        }
    }
    from(rclonePatchSrc) { into("backend/smb") }
    into(rclonePatchedSrc)

    // 把 module cache 里的 go.mod 当作输入：缓存不完整时 Gradle 会重跑下载，
    // 而不是拿一个空目录去 Sync（上游 83131c4 / bc56b39 的冷缓存修复）。
    inputs.file(File(rcloneCacheDir, "go.mod"))
    dependsOn(downloadRcloneModule)
}

val prepareNativeModFile = tasks.register<GenerateGoModFile>("prepareNativeModFile") {
    group = "build"
    description = "生成带 rclone replace 的替代 go.mod / go.sum（-modfile 用）"

    sourceMod.set(nativeDir.file("go.mod"))
    sourceSum.set(nativeDir.file("go.sum"))
    outputMod.set(rcloneAltModFile)
    outputSum.set(rcloneAltSumFile)
    // replace 的相对路径按主模块根解析，绕不到 build 目录，只能写绝对路径。
    replaceTarget.set(rclonePatchedSrc.map { it.asFile.absolutePath.replace("\\", "/") })

    dependsOn(prepareRcloneSrc)
}

/** GOOS=android + c-shared 必须走 NDK 的 clang；Windows 上带 .cmd 后缀。 */
val nativeHostTag: String = run {
    val osName = System.getProperty("os.name").orEmpty()
    when {
        osName.startsWith("Windows") -> "windows-x86_64"
        osName.startsWith("Mac") -> "darwin-x86_64"
        else -> "linux-x86_64"
    }
}
val nativeClangExt: String = if (nativeHostTag == "windows-x86_64") ".cmd" else ""

/** ABI -> (GOARCH, NDK clang 前缀)。debug 要 x86_64 给模拟器，正式包只会用到 arm64。 */
fun nativeTargetOf(abi: String): Pair<String, String> = when (abi) {
    "arm64-v8a" -> "arm64" to "aarch64-linux-android31-clang"
    "x86_64" -> "amd64" to "x86_64-linux-android31-clang"
    else -> error("native 库不支持的 ABI：$abi（nativeAbis 只支持 arm64-v8a / x86_64）")
}

// jniLibs 被 .gitignore 忽略，首次克隆后必须能自动重建，所以挂到 preBuild。
// 每个 ABI 一个 task，inputs/outputs 独立，改一个 ABI 不会触发另一个重编。
val nativeAbis: List<String> = (providers.gradleProperty("nativeAbis").orNull ?: "arm64-v8a,x86_64")
    .split(",")
    .map { it.trim() }
    .filter { it.isNotEmpty() }

val nativeTasks = nativeAbis.map { abi ->
    val (goArch, clangPrefix) = nativeTargetOf(abi)
    val out = layout.projectDirectory.file("src/main/jniLibs/$abi/libackupnext_native.so")
    val taskName = "buildNative_${abi.replace('-', '_')}"
    val clang = ndkHome?.let { ndk ->
        File(
            ndk,
            "toolchains/llvm/prebuilt/$nativeHostTag/bin/$clangPrefix$nativeClangExt"
        ).takeIf { it.exists() }?.absolutePath
    }
    if (clang == null) {
        logger.warn("找不到 NDK 的 $clangPrefix，$taskName 会失败；请检查 ANDROID_NDK_HOME / local.properties")
    }

    tasks.register<Exec>(taskName) {
        group = "build"
        description = "编译 $abi 的 libackupnext_native.so（Go，c-shared：restic + 进程内 rclone）"

        workingDir = nativeDir.asFile
        inputs.dir(nativeDir)
        outputs.file(out)

        environment("GOTOOLCHAIN", "auto")
        environment(
            "GOPROXY",
            System.getenv("GOPROXY").takeUnless { it.isNullOrBlank() } ?: "https://goproxy.cn,direct"
        )
        environment("GOOS", "android")
        environment("GOARCH", goArch)
        environment("CGO_ENABLED", "1")
        environment("GOFLAGS", "-mod=mod")
        clang?.let { environment("CC", it) }

        dependsOn(prepareRcloneSrc, prepareNativeModFile)

        // 不挂 doFirst/doLast 闭包：Gradle Kotlin DSL 的脚本对象引用会破坏 configuration cache。
        // 顺带生成的 libackupnext_native.h 由 packaging.excludes 挡在 APK 外。
        commandLine(
            goCmd, "build", "-buildmode=c-shared", "-trimpath",
            "-ldflags=-s -w",
            // 替代 go.mod 把 rclone 指向 build 目录里的补丁副本
            "-modfile=${rcloneAltModFile.get().asFile.absolutePath}",
            "-o", out.asFile.absolutePath, "."
        )
    }
}

/** 聚合任务：一次编完所有目标 ABI。 */
val buildNative = tasks.register("buildNative") {
    group = "build"
    description = "编译 libackupnext_native.so（ABI：${nativeAbis.joinToString()}）"
    dependsOn(nativeTasks)
}

// OpenList 内核不再随包构建：第一次启用时由应用按需下载，
// 见 OpenListInstaller（版本号仍然是上面 BuildConfig 里的 OPENLIST_VERSION）。

tasks.named("preBuild").configure {
    dependsOn(buildNative)
}