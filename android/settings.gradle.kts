pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "Temu3Code"
include(":app", ":core:model", ":core:protocol", ":core:session", ":core:ssh", ":desktop", ":baselineprofile")
