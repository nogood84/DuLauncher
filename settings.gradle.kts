pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Sl6Launcher"
include(":app")
// From OverDrive (MIT, github.com/yash-srivastava/Overdrive-release): glass widget engine, unchanged.
include(":glasskit")
// From OverDrive (MIT): the launcher rails contract. Changed: RailsContract points at this app's core.
include(":launcher-contracts")
