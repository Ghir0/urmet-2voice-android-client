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
        maven {
            url = uri("https://linphone.org/releases/maven_repository")
            content { includeGroup("org.linphone") }
        }
    }
}
rootProject.name = "citofono"
include(":app")
