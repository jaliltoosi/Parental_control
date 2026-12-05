// settings.gradle.kts — پروژه اصلی «پایش خانوادگی» (Parental Control)
// توجه: مخزن رسمی Google Maven در برخی شبکه‌ها در دسترس نیست؛
// بنابراین ابتدا mirror قابل اعتماد Aliyun و سپس مخازن رسمی استفاده می‌شود.
pluginManagement {
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
    }
}

rootProject.name = "parental-control"
include(":core", ":monitor", ":app")
