pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { google(); mavenCentral() }
}
rootProject.name = "YiuOS-apps"
include(":shared", ":store", ":home", ":notes", ":calculator", ":clock", ":calendar", ":phone", ":messages", ":recorder", ":files", ":gallery", ":camera", ":music", ":browser", ":weather")
