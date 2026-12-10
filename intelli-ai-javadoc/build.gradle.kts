plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

// IntelliAI Engine 插件版本号（从 gradle.properties 中获取）
val kitVersion: String = providers.gradleProperty("kitVersion").get()
val engineVersion: String = providers.gradleProperty("engineVersion").get()
// 本地沙箱依赖的 engine 插件 zip(由 localPlugin 装进 sandbox, 不打进本插件包)
val enginePluginZip = file("../intelli-ai-engine/build/distributions/intelli-ai-engine-$engineVersion.zip")
val coreVersion: String = providers.gradleProperty("coreVersion").get()

// 单独解析 core 的运行时 JAR，供打包时筛选领域条目。
val coreJar by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
}

repositories {
    mavenLocal()
    mavenCentral()

    intellijPlatform {
        defaultRepositories()
    }
}

intellijPlatform {
    pluginConfiguration {
        name = providers.gradleProperty("pluginName")
        version = providers.gradleProperty("pluginVersion")

        description = providers.fileContents(layout.projectDirectory.file("includes/pluginDescription.html")).asText
        changeNotes = providers.fileContents(layout.projectDirectory.file("includes/pluginChanges.html")).asText

        ideaVersion {
            sinceBuild = providers.gradleProperty("platformSinceBuild")
            // 已核对 2026.3 拆出的模块依赖，兼容上限到 263.*。
            untilBuild = providers.gradleProperty("platformUntilBuild")
        }
    }

    pluginVerification {
        ides {
            create("IC", "2024.2")
            create("IC", "2024.3")
            create("IC", "2025.1")
            create("IC", "2025.2")
            create("IU", "2024.2")
            create("IU", "2024.3")
            create("IU", "2025.1")
            create("IU", "2025.2")
            create("IU", "2025.3")
            create("IU", "2026.1")
            create("IU", "2026.2.2")
            create("IU", "2026.3")
        }
    }
}

/** 平台版本是否不低于指定主次版本。2026.3 不能再用 startsWith("2026.2") 判断。 */
fun isPlatformAtLeast(version: String, major: Int, minor: Int): Boolean {
    val numbers = version.substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
    val currentMajor = numbers.getOrElse(0) { 0 }
    val currentMinor = numbers.getOrElse(1) { 0 }
    return currentMajor > major || (currentMajor == major && currentMinor >= minor)
}

dependencies {
    intellijPlatform {
        val platformVersion = providers.gradleProperty("platformVersion")
        // create(providers.gradleProperty("platformType"), providers.gradleProperty("platformVersion"))
        intellijIdea(platformVersion)

        bundledPlugin("com.intellij.java")
        bundledPlugin("org.jetbrains.kotlin")
        bundledPlugin("org.jetbrains.idea.maven")
        // 2026.3 起 externalSystem 独立 classloader。默认仍用 2024.2 编译，升平台版本时补上模块。
        if (isPlatformAtLeast(platformVersion.get(), 2026, 3)) {
            bundledModule("intellij.platform.externalSystem")
        }

        // 依赖 IntelliAI Engine 插件: 运行时通过 plugin.xml 的 <depends> 声明,
        // 本地开发用 localPlugin 让 prepareSandbox 装进正确 sandbox(.intellijPlatform/...)
        localPlugin(enginePluginZip)

        zipSigner()
        pluginVerifier()
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Platform)
    }

    compileOnly("dev.dong4j.zeka.stack:intelli-ai-engine:$engineVersion")

    // Javadoc 领域类随本插件打包，其余 core 类型由 Engine 在运行时提供。
    compileOnly("dev.dong4j.zeka.stack:intelli-ai-core:$coreVersion")
    add(coreJar.name, "dev.dong4j.zeka.stack:intelli-ai-core:$coreVersion")

    // Idea Plugin Common 库依赖（本地库，打包时需要包含）
    implementation("dev.dong4j.zeka.stack:idea-plugin-kit:$kitVersion") {
        // 共享 core API 由 Engine 加载，避免插件间的类型冲突。
        exclude(group = "dev.dong4j.zeka.stack", module = "intelli-ai-core")
    }

    compileOnly("org.projectlombok:lombok:1.18.46")
    annotationProcessor("org.projectlombok:lombok:1.18.46")
    compileOnly("org.slf4j:slf4j-simple:2.0.13")

    testImplementation("org.junit.jupiter:junit-jupiter:5.9.2")
    testImplementation("org.junit.platform:junit-platform-suite:1.9.2")
    // JDK 21 的测试字节码需要支持 class file 65 的 Byte Buddy。
    testImplementation("org.mockito:mockito-core:5.11.0")
    testImplementation("org.mockito:mockito-junit-jupiter:5.11.0")
    testImplementation("org.assertj:assertj-core:3.24.2")

    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp:4.12.0")

    testCompileOnly("org.projectlombok:lombok:1.18.46")
    testAnnotationProcessor("org.projectlombok:lombok:1.18.46")
}

tasks {
    val javaVersion = providers.gradleProperty("javaVersion").get()

    withType<JavaCompile> {
        sourceCompatibility = javaVersion
        targetCompatibility = javaVersion
    }

    jar {
        // 等待 included build 产出 core JAR，CopySpec 跟踪归档输入。
        dependsOn(coreJar)
        from(zipTree(coreJar.elements.map { it.single().asFile })) {
            include("dev/dong4j/zeka/stack/idea/plugin/common/javadoc/**/*.class", "prompts/javadoc-*.txt")
            includeEmptyDirs = false
        }
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    signPlugin {
        certificateChain.set(System.getenv("CERTIFICATE_CHAIN"))
        privateKey.set(System.getenv("PRIVATE_KEY"))
        password.set(System.getenv("PRIVATE_KEY_PASSWORD"))
    }

    publishPlugin {
        token.set(System.getenv("PUBLISH_TOKEN"))
        val taskNames = gradle.startParameter.taskNames
        val isBeta = taskNames.any { it.contains("publishBeta", ignoreCase = true) }
        val isDefault = taskNames.any { it.contains("publishDefault", ignoreCase = true) }
        // 注意：channels 不能为空！PublishPluginTask 通过 channels.forEach 执行上传，空列表会导致不执行任何上传
        if (isBeta) {
            channels = listOf("beta")
            hidden = false
        } else if (isDefault) {
            channels = listOf("default") // default 渠道，发布为隐藏
            hidden = true
        } else {
            channels = listOf("default") // 直接 publishPlugin 时也用 default
            hidden = false
        }
    }

    register("publishBeta") {
        group = "intellij"
        description = "Publish plugin to beta channel. Usage: ./gradlew publishBeta"
        dependsOn("publishPlugin")
    }

    register("publishDefault") {
        group = "intellij"
        description = "Publish plugin to default channel (hidden). Usage: ./gradlew publishDefault"
        dependsOn("publishPlugin")
    }

    test {
        useJUnitPlatform()
        // 成员测试由 Gradle 直接发现，避免聚合套件在定向运行时被筛成空套件。
        exclude("**/AllTests.class")
    }

    // 本地开发：构建并复制 intelli-ai-engine 插件到 sandbox
    val buildAiCommonPlugin = register<Exec>("buildAiCommonPlugin") {
        description = "Build intelli-ai-engine plugin for local development"
        group = "intellij"

        val aiCommonDir = file("../intelli-ai-engine")
        workingDir = aiCommonDir
        // 使用 intelli-ai-engine 项目的 gradlew 来执行构建（先 clean 再 buildPlugin）
        commandLine = listOf(aiCommonDir.resolve("gradlew").absolutePath, "clean", "buildPlugin")
    }

    val copyAiCommonPlugin = register<Copy>("copyAiCommonPlugin") {
        description = "Copy intelli-ai-engine plugin to sandbox for local development"
        group = "intellij"

        // 先构建 intelli-ai-engine 插件
        dependsOn(buildAiCommonPlugin)

        // 确保在 prepareSandbox 之后执行（prepareSandbox 会安装 intelli-ai-javadoc 插件）
        mustRunAfter("prepareSandbox")

        // 从 intelli-ai-engine 的构建输出复制插件
        val aiCommonPluginDir = file("../intelli-ai-engine/build/distributions")
        from(aiCommonPluginDir) {
            include("*.zip")
        }

        // 复制到 sandbox 的 plugins 目录（包含平台标识和版本，如 IC-2022.3/plugins）
        val sandboxProductDir = "${providers.gradleProperty("platformType").get()}-${providers.gradleProperty("platformVersion").get()}"
        val sandboxPluginsDir = layout.buildDirectory.dir("idea-sandbox/$sandboxProductDir/plugins").get().asFile
        sandboxPluginsDir.mkdirs()
        into(sandboxPluginsDir)

        // 解压插件 ZIP 文件
        doLast {
            val zipFiles = fileTree(sandboxPluginsDir) { include("*.zip") }
            zipFiles.forEach { zipFile ->
                val pluginDirName = zipFile.nameWithoutExtension.substringBeforeLast("-", zipFile.nameWithoutExtension)
                val targetDir = sandboxPluginsDir.resolve(pluginDirName)
                if (targetDir.exists()) {
                    targetDir.deleteRecursively()
                }

                copy {
                    from(zipTree(zipFile))
                    into(sandboxPluginsDir)
                }
                zipFile.delete()
            }
        }
    }

    // 在 runIde 之前执行复制任务（在 prepareSandbox 之后）
    runIde {
        // K2 模式会导致本插件与 Kotlin 插件不兼容而被禁用加载(K2 incompatibility), 沙箱验证需用 K1
        // jvmArgumentProviders += CommandLineArgumentProvider {
        //     listOf("-Didea.kotlin.plugin.use.k2=true")
        // }
        dependsOn(copyAiCommonPlugin)
        // 热更新
        // jvmArgs = listOf("-XX:AllowEnhancedClassRedefinition")
    }

    // 确保验证任务能找到依赖插件（通过 includeBuild 自动解析）
    // 注意：由于使用了 includeBuild("../intelli-ai-engine")，Gradle 会自动构建依赖插件
    verifyPlugin {
        // 验证器会自动从 includeBuild 中解析插件依赖，无需额外配置
    }
}
