pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google(); mavenCentral()
        // The engine GeckoView, from the people who make it. Nothing else is taken from there.
        maven("https://maven.mozilla.org/maven2/") { content { includeGroup("org.mozilla.geckoview") } }
    }
}
rootProject.name = "YiuOS-apps"
include(":shared", ":store", ":home", ":notes", ":calculator", ":clock", ":calendar", ":phone", ":messages", ":recorder", ":files", ":gallery", ":camera", ":music", ":browser", ":weather", ":contacts", ":documents")
