import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.intellij.platform)
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    compileOnly(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.opentest4j)
    implementation(libs.commonmark)

    intellijPlatform {
        intellijIdeaCommunity(libs.versions.intellijPlatform.get())
        bundledPlugin("Git4Idea")
        testFramework(TestFrameworkType.Platform)
        // Bundled Jewel/Compose modules for build 252 (2025.2): intellij.libraries.skiko,
        // intellij.platform.compose, intellij.libraries.compose.foundation.desktop,
        // intellij.platform.jewel.{foundation,ui,ideLafBridge} — see IntelliJPlatformDependenciesHelper
        // .addComposeUiDependencies() in the IntelliJ Platform Gradle Plugin source; the same
        // module names are declared as plugin.xml module dependencies below.
        composeUI()
        // Jewel Markdown isn't part of composeUI()'s bundle; its two modules are declared
        // separately (and as plugin.xml module dependencies, same pattern as above).
        bundledModules("intellij.platform.jewel.markdown.core", "intellij.platform.jewel.markdown.ideLafBridgeStyling")
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "252"
            // D14 originally left this unbounded, before Task 13 introduced Jewel/Compose.
            // Jewel's own docs make no binary-compatibility promise across platform releases,
            // and verifyPlugin against recommended() confirmed it: 252/253/261/262 are
            // compatible, but the newest EAP build (263) fails to resolve
            // org.jetbrains.jewel.bridge.ToolWindowExtensionsKt.addComposeTab. Cap to the
            // range actually verified compatible rather than leaving it open against a UI
            // library with no forward-compatibility guarantee.
            untilBuild = "262.*"
        }
    }

    pluginVerification {
        ides {
            recommended()
        }
    }
}

tasks {
    test {
        useJUnit()
    }
}
